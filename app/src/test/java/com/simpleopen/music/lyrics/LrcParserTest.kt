package com.simpleopen.music.lyrics

import com.simpleopen.music.domain.lyrics.LrcParser
import com.simpleopen.music.domain.model.LyricLine
import com.simpleopen.music.domain.model.LyricWord
import com.simpleopen.music.domain.model.ParsedLyrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LrcParserTest {

    @Test
    fun parse_standardLineSyncedWithMetadataAndBom() {
        val raw = """
            |${'\uFEFF'}[ti:Echoes]
            |[ar:Pink Floyd]
            |[al:Meddle]
            |[by:TestAuthor]
            |[00:05.50]Overhead the albatross
            |[00:10.250]Hangs motionless upon the air
            |[01:02.1]And deep beneath the rolling waves
        """.trimMargin()

        val parsed = LrcParser.parse(raw)
        assertTrue(parsed.isSynced)
        assertEquals("Echoes", parsed.title)
        assertEquals("Pink Floyd", parsed.artist)
        assertEquals("Meddle", parsed.album)
        assertEquals(3, parsed.lines.size)
        assertEquals(5_500L, parsed.lines[0].timestampMs)
        assertEquals("Overhead the albatross", parsed.lines[0].text)
        assertEquals(10_250L, parsed.lines[1].timestampMs)
        assertEquals(62_100L, parsed.lines[2].timestampMs)
    }

    @Test
    fun parse_multiTimestampLinesAreExpandedAndSorted() {
        val raw = """
            |[00:30.00]Verse two
            |[00:10.00][01:00.50]Repeated chorus
            |[00:20.00]Verse one
        """.trimMargin()

        val parsed = LrcParser.parse(raw)
        assertTrue(parsed.isSynced)
        assertEquals(listOf(10_000L, 20_000L, 30_000L, 60_500L), parsed.lines.map { it.timestampMs })
        assertEquals("Repeated chorus", parsed.lines[0].text)
        assertEquals("Repeated chorus", parsed.lines[3].text)
    }

    @Test
    fun parse_offsetShiftsLyricsEarlierWhenPositiveAndLaterWhenNegative() {
        val positiveOffset = LrcParser.parse("[offset:+500]\n[00:02.00]Line A\n[00:00.30]Line Early")
        assertEquals(500L, positiveOffset.offsetMs)
        assertEquals(0L, positiveOffset.lines[0].timestampMs)
        assertEquals(1_500L, positiveOffset.lines[1].timestampMs)

        val negativeOffset = LrcParser.parse("[offset:-750]\n[00:02.00]Line A")
        assertEquals(-750L, negativeOffset.offsetMs)
        assertEquals(2_750L, negativeOffset.lines[0].timestampMs)
    }

    @Test
    fun parse_enhancedWordSyncedTags() {
        val raw = "[00:12.00]<00:12.00>Hello <00:12.50>beautiful <00:13.20>world"
        val parsed = LrcParser.parse(raw)

        assertTrue(parsed.isSynced)
        assertEquals(1, parsed.lines.size)
        val line = parsed.lines[0]
        assertEquals("Hello beautiful world", line.text)
        assertEquals(3, line.words.size)
        assertEquals(12_000L, line.words[0].timestampMs)
        assertEquals(12_500L, line.words[1].timestampMs)
        assertEquals(13_200L, line.words[2].timestampMs)

        assertEquals(-1, LrcParser.findActiveWordIndex(line, 11_999L))
        assertEquals(0, LrcParser.findActiveWordIndex(line, 12_200L))
        assertEquals(1, LrcParser.findActiveWordIndex(line, 12_900L))
        assertEquals(2, LrcParser.findActiveWordIndex(line, 15_000L))
    }

    @Test
    fun parse_unsyncedPlainTextFallsBackGracefully() {
        val raw = "[ti:Plain Song]\nFirst line\n\nSecond line\n"
        val parsed = LrcParser.parse(raw)

        assertFalse(parsed.isSynced)
        assertEquals("Plain Song", parsed.title)
        assertEquals(listOf("First line", "Second line"), parsed.lines.map { it.text })
        assertEquals(-1, LrcParser.findActiveLineIndex(parsed, 5_000L))
    }

    @Test
    fun findActiveLineIndex_binarySearchBoundaries() {
        val parsed = LrcParser.parse(
            "[00:05.00]One\n[00:10.00]Two\n[00:15.00]Three\n[00:25.00]Four",
        )
        assertEquals(-1, LrcParser.findActiveLineIndex(parsed, 0L))
        assertEquals(-1, LrcParser.findActiveLineIndex(parsed, 4_999L))
        assertEquals(0, LrcParser.findActiveLineIndex(parsed, 5_000L))
        assertEquals(0, LrcParser.findActiveLineIndex(parsed, 9_999L))
        assertEquals(1, LrcParser.findActiveLineIndex(parsed, 10_000L))
        assertEquals(2, LrcParser.findActiveLineIndex(parsed, 20_000L))
        assertEquals(3, LrcParser.findActiveLineIndex(parsed, 99_000L))
    }

    @Test
    fun formatLrc_serializesAndRoundTripsSyncedAndEnhancedLyrics() {
        val enhanced = ParsedLyrics(
            lines = listOf(
                LyricLine(
                    timestampMs = 5_250L,
                    text = "Sing along",
                    words = listOf(
                        LyricWord(5_250L, "Sing "),
                        LyricWord(5_750L, "along"),
                    ),
                ),
            ),
            isSynced = true,
            title = "Song",
            artist = "Artist",
            album = "Album",
        )

        val lrc = LrcParser.formatLrc(enhanced, rawLrc = null)
        assertTrue(lrc.contains("[ti:Song]"))
        assertTrue(lrc.contains("[ar:Artist]"))
        assertTrue(lrc.contains("[al:Album]"))
        assertTrue(lrc.contains("[00:05.25]<00:05.25>Sing <00:05.75>along"))

        val roundTripped = LrcParser.parse(lrc)
        assertTrue(roundTripped.isSynced)
        assertEquals("Sing along", roundTripped.lines.first().text)
        assertEquals(2, roundTripped.lines.first().words.size)
    }

    @Test
    fun formatTimestamp_formatsCentiseconds() {
        assertEquals("[00:00.00]", LrcParser.formatTimestamp(-100L))
        assertEquals("[00:05.07]", LrcParser.formatTimestamp(5_079L))
        assertEquals("[03:45.60]", LrcParser.formatTimestamp(225_600L))
    }
}
