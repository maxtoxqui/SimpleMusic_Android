package com.simpleopen.music.domain.artist

import com.simpleopen.music.domain.model.Artist
import com.simpleopen.music.domain.model.CommunityTopTrack
import com.simpleopen.music.domain.model.ResolvedCommunityTrack
import com.simpleopen.music.domain.model.ResolvedSimilarArtist
import com.simpleopen.music.domain.model.SimilarArtistInfo
import com.simpleopen.music.domain.model.Track
import java.text.Normalizer
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-Kotlin title and artist normalizer and fuzzy matcher connecting community hits
 * (ListenBrainz / Last.fm / Subsonic) and similar artists to unified library entries.
 */
object FuzzyTrackMatcher {

    private const val FUZZY_SIMILARITY_THRESHOLD = 0.86

    private val COMBINING_MARKS_REGEX = Regex("""\p{Mn}+""")
    private val APOSTROPHES_REGEX = Regex("""['’`´]""")
    private val PAREN_EDITION_OR_FEAT_REGEX = Regex(
        """\s*[(\[]\s*(?:""" +
            """(?:\d{4}\s*[-–—]?\s*)?remaster(?:ed)?|""" +
            """deluxe|explicit|clean|bonus\s+track|""" +
            """radio\s+edit|single\s+version|album\s+version|original\s+mix|""" +
            """mono|stereo|anniversary(?:\s+edition)?|expanded(?:\s+edition)?|""" +
            """special\s+edition|super\s+deluxe|""" +
            """live\b|acoustic\b|""" +
            """feat\.?\s+|ft\.?\s+|featuring\s+|with\s+""" +
            """)[^)\]]*[)\]]""",
        RegexOption.IGNORE_CASE,
    )
    private val DASH_EDITION_REGEX = Regex(
        """\s+[-–—]\s+(?:\d{4}\s+)?(?:remaster(?:ed)?|deluxe|radio\s+edit|mono|stereo|single\s+version|album\s+version|original\s+mix|expanded|anniversary|bonus\s+track).*$""",
        RegexOption.IGNORE_CASE,
    )
    private val INLINE_FEAT_REGEX = Regex(
        """\s+(?:feat\.?|ft\.?|featuring)\s+.+$""",
        RegexOption.IGNORE_CASE,
    )
    private val NON_ALNUM_REGEX = Regex("""[^a-z0-9]+""")

    private val LOSSLESS_CODECS = setOf("FLAC", "ALAC", "WAV", "APE", "WV", "AIFF", "DSD")

    private data class NormalizedCandidate(
        val track: Track,
        val normalizedTitle: String,
        val tokens: Set<String>,
    )

    fun normalizeTitle(raw: String): String {
        if (raw.isBlank()) return ""
        var cleaned = stripDiacritics(raw).lowercase(Locale.US)
        cleaned = cleaned.replace("&", " and ")
        cleaned = APOSTROPHES_REGEX.replace(cleaned, "")
        // Run repeatedly in case multiple parenthesized tags appear back to back (e.g., "(Live) (2011 Remaster)").
        var previous: String
        do {
            previous = cleaned
            cleaned = PAREN_EDITION_OR_FEAT_REGEX.replace(cleaned, " ")
        } while (cleaned != previous)
        cleaned = DASH_EDITION_REGEX.replace(cleaned, " ")
        cleaned = INLINE_FEAT_REGEX.replace(cleaned, " ")
        cleaned = NON_ALNUM_REGEX.replace(cleaned, " ").trim()
        return cleaned
    }

    fun normalizeArtistName(raw: String): String {
        if (raw.isBlank()) return ""
        var cleaned = stripDiacritics(raw).lowercase(Locale.US)
        cleaned = cleaned.replace("&", " and ")
        cleaned = APOSTROPHES_REGEX.replace(cleaned, "")
        cleaned = NON_ALNUM_REGEX.replace(cleaned, " ").trim()
        return cleaned
    }

    fun matchCommunityTrack(
        communityTitle: String,
        candidateTracks: List<Track>,
    ): Track? {
        if (candidateTracks.isEmpty()) return null
        val normQuery = normalizeTitle(communityTitle)
        if (normQuery.isEmpty()) return null
        val prepared = prepareCandidates(candidateTracks)
        return matchNormalizedTitle(normQuery, prepared)
    }

    fun matchCommunityTracks(
        communityTracks: List<CommunityTopTrack>,
        libraryTracks: List<Track>,
    ): List<ResolvedCommunityTrack> {
        if (communityTracks.isEmpty()) return emptyList()
        val prepared = prepareCandidates(libraryTracks)
        val seenKeys = HashSet<String>()
        val result = ArrayList<ResolvedCommunityTrack>(communityTracks.size)

        for (item in communityTracks) {
            val normKey = normalizeTitle(item.title)
            if (normKey.isEmpty() || !seenKeys.add(normKey)) continue
            val matched = if (prepared.isNotEmpty()) matchNormalizedTitle(normKey, prepared) else null
            result += ResolvedCommunityTrack(
                rank = result.size + 1,
                communityTrack = item,
                matchedLibraryTrack = matched,
            )
        }
        return result
    }

    private fun prepareCandidates(candidateTracks: List<Track>): List<NormalizedCandidate> {
        if (candidateTracks.isEmpty()) return emptyList()
        return candidateTracks.mapNotNull { track ->
            val norm = normalizeTitle(track.title.ifBlank { track.normalizedTitle })
            if (norm.isEmpty()) {
                null
            } else {
                NormalizedCandidate(
                    track = track,
                    normalizedTitle = norm,
                    tokens = norm.split(' ').filter { it.isNotEmpty() }.toSet(),
                )
            }
        }
    }

    private fun matchNormalizedTitle(
        normQuery: String,
        normalizedCandidates: List<NormalizedCandidate>,
    ): Track? {
        // 1. Exact normalized title match (prefer local/downloaded -> lossless -> lowest id)
        val exactMatches = normalizedCandidates
            .filter { it.normalizedTitle == normQuery }
            .map { it.track }
        if (exactMatches.isNotEmpty()) {
            return pickPreferredTrack(exactMatches)
        }

        // 2. Fuzzy fallback for sufficiently descriptive titles
        if (normQuery.length < 5) return null
        val queryTokens = normQuery.split(' ').filter { it.isNotEmpty() }.toSet()

        var bestScore = 0.0
        val bestCandidates = mutableListOf<Track>()

        for (candidate in normalizedCandidates) {
            val similarity = normalizedLevenshteinSimilarity(normQuery, candidate.normalizedTitle)
            val tokenSetMatch = queryTokens.size >= 2 && queryTokens == candidate.tokens

            val score = when {
                similarity >= FUZZY_SIMILARITY_THRESHOLD -> similarity
                tokenSetMatch -> FUZZY_SIMILARITY_THRESHOLD
                else -> 0.0
            }

            if (score > 0.0) {
                if (score > bestScore + 1e-6) {
                    bestScore = score
                    bestCandidates.clear()
                    bestCandidates += candidate.track
                } else if (kotlin.math.abs(score - bestScore) <= 1e-6) {
                    bestCandidates += candidate.track
                }
            }
        }

        return if (bestCandidates.isNotEmpty()) pickPreferredTrack(bestCandidates) else null
    }

    fun matchSimilarArtists(
        similarArtists: List<SimilarArtistInfo>,
        libraryArtists: List<Artist>,
    ): List<ResolvedSimilarArtist> {
        if (similarArtists.isEmpty()) return emptyList()

        val exactArtistIndex = HashMap<String, Artist>(libraryArtists.size)
        val noTheArtistIndex = HashMap<String, Artist>(libraryArtists.size)
        for (artist in libraryArtists) {
            val norm = normalizeArtistName(artist.name)
            if (norm.isNotEmpty()) {
                exactArtistIndex.putIfAbsent(norm, artist)
                val strippedThe = norm.removePrefix("the ").trim()
                if (strippedThe.isNotEmpty()) {
                    noTheArtistIndex.putIfAbsent(strippedThe, artist)
                }
            }
        }

        val seenKeys = HashSet<String>()
        val result = ArrayList<ResolvedSimilarArtist>(similarArtists.size)
        for (similar in similarArtists) {
            val norm = normalizeArtistName(similar.name)
            if (norm.isEmpty() || !seenKeys.add(norm)) continue
            val strippedThe = norm.removePrefix("the ").trim()
            val matched = exactArtistIndex[norm] ?: noTheArtistIndex[strippedThe]
            result += ResolvedSimilarArtist(
                name = similar.name,
                imageUrl = similar.imageUrl ?: matched?.artworkUri,
                libraryArtistId = matched?.id,
            )
        }
        return result
    }

    private fun pickPreferredTrack(candidates: List<Track>): Track {
        return candidates.minWith(
            compareByDescending<Track> { !it.localUri.isNullOrBlank() || !it.localPath.isNullOrBlank() }
                .thenByDescending { isLossless(it) }
                .thenByDescending { it.bitDepth ?: 0 }
                .thenByDescending { it.sampleRateHz ?: 0 }
                .thenByDescending { it.bitrateKbps ?: 0 }
                .thenBy { it.id },
        )
    }

    private fun isLossless(track: Track): Boolean {
        val codec = track.codec?.uppercase(Locale.US) ?: return false
        return codec in LOSSLESS_CODECS
    }

    private fun stripDiacritics(raw: String): String {
        val decomposed = Normalizer.normalize(raw, Normalizer.Form.NFD)
        return COMBINING_MARKS_REGEX.replace(decomposed, "")
    }

    internal fun normalizedLevenshteinSimilarity(a: String, b: String): Double {
        if (a == b) return 1.0
        val maxLen = max(a.length, b.length)
        if (maxLen == 0) return 1.0
        val dist = levenshteinDistance(a, b)
        return 1.0 - (dist.toDouble() / maxLen.toDouble())
    }

    private fun levenshteinDistance(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        var curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            val ca = a[i - 1]
            for (j in 1..b.length) {
                val cost = if (ca == b[j - 1]) 0 else 1
                curr[j] = min(
                    min(curr[j - 1] + 1, prev[j] + 1),
                    prev[j - 1] + cost,
                )
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[b.length]
    }
}
