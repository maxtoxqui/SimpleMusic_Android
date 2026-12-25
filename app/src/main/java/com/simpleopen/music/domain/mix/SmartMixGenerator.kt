package com.simpleopen.music.domain.mix

import com.simpleopen.music.domain.model.Track
import com.simpleopen.music.domain.model.TrackPlayHistory
import java.util.Locale
import kotlin.random.Random

/**
 * Pure-Kotlin generator for all 7 dynamic Smart Mix types with artist spacing,
 * artist stratification, dormant gem detection, genre/decade bucketing, and offline safety.
 */
object SmartMixGenerator {

    const val DEFAULT_TARGET_SIZE = 30
    const val DAY_MS = 24L * 60L * 60L * 1000L

    private val LOSSLESS_CODECS = setOf("FLAC", "ALAC", "WAV", "APE", "WV", "AIFF", "DSD")

    /**
     * Greedily spaces tracks so the same artist never appears back-to-back when alternatives exist,
     * and avoids repeating either of the last two artists when 3+ distinct artists remain.
     */
    fun spaceByArtist(tracks: List<Track>): List<Track> {
        if (tracks.size <= 2) return tracks

        val buckets = LinkedHashMap<Long, ArrayDeque<Track>>()
        for (track in tracks) {
            buckets.getOrPut(track.artistId) { ArrayDeque() }.addLast(track)
        }
        if (buckets.size <= 1) return tracks

        val result = ArrayList<Track>(tracks.size)
        val recentArtistIds = ArrayDeque<Long>()

        while (buckets.isNotEmpty()) {
            val remainingArtists = buckets.size
            val avoidIds = when {
                remainingArtists >= 3 -> recentArtistIds.toSet()
                recentArtistIds.isNotEmpty() -> setOf(recentArtistIds.last())
                else -> emptySet()
            }

            val chosenEntry = buckets.entries
                .filter { it.key !in avoidIds }
                .maxByOrNull { it.value.size }
                ?: buckets.entries.maxByOrNull { it.value.size }
                ?: break

            val chosenArtistId = chosenEntry.key
            val queue = chosenEntry.value
            result += queue.removeFirst()
            if (queue.isEmpty()) {
                buckets.remove(chosenArtistId)
            }

            recentArtistIds.addLast(chosenArtistId)
            while (recentArtistIds.size > 2) {
                recentArtistIds.removeFirst()
            }
        }
        return result
    }

    fun generateWeeklyTopMix(
        weeklyTopTracks: List<Track>,
        targetSize: Int = DEFAULT_TARGET_SIZE,
    ): List<Track> = spaceByArtist(weeklyTopTracks.distinctBy { it.id }).take(targetSize)

    fun generateMonthlyTopMix(
        monthlyTopTracks: List<Track>,
        targetSize: Int = DEFAULT_TARGET_SIZE,
    ): List<Track> = spaceByArtist(monthlyTopTracks.distinctBy { it.id }).take(targetSize)

    /**
     * Artist-stratified unplayed/deep-cuts mix: shuffles each artist's 0-play tracks and
     * round-robins across shuffled artists so no single prolific artist monopolizes the mix.
     */
    fun generateUnplayedDeepCuts(
        allTracks: List<Track>,
        playHistory: Map<Long, TrackPlayHistory>,
        targetSize: Int = DEFAULT_TARGET_SIZE,
        random: Random = Random.Default,
    ): List<Track> {
        val unplayed = allTracks
            .distinctBy { it.id }
            .filter { (playHistory[it.id]?.playCount ?: 0) == 0 }
        if (unplayed.isEmpty()) return emptyList()

        val byArtist = unplayed
            .groupBy { it.artistId }
            .values
            .map { ArrayDeque(it.shuffled(random)) }
            .shuffled(random)
            .toMutableList()

        val result = ArrayList<Track>(minOf(targetSize, unplayed.size))
        while (result.size < targetSize && byArtist.isNotEmpty()) {
            val iterator = byArtist.iterator()
            while (iterator.hasNext() && result.size < targetSize) {
                val queue = iterator.next()
                result += queue.removeFirst()
                if (queue.isEmpty()) {
                    iterator.remove()
                }
            }
        }
        return spaceByArtist(result)
    }

    /**
     * Tracks played at least [minPlays] times historically whose last play is older than [dormantDays].
     */
    fun generateForgottenGems(
        allTracks: List<Track>,
        playHistory: Map<Long, TrackPlayHistory>,
        nowMs: Long,
        minPlays: Int = 3,
        dormantDays: Int = 30,
        targetSize: Int = DEFAULT_TARGET_SIZE,
    ): List<Track> {
        val cutoffMs = (nowMs - dormantDays * DAY_MS).coerceAtLeast(0L)
        val candidates = allTracks
            .distinctBy { it.id }
            .mapNotNull { track ->
                val history = playHistory[track.id] ?: return@mapNotNull null
                if (history.playCount >= minPlays && history.lastPlayedAtEpochMs <= cutoffMs) {
                    track to history
                } else {
                    null
                }
            }
            .sortedWith(
                compareByDescending<Pair<Track, TrackPlayHistory>> { it.second.playCount }
                    .thenBy { it.second.lastPlayedAtEpochMs }
                    .thenBy { it.first.id },
            )
            .map { it.first }

        return spaceByArtist(candidates).take(targetSize)
    }

    fun discoverTopGenres(
        allTracks: List<Track>,
        minTracks: Int = 3,
        maxGenres: Int = 5,
    ): List<Pair<String, Int>> {
        val grouped = LinkedHashMap<String, MutableList<String>>()
        for (track in allTracks) {
            val raw = track.genre?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            val key = normalizeGenreKey(raw)
            grouped.getOrPut(key) { mutableListOf() }.add(raw)
        }
        return grouped.values
            .filter { it.size >= minTracks }
            .map { names ->
                // Pick the most frequent casing for display
                val canonical = names.groupingBy { it }.eachCount().maxByOrNull { it.value }!!.key
                canonical to names.size
            }
            .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first.lowercase(Locale.ROOT) })
            .take(maxGenres)
    }

    fun generateGenreMix(
        allTracks: List<Track>,
        genre: String,
        playHistory: Map<Long, TrackPlayHistory> = emptyMap(),
        targetSize: Int = DEFAULT_TARGET_SIZE,
        random: Random = Random.Default,
    ): List<Track> {
        val targetKey = normalizeGenreKey(genre)
        if (targetKey.isEmpty()) return emptyList()
        val matching = allTracks
            .distinctBy { it.id }
            .filter { it.genre?.let(::normalizeGenreKey) == targetKey }
        return buildBlendedMix(matching, playHistory, targetSize, random)
    }

    fun discoverTopDecades(
        allTracks: List<Track>,
        minTracks: Int = 3,
        maxDecades: Int = 5,
    ): List<Pair<Int, Int>> {
        return allTracks
            .mapNotNull { decadeOf(it.year) }
            .groupingBy { it }
            .eachCount()
            .entries
            .filter { it.value >= minTracks }
            .sortedWith(compareByDescending<Map.Entry<Int, Int>> { it.value }.thenByDescending { it.key })
            .take(maxDecades)
            .map { it.key to it.value }
    }

    fun generateDecadeMix(
        allTracks: List<Track>,
        decadeStartYear: Int,
        playHistory: Map<Long, TrackPlayHistory> = emptyMap(),
        targetSize: Int = DEFAULT_TARGET_SIZE,
        random: Random = Random.Default,
    ): List<Track> {
        val matching = allTracks
            .distinctBy { it.id }
            .filter { decadeOf(it.year) == decadeStartYear }
        return buildBlendedMix(matching, playHistory, targetSize, random)
    }

    /**
     * Blends ~30% seed artist tracks with ~70% similar pool (remote Subsonic similar songs first,
     * then tracks from matched similar artists, then genre-matched local tracks), spaced by artist.
     */
    fun generateArtistRadio(
        seedArtistId: Long,
        allTracks: List<Track>,
        remoteSimilarTracks: List<Track> = emptyList(),
        similarArtistIds: Set<Long> = emptySet(),
        targetSize: Int = DEFAULT_TARGET_SIZE,
        random: Random = Random.Default,
    ): List<Track> {
        val uniqueLibrary = allTracks.distinctBy { it.id }
        val seedTracks = uniqueLibrary.filter { it.artistId == seedArtistId }
        val seedGenres = seedTracks
            .mapNotNull { it.genre?.let(::normalizeGenreKey)?.takeIf(String::isNotEmpty) }
            .toSet()

        val similarArtistTracks = uniqueLibrary.filter {
            it.artistId != seedArtistId && it.artistId in similarArtistIds
        }
        val genreFallbackTracks = if (seedGenres.isNotEmpty()) {
            uniqueLibrary.filter {
                it.artistId != seedArtistId &&
                    it.artistId !in similarArtistIds &&
                    it.genre?.let(::normalizeGenreKey) in seedGenres
            }
        } else {
            emptyList()
        }

        val remotePool = remoteSimilarTracks
            .distinctBy { it.id }
            .filter { it.artistId != seedArtistId }
            .shuffled(random)
        val orderedSimilarPool = (
            remotePool +
                similarArtistTracks.shuffled(random) +
                genreFallbackTracks.shuffled(random)
            ).distinctBy { it.id }

        val seedQuota = if (orderedSimilarPool.isEmpty()) {
            targetSize
        } else {
            ((targetSize * 3) / 10).coerceAtLeast(1)
        }

        val favoriteSeeds = seedTracks.filter { it.isFavorite }.shuffled(random)
        val regularSeeds = seedTracks.filterNot { it.isFavorite }.shuffled(random)
        val chosenSeed = (favoriteSeeds + regularSeeds).take(seedQuota)
        val chosenIds = chosenSeed.map { it.id }.toHashSet()
        val chosenSimilar = orderedSimilarPool
            .filter { it.id !in chosenIds }
            .take((targetSize - chosenSeed.size).coerceAtLeast(0))

        val combined = (chosenSeed + chosenSimilar).toMutableList()
        // If similar pool was sparse, backfill with remaining seed artist tracks.
        if (combined.size < targetSize) {
            val existingIds = combined.map { it.id }.toHashSet()
            combined += seedTracks
                .filter { it.id !in existingIds }
                .shuffled(random)
                .take(targetSize - combined.size)
        }

        return spaceByArtist(combined).take(targetSize)
    }

    /**
     * Strictly filters to local or downloaded files, favoring favorites, lossless audio, and variety.
     */
    fun generateOfflineOnlyMix(
        allTracks: List<Track>,
        playHistory: Map<Long, TrackPlayHistory> = emptyMap(),
        targetSize: Int = DEFAULT_TARGET_SIZE,
        random: Random = Random.Default,
    ): List<Track> {
        val offlineTracks = allTracks
            .distinctBy { it.id }
            .filter { !it.localUri.isNullOrBlank() || !it.localPath.isNullOrBlank() }
        if (offlineTracks.isEmpty()) return emptyList()

        val favoritesOrLossless = offlineTracks
            .filter { it.isFavorite || isLossless(it) }
            .shuffled(random)
        val others = offlineTracks
            .filterNot { it.isFavorite || isLossless(it) }
            .shuffled(random)

        val priorityQuota = ((targetSize * 7) / 10).coerceAtLeast(1)
        val selected = (
            favoritesOrLossless.take(priorityQuota) +
                others.take((targetSize - minOf(priorityQuota, favoritesOrLossless.size)).coerceAtLeast(0))
            ).distinctBy { it.id }.toMutableList()
        if (selected.size < targetSize) {
            val selectedIds = selected.map { it.id }.toHashSet()
            selected += favoritesOrLossless
                .filter { it.id !in selectedIds }
                .take(targetSize - selected.size)
        }
        return spaceByArtist(selected).take(targetSize)
    }

    private fun buildBlendedMix(
        candidates: List<Track>,
        playHistory: Map<Long, TrackPlayHistory>,
        targetSize: Int,
        random: Random,
    ): List<Track> {
        if (candidates.isEmpty()) return emptyList()
        val favoritesAndPlayed = candidates
            .filter { it.isFavorite || (playHistory[it.id]?.playCount ?: 0) > 0 }
            .shuffled(random)
        val discovery = candidates
            .filterNot { it.isFavorite || (playHistory[it.id]?.playCount ?: 0) > 0 }
            .shuffled(random)

        val favQuota = ((targetSize * 6) / 10).coerceAtLeast(1)
        val selected = (favoritesAndPlayed.take(favQuota) + discovery).distinctBy { it.id }.toMutableList()
        if (selected.size < targetSize) {
            val selectedIds = selected.map { it.id }.toHashSet()
            selected += favoritesAndPlayed.filter { it.id !in selectedIds }.take(targetSize - selected.size)
        }
        return spaceByArtist(selected).take(targetSize)
    }

    private fun normalizeGenreKey(raw: String): String =
        raw.trim().lowercase(Locale.ROOT)

    private fun decadeOf(year: Int?): Int? {
        if (year == null || year !in 1900..2100) return null
        return (year / 10) * 10
    }

    private fun isLossless(track: Track): Boolean {
        val codec = track.codec?.uppercase(Locale.US) ?: return false
        return codec in LOSSLESS_CODECS
    }
}
