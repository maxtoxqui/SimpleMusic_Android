package com.simpleopen.music.data.remote.subsonic

import com.simpleopen.music.data.local.db.entity.AlbumEntity
import com.simpleopen.music.data.local.db.entity.ArtistEntity
import com.simpleopen.music.data.local.db.entity.TrackEntity
import com.simpleopen.music.domain.model.DownloadStatus
import java.text.Normalizer
import java.time.Instant
import java.util.Locale
import kotlin.math.abs

/**
 * Pure-Kotlin unified library deduplication and merge engine.
 *
 * Merges incoming Subsonic server tracks into the existing local/downloaded Room track catalog
 * without creating duplicates:
 * 1. Matches by `(subsonicServerId, subsonicSongId)` first.
 * 2. Matches remaining tracks against local/downloaded tracks by normalized `(artist, album, title, trackNumber)`.
 * 3. Falls back to fuzzy normalized `(artist, album, title)` matching (tolerating punctuation/missing track number).
 *
 * Always preserves `localUri`, `localPath`, `downloadStatus`, `isFavorite`, and `hasLocalTagOverrides`
 * (when `hasLocalTagOverrides == true`, local metadata tags are never overwritten by server tags).
 */
object UnifiedLibraryMerger {

    private const val UNKNOWN_TITLE = "Unknown Track"
    private const val UNKNOWN_ARTIST = "Unknown Artist"
    private const val UNKNOWN_ALBUM = "Unknown Album"
    private const val FUZZY_DURATION_TOLERANCE_MS = 4_000L

    private val COMBINING_DIACRITICS = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val NON_ALPHANUMERIC = Regex("[^a-z0-9]+")

    data class MergeResult(
        val mergedTracks: List<TrackEntity>,
        val upsertedServerTracks: List<TrackEntity>,
        val removedRemoteTrackIds: List<Long>,
        val detachedLocalTracks: List<TrackEntity>,
    )

    /**
     * Converts a [SubsonicSong] DTO model into an incoming [TrackEntity] ready for [merge].
     */
    fun toIncomingTrackEntity(
        serverId: Long,
        song: SubsonicSong,
        albumFallbackTitle: String? = null,
        albumFallbackArtist: String? = null,
        albumFallbackYear: Int? = null,
        artworkUri: String? = null,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): TrackEntity {
        val title = song.title.trim().ifEmpty { UNKNOWN_TITLE }
        val artistName = song.artist?.trim()?.takeIf { it.isNotEmpty() }
            ?: albumFallbackArtist?.trim()?.takeIf { it.isNotEmpty() }
            ?: UNKNOWN_ARTIST
        val albumTitle = song.album?.trim()?.takeIf { it.isNotEmpty() }
            ?: albumFallbackTitle?.trim()?.takeIf { it.isNotEmpty() }
            ?: UNKNOWN_ALBUM
        val albumArtist = song.albumArtist?.trim()?.takeIf { it.isNotEmpty() }
            ?: albumFallbackArtist?.trim()?.takeIf { it.isNotEmpty() }
        val codec = inferCodecFromSubsonic(song.suffix, song.contentType)
        val createdEpochMs = song.created?.let(::parseIsoEpochMs) ?: nowEpochMs

        return TrackEntity(
            id = stablePositiveId("subsonic:$serverId:${song.id}"),
            title = title,
            normalizedTitle = normalizeSortKey(title),
            artistId = 0L,
            artistName = artistName,
            albumId = 0L,
            albumTitle = albumTitle,
            albumArtist = albumArtist,
            trackNumber = song.trackNumber?.takeIf { it > 0 },
            discNumber = song.discNumber?.takeIf { it > 0 },
            year = (song.year ?: albumFallbackYear)?.takeIf { it in 1000..2999 },
            genre = song.genre?.trim()?.takeIf { it.isNotEmpty() },
            durationMs = (song.durationSeconds ?: 0).coerceAtLeast(0) * 1000L,
            codec = codec,
            bitDepth = song.bitDepth?.takeIf { it > 0 },
            sampleRateHz = song.sampleRateHz?.takeIf { it > 0 },
            bitrateKbps = song.bitrateKbps?.takeIf { it > 0 },
            replayGainTrackDb = song.replayGainTrackDb,
            replayGainAlbumDb = song.replayGainAlbumDb,
            localUri = null,
            localPath = null,
            subsonicServerId = serverId,
            subsonicSongId = song.id,
            downloadStatus = DownloadStatus.NONE,
            isFavorite = song.isStarred,
            hasLocalTagOverrides = false,
            dateAddedEpochMs = createdEpochMs,
            artworkUri = artworkUri,
        )
    }

    /**
     * Merges [incomingSubsonicTracks] for [serverId] into [existingTracks] (full library snapshot).
     */
    fun merge(
        serverId: Long,
        existingTracks: List<TrackEntity>,
        incomingSubsonicTracks: List<TrackEntity>,
    ): MergeResult {
        // Deduplicate incoming list by subsonicSongId (keep first occurrence)
        val uniqueIncoming = LinkedHashMap<String, TrackEntity>()
        for (track in incomingSubsonicTracks) {
            val songId = track.subsonicSongId?.takeIf { it.isNotBlank() } ?: continue
            uniqueIncoming.putIfAbsent(songId, track.copy(subsonicServerId = serverId))
        }
        val incomingList = uniqueIncoming.values.toList()

        val otherServerTracks = mutableListOf<TrackEntity>()
        val thisServerExisting = mutableListOf<TrackEntity>()
        val unlinkedLocalExisting = mutableListOf<TrackEntity>()

        for (existing in existingTracks) {
            when {
                existing.subsonicServerId == serverId -> thisServerExisting += existing
                existing.subsonicServerId != null -> otherServerTracks += existing
                else -> unlinkedLocalExisting += existing
            }
        }

        val usedTrackIds = existingTracks.mapTo(HashSet()) { it.id }
        val consumedExistingIds = HashSet<Long>()
        val matchedIncomingToExisting = LinkedHashMap<String, TrackEntity>()

        // Index 1: exact (serverId, subsonicSongId)
        val existingBySongId = thisServerExisting
            .mapNotNull { track -> track.subsonicSongId?.let { it to track } }
            .toMap()

        val unmatchedAfterPass1 = mutableListOf<TrackEntity>()
        for (incoming in incomingList) {
            val songId = incoming.subsonicSongId!!
            val directMatch = existingBySongId[songId]
            if (directMatch != null && consumedExistingIds.add(directMatch.id)) {
                matchedIncomingToExisting[songId] = directMatch
            } else {
                unmatchedAfterPass1 += incoming
            }
        }

        // Candidate pool for metadata-based deduplication: unlinked local tracks,
        // plus any previously-linked local/downloaded tracks on this server whose songId changed
        val metadataCandidates = buildList {
            addAll(unlinkedLocalExisting)
            addAll(thisServerExisting.filter { it.id !in consumedExistingIds && it.localUri != null })
        }

        // Index 2: normalized (artist, album, title, trackNumber)
        val exactMetadataBuckets = HashMap<String, ArrayDeque<TrackEntity>>()
        for (candidate in metadataCandidates) {
            for (key in exactMetadataKeys(candidate)) {
                exactMetadataBuckets.getOrPut(key) { ArrayDeque() }.addLast(candidate)
            }
        }

        val unmatchedAfterPass2 = mutableListOf<TrackEntity>()
        for (incoming in unmatchedAfterPass1) {
            val songId = incoming.subsonicSongId!!
            val match = findFirstAvailable(exactMetadataKeys(incoming), exactMetadataBuckets, consumedExistingIds)
            if (match != null) {
                consumedExistingIds.add(match.id)
                matchedIncomingToExisting[songId] = match
            } else {
                unmatchedAfterPass2 += incoming
            }
        }

        // Index 3: fuzzy normalized (artist, album, title) fallback (handles missing track numbers / punctuation)
        val fuzzyMetadataBuckets = HashMap<String, MutableList<TrackEntity>>()
        for (candidate in metadataCandidates) {
            if (candidate.id in consumedExistingIds) continue
            for (key in fuzzyMetadataKeys(candidate)) {
                fuzzyMetadataBuckets.getOrPut(key) { mutableListOf() }.add(candidate)
            }
        }

        for (incoming in unmatchedAfterPass2) {
            val songId = incoming.subsonicSongId!!
            val match = findBestFuzzyMatch(incoming, fuzzyMetadataBuckets, consumedExistingIds)
            if (match != null) {
                consumedExistingIds.add(match.id)
                matchedIncomingToExisting[songId] = match
            }
        }

        // Build final merged server tracks
        val upsertedServerTracks = ArrayList<TrackEntity>(incomingList.size)
        for (incoming in incomingList) {
            val songId = incoming.subsonicSongId!!
            val existing = matchedIncomingToExisting[songId]
            val merged = if (existing != null) {
                mergeMatchedPair(serverId = serverId, existing = existing, incoming = incoming)
            } else {
                val id = allocateStableId("subsonic:$serverId:$songId", usedTrackIds)
                incoming.copy(
                    id = id,
                    normalizedTitle = normalizeSortKey(incoming.title),
                    subsonicServerId = serverId,
                    subsonicSongId = songId,
                    localUri = null,
                    localPath = null,
                    downloadStatus = DownloadStatus.NONE,
                )
            }
            upsertedServerTracks += merged
        }

        // Handle tracks previously associated with this server that were removed remotely
        val removedRemoteTrackIds = mutableListOf<Long>()
        val detachedLocalTracks = mutableListOf<TrackEntity>()
        for (existing in thisServerExisting) {
            if (existing.id in consumedExistingIds) continue
            if (existing.localUri != null) {
                // Keep downloaded/local file, detach dead Subsonic link
                detachedLocalTracks += existing.copy(
                    subsonicServerId = null,
                    subsonicSongId = null,
                )
            } else {
                removedRemoteTrackIds += existing.id
            }
        }

        val untouchedLocalTracks = unlinkedLocalExisting.filter { it.id !in consumedExistingIds }
        val mergedTracks = buildList(
            otherServerTracks.size + untouchedLocalTracks.size + detachedLocalTracks.size + upsertedServerTracks.size,
        ) {
            addAll(otherServerTracks)
            addAll(untouchedLocalTracks)
            addAll(detachedLocalTracks)
            addAll(upsertedServerTracks)
        }

        return MergeResult(
            mergedTracks = mergedTracks,
            upsertedServerTracks = upsertedServerTracks,
            removedRemoteTrackIds = removedRemoteTrackIds,
            detachedLocalTracks = detachedLocalTracks,
        )
    }

    private fun mergeMatchedPair(
        serverId: Long,
        existing: TrackEntity,
        incoming: TrackEntity,
    ): TrackEntity {
        val keepLocalTags = existing.hasLocalTagOverrides
        val hasLocalFile = existing.localUri != null

        val finalTitle = if (keepLocalTags) existing.title else incoming.title.ifBlank { existing.title }
        val finalArtist = if (keepLocalTags) existing.artistName else incoming.artistName.ifBlank { existing.artistName }
        val finalAlbum = if (keepLocalTags) existing.albumTitle else incoming.albumTitle.ifBlank { existing.albumTitle }
        val finalAlbumArtist = if (keepLocalTags) existing.albumArtist else incoming.albumArtist ?: existing.albumArtist
        val finalTrackNumber = if (keepLocalTags) existing.trackNumber else incoming.trackNumber ?: existing.trackNumber
        val finalDiscNumber = if (keepLocalTags) existing.discNumber else incoming.discNumber ?: existing.discNumber
        val finalYear = if (keepLocalTags) existing.year else incoming.year ?: existing.year
        val finalGenre = if (keepLocalTags) existing.genre else incoming.genre ?: existing.genre

        val finalDuration = if (hasLocalFile && existing.durationMs > 0L) {
            existing.durationMs
        } else {
            incoming.durationMs.takeIf { it > 0L } ?: existing.durationMs
        }
        val finalCodec = if (hasLocalFile) existing.codec ?: incoming.codec else incoming.codec ?: existing.codec
        val finalBitDepth = if (hasLocalFile) existing.bitDepth ?: incoming.bitDepth else incoming.bitDepth ?: existing.bitDepth
        val finalSampleRate = if (hasLocalFile) existing.sampleRateHz ?: incoming.sampleRateHz else incoming.sampleRateHz ?: existing.sampleRateHz
        val finalBitrate = if (hasLocalFile) existing.bitrateKbps ?: incoming.bitrateKbps else incoming.bitrateKbps ?: existing.bitrateKbps
        val finalRgTrack = if (hasLocalFile) existing.replayGainTrackDb ?: incoming.replayGainTrackDb else incoming.replayGainTrackDb ?: existing.replayGainTrackDb
        val finalRgAlbum = if (hasLocalFile) existing.replayGainAlbumDb ?: incoming.replayGainAlbumDb else incoming.replayGainAlbumDb ?: existing.replayGainAlbumDb

        val finalArtwork = when {
            keepLocalTags && !existing.artworkUri.isNullOrBlank() -> existing.artworkUri
            hasLocalFile -> existing.artworkUri ?: incoming.artworkUri
            else -> incoming.artworkUri ?: existing.artworkUri
        }

        return existing.copy(
            title = finalTitle,
            normalizedTitle = normalizeSortKey(finalTitle),
            artistName = finalArtist,
            albumTitle = finalAlbum,
            albumArtist = finalAlbumArtist,
            trackNumber = finalTrackNumber,
            discNumber = finalDiscNumber,
            year = finalYear,
            genre = finalGenre,
            durationMs = finalDuration,
            codec = finalCodec,
            bitDepth = finalBitDepth,
            sampleRateHz = finalSampleRate,
            bitrateKbps = finalBitrate,
            replayGainTrackDb = finalRgTrack,
            replayGainAlbumDb = finalRgAlbum,
            // Always preserve local file linkage, download status, favorites, and tag override flag
            localUri = existing.localUri,
            localPath = existing.localPath,
            downloadStatus = existing.downloadStatus,
            isFavorite = existing.isFavorite || incoming.isFavorite,
            hasLocalTagOverrides = existing.hasLocalTagOverrides,
            subsonicServerId = serverId,
            subsonicSongId = incoming.subsonicSongId,
            dateAddedEpochMs = existing.dateAddedEpochMs.takeIf { it > 0L } ?: incoming.dateAddedEpochMs,
            artworkUri = finalArtwork,
        )
    }

    /**
     * Rebuilds normalized relational [TrackEntity], [AlbumEntity], and [ArtistEntity] rows from
     * a unified track list, using the exact same grouping & FNV-1a ID derivation as LocalLibraryScanner.
     */
    fun buildRelationalEntities(
        tracks: List<TrackEntity>,
    ): Triple<List<TrackEntity>, List<AlbumEntity>, List<ArtistEntity>> {
        if (tracks.isEmpty()) return Triple(emptyList(), emptyList(), emptyList())

        val artistIdByKey = LinkedHashMap<String, Long>()
        val artistDisplayNameById = LinkedHashMap<Long, String>()

        fun resolveArtistId(name: String, hint: Long): Long {
            val key = normalizeSortKey(name)
            return artistIdByKey.getOrPut(key) {
                val assigned = if (hint > 0L && !artistDisplayNameById.containsKey(hint)) {
                    hint
                } else {
                    var candidate = stablePositiveId("artist:$key")
                    while (artistDisplayNameById.containsKey(candidate)) {
                        candidate++
                    }
                    candidate
                }
                artistDisplayNameById[assigned] = name
                assigned
            }
        }

        val albumIdByKey = LinkedHashMap<String, Long>()
        val usedAlbumIds = HashSet<Long>()

        fun resolveAlbumId(albumTitle: String, primaryArtist: String, hint: Long): Long {
            val key = "${normalizeSortKey(albumTitle)}|${normalizeSortKey(primaryArtist)}"
            return albumIdByKey.getOrPut(key) {
                if (hint > 0L && usedAlbumIds.add(hint)) {
                    hint
                } else {
                    var candidateId = stablePositiveId("album:$key")
                    while (!usedAlbumIds.add(candidateId)) {
                        candidateId++
                    }
                    candidateId
                }
            }
        }

        val normalizedTracks = tracks.map { track ->
            val albumPrimaryArtist = track.albumArtist?.takeIf { it.isNotBlank() } ?: track.artistName
            val resolvedArtistId = resolveArtistId(track.artistName, track.artistId)
            resolveArtistId(
                albumPrimaryArtist,
                if (albumPrimaryArtist == track.artistName) resolvedArtistId else 0L,
            )
            val resolvedAlbumId = resolveAlbumId(track.albumTitle, albumPrimaryArtist, track.albumId)

            track.copy(
                normalizedTitle = normalizeSortKey(track.title),
                artistId = resolvedArtistId,
                albumId = resolvedAlbumId,
            )
        }

        val albums = normalizedTracks
            .groupBy { it.albumId }
            .map { (albumId, albumTracks) ->
                val sample = albumTracks.first()
                val primaryArtistName = sample.albumArtist?.takeIf { it.isNotBlank() } ?: sample.artistName
                val albumArtistId = artistIdByKey[normalizeSortKey(primaryArtistName)] ?: sample.artistId
                AlbumEntity(
                    id = albumId,
                    title = sample.albumTitle,
                    artistId = albumArtistId,
                    artistName = primaryArtistName,
                    year = albumTracks.mapNotNull { it.year }.maxOrNull(),
                    trackCount = albumTracks.size,
                    totalDurationMs = albumTracks.sumOf { it.durationMs },
                    artworkUri = albumTracks.firstNotNullOfOrNull { it.artworkUri },
                    dateAddedEpochMs = albumTracks.maxOfOrNull { it.dateAddedEpochMs } ?: 0L,
                )
            }

        val albumsByArtistId = albums.groupBy { it.artistId }
        val tracksByArtistId = normalizedTracks.groupBy { it.artistId }

        val artists = tracksByArtistId.keys
            .union(albumsByArtistId.keys)
            .map { artistId ->
                val artistTracks = tracksByArtistId[artistId].orEmpty()
                val artistAlbums = albumsByArtistId[artistId].orEmpty()
                val name = artistDisplayNameById[artistId]
                    ?: artistTracks.firstOrNull()?.artistName
                    ?: artistAlbums.firstOrNull()?.artistName
                    ?: UNKNOWN_ARTIST
                val distinctAlbumIds = artistTracks.map { it.albumId }.toSet() +
                    artistAlbums.map { it.id }.toSet()
                ArtistEntity(
                    id = artistId,
                    name = name,
                    albumCount = distinctAlbumIds.size,
                    trackCount = artistTracks.size,
                    artworkUri = artistAlbums.firstNotNullOfOrNull { it.artworkUri }
                        ?: artistTracks.firstNotNullOfOrNull { it.artworkUri },
                )
            }

        return Triple(normalizedTracks, albums, artists)
    }

    private fun exactMetadataKeys(track: TrackEntity): List<String> {
        val trackNum = track.trackNumber ?: return emptyList()
        val normTitle = normalizeSortKey(track.title)
        val normAlbum = normalizeSortKey(track.albumTitle)
        if (normTitle.isEmpty() || normAlbum.isEmpty()) return emptyList()

        val artists = linkedSetOf(normalizeSortKey(track.artistName))
        track.albumArtist?.takeIf { it.isNotBlank() }?.let { artists.add(normalizeSortKey(it)) }
        artists.remove("")

        return artists.map { artistKey -> "$artistKey|$normAlbum|$normTitle|$trackNum" }
    }

    private fun fuzzyMetadataKeys(track: TrackEntity): List<String> {
        val fuzzyTitle = normalizeFuzzyKey(track.title)
        val fuzzyAlbum = normalizeFuzzyKey(track.albumTitle)
        if (fuzzyTitle.isEmpty() || fuzzyAlbum.isEmpty()) return emptyList()

        val artists = linkedSetOf(normalizeFuzzyKey(track.artistName))
        track.albumArtist?.takeIf { it.isNotBlank() }?.let { artists.add(normalizeFuzzyKey(it)) }
        artists.remove("")

        return artists.map { artistKey -> "$artistKey|$fuzzyAlbum|$fuzzyTitle" }
    }

    private fun findFirstAvailable(
        keys: List<String>,
        buckets: Map<String, ArrayDeque<TrackEntity>>,
        consumedIds: Set<Long>,
    ): TrackEntity? {
        for (key in keys) {
            val queue = buckets[key] ?: continue
            while (queue.isNotEmpty()) {
                val candidate = queue.removeFirst()
                if (candidate.id !in consumedIds) {
                    return candidate
                }
            }
        }
        return null
    }

    private fun findBestFuzzyMatch(
        incoming: TrackEntity,
        buckets: Map<String, List<TrackEntity>>,
        consumedIds: Set<Long>,
    ): TrackEntity? {
        val candidates = linkedSetOf<TrackEntity>()
        for (key in fuzzyMetadataKeys(incoming)) {
            buckets[key]?.forEach { candidate ->
                if (candidate.id !in consumedIds) {
                    candidates.add(candidate)
                }
            }
        }
        if (candidates.isEmpty()) return null

        // If both sides have non-null, conflicting track numbers, reject mismatch unless duration clearly matches
        val compatible = candidates.filter { candidate ->
            val tracksConflict = incoming.trackNumber != null &&
                candidate.trackNumber != null &&
                incoming.trackNumber != candidate.trackNumber
            val durationCompatible = incoming.durationMs <= 0L ||
                candidate.durationMs <= 0L ||
                abs(incoming.durationMs - candidate.durationMs) <= FUZZY_DURATION_TOLERANCE_MS
            !tracksConflict && durationCompatible
        }
        if (compatible.isEmpty()) return null

        return compatible.minByOrNull { candidate ->
            if (incoming.durationMs > 0L && candidate.durationMs > 0L) {
                abs(incoming.durationMs - candidate.durationMs)
            } else {
                0L
            }
        }
    }

    internal fun normalizeSortKey(value: String): String {
        val decomposed = Normalizer.normalize(value.trim(), Normalizer.Form.NFD)
        return COMBINING_DIACRITICS.replace(decomposed, "").lowercase(Locale.US)
    }

    internal fun normalizeFuzzyKey(value: String): String {
        val normalized = normalizeSortKey(value).replace("&", " and ")
        return NON_ALPHANUMERIC.replace(normalized, " ").trim()
    }

    private fun allocateStableId(key: String, usedIds: MutableSet<Long>): Long {
        var id = stablePositiveId(key)
        while (!usedIds.add(id)) {
            id++
            if (id <= 0L) id = 1L
        }
        return id
    }

    internal fun stablePositiveId(key: String): Long {
        var hash = -3750763034362895579L // FNV-1a 64-bit offset basis
        for (ch in key) {
            hash = hash xor ch.code.toLong()
            hash *= 1099511628211L
        }
        val positive = hash and Long.MAX_VALUE
        return if (positive == 0L) 1L else positive
    }

    private fun inferCodecFromSubsonic(suffix: String?, contentType: String?): String? {
        when (suffix?.trim()?.lowercase(Locale.US)) {
            "flac" -> return "FLAC"
            "alac" -> return "ALAC"
            "ape" -> return "APE"
            "wav" -> return "WAV"
            "wv" -> return "WV"
            "aiff", "aif" -> return "AIFF"
            "dsf", "dff" -> return "DSD"
            "opus" -> return "OPUS"
            "ogg", "oga" -> return "OGG"
            "mp3" -> return "MP3"
            "aac", "m4a" -> return "AAC"
            "wma" -> return "WMA"
        }
        val mime = contentType?.lowercase(Locale.US) ?: return null
        return when {
            mime.contains("flac") -> "FLAC"
            mime.contains("alac") -> "ALAC"
            mime.contains("opus") -> "OPUS"
            mime.contains("ogg") || mime.contains("vorbis") -> "OGG"
            mime.contains("mpeg") || mime.contains("mp3") -> "MP3"
            mime.contains("mp4") || mime.contains("aac") || mime.contains("m4a") -> "AAC"
            mime.contains("wav") -> "WAV"
            mime.contains("aiff") -> "AIFF"
            mime.contains("wma") -> "WMA"
            else -> null
        }
    }

    private fun parseIsoEpochMs(isoDate: String): Long? =
        runCatching { Instant.parse(isoDate).toEpochMilli() }.getOrNull()
}
