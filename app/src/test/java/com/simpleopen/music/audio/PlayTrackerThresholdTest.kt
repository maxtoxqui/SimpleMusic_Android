package com.simpleopen.music.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PlayTrackerThresholdTest {

    @Test
    fun standardTrack_qualifiesExactlyAt30SecondsOnce() {
        var now = 1_000L
        val tracker = PlayTracker(clockMs = { now })

        assertNull(tracker.onTrackChanged(trackId = 10L, durationMs = 240_000L, isPlaying = true))

        // 29 seconds elapsed -> not qualified yet
        repeat(29) {
            now += 1_000L
            val step = tracker.onTick()
            assertNull(step.qualifiedPlay)
        }

        // 30th second -> qualifies once
        now += 1_000L
        val qualified = tracker.onTick().qualifiedPlay
        assertNotNull(qualified)
        assertEquals(10L, qualified!!.trackId)
        assertEquals(30_000L, qualified.durationPlayedMs)

        // 35th second -> does NOT emit duplicate qualified play or redundant tick duration update
        now += 5_000L
        val nextStep = tracker.onTick()
        assertNull(nextStep.qualifiedPlay)
        assertNull(nextStep.durationUpdate)

        // Pausing emits the accumulated duration update
        val pauseStep = tracker.onPlayingChanged(false)
        assertNull(pauseStep.qualifiedPlay)
        assertEquals(35_000L, pauseStep.durationUpdate?.durationPlayedMs)
    }

    @Test
    fun shortTrack_usesHalfDurationRuleAndUltraShortUsesMinimum1Second() {
        assertEquals(10_000L, PlayTracker.qualificationThresholdMs(20_000L))
        assertEquals(1_000L, PlayTracker.qualificationThresholdMs(1_500L))
        assertEquals(30_000L, PlayTracker.qualificationThresholdMs(240_000L))
        assertEquals(30_000L, PlayTracker.qualificationThresholdMs(0L))

        var now = 0L
        val tracker = PlayTracker(clockMs = { now })
        tracker.onTrackChanged(trackId = 20L, durationMs = 20_000L, isPlaying = true)

        repeat(9) {
            now += 1_000L
            assertNull(tracker.onTick().qualifiedPlay)
        }
        now += 1_000L
        val qualified = tracker.onTick().qualifiedPlay
        assertNotNull(qualified)
        assertEquals(10_000L, qualified!!.durationPlayedMs)
    }

    @Test
    fun pauseAndResume_excludesPausedTimeAndReportsCappedDurationOnTrackChange() {
        var now = 0L
        val tracker = PlayTracker(clockMs = { now })
        tracker.onTrackChanged(trackId = 30L, durationMs = 35_000L, isPlaying = true)

        // 35s track has a 17.5s (50%) qualification threshold: play 15s in 5s steps first.
        repeat(3) {
            now += 5_000L
            assertNull(tracker.onTick().qualifiedPlay)
        }
        // Pause and wait 10 minutes — paused time must not count.
        tracker.onPlayingChanged(false)
        now += 600_000L
        assertNull(tracker.onTick().qualifiedPlay)

        // Resume and play 5s -> total 20s qualifies (>= 17.5s threshold).
        tracker.onPlayingChanged(true)
        now += 5_000L
        val qualified = tracker.onTick().qualifiedPlay
        assertNotNull(qualified)
        assertEquals(20_000L, qualified!!.durationPlayedMs)

        // Advance past track length (20s -> 40s) -> duration capped at track duration (35s).
        repeat(3) {
            now += 5_000L
            tracker.onTick()
        }
        now += 5_000L
        val endStep = tracker.onTrackEnded()
        assertEquals(35_000L, endStep.durationUpdate?.durationPlayedMs)
    }

    @Test
    fun repeatOneForceNewSession_recordsSecondPlayAndClampsNegativeClockDrift() {
        var now = 100_000L
        val tracker = PlayTracker(clockMs = { now })
        tracker.onTrackChanged(trackId = 40L, durationMs = 60_000L, isPlaying = true)

        // Negative clock jump must be clamped to 0ms rather than subtracting elapsed time.
        now -= 5_000L
        assertNull(tracker.onTick().qualifiedPlay)

        // Play 30s in 5s increments
        repeat(6) {
            now += 5_000L
            tracker.onTick()
        }

        // Repeat One restarts same track ID with forceNewSession = true
        val flushUpdate = tracker.onTrackChanged(
            trackId = 40L,
            durationMs = 60_000L,
            isPlaying = true,
            forceNewSession = true,
        )
        assertNull(flushUpdate) // already reported exactly 30_000ms

        var secondQualified: PlayTracker.QualifiedPlayEvent? = null
        repeat(6) {
            now += 5_000L
            val res = tracker.onTick().qualifiedPlay
            if (res != null) secondQualified = res
        }
        assertNotNull(secondQualified)
        assertEquals(2L, secondQualified!!.sessionId)
    }

    @Test
    fun replayAfterTrackEnded_clearsSessionAndCanRestart() {
        var now = 0L
        val tracker = PlayTracker(clockMs = { now })
        tracker.onTrackChanged(trackId = 50L, durationMs = 20_000L, isPlaying = true)
        org.junit.Assert.assertTrue(tracker.hasActiveSession)

        repeat(2) {
            now += 5_000L
            tracker.onTick()
        }
        now += 5_000L
        val firstEnd = tracker.onTrackEnded()
        assertEquals(15_000L, firstEnd.durationUpdate?.durationPlayedMs)
        org.junit.Assert.assertFalse(tracker.hasActiveSession)

        tracker.onTrackChanged(trackId = 50L, durationMs = 20_000L, isPlaying = true, forceNewSession = true)
        org.junit.Assert.assertTrue(tracker.hasActiveSession)
        now += 5_000L
        assertNull(tracker.onTick().qualifiedPlay)
        now += 5_000L
        val secondPlay = tracker.onTick().qualifiedPlay
        assertNotNull(secondPlay)
        assertEquals(50L, secondPlay!!.trackId)
        assertEquals(2L, secondPlay.sessionId)
    }
}
