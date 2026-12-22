package com.simpleopen.music.audio

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SleepTimerManagerTest {

    @Test
    fun `countdown ticks down and invokes expiration callback`() = runTest {
        val manager = SleepTimerManager(scope = this, tickIntervalMs = 1_000L)
        var expiredCount = 0

        manager.startCountdown(durationMs = 3_000L) { expiredCount++ }

        assertTrue(manager.state.value.isActive)
        assertEquals(3_000L, manager.state.value.remainingMs)
        assertFalse(manager.state.value.stopAfterCurrentTrack)

        advanceTimeBy(1_000L)
        runCurrent()
        assertEquals(2_000L, manager.state.value.remainingMs)
        assertEquals(0, expiredCount)

        advanceTimeBy(1_000L)
        runCurrent()
        assertEquals(1_000L, manager.state.value.remainingMs)
        assertEquals(0, expiredCount)

        advanceTimeBy(1_000L)
        runCurrent()
        assertEquals(1, expiredCount)
        assertFalse(manager.state.value.isActive)
        assertEquals(0L, manager.state.value.remainingMs)
    }

    @Test
    fun `cancel stops countdown and prevents callback invocation`() = runTest {
        val manager = SleepTimerManager(scope = this, tickIntervalMs = 1_000L)
        var expired = false

        manager.startMinutes(minutes = 1) { expired = true }
        assertTrue(manager.state.value.isActive)
        assertEquals(60_000L, manager.state.value.remainingMs)

        advanceTimeBy(15_000L)
        runCurrent()
        assertEquals(45_000L, manager.state.value.remainingMs)

        manager.cancel()
        assertFalse(manager.state.value.isActive)
        assertEquals(0L, manager.state.value.remainingMs)

        advanceTimeBy(60_000L)
        runCurrent()
        assertFalse(expired)
    }

    @Test
    fun `end of track mode triggers on track end and resets state`() = runTest {
        val manager = SleepTimerManager(scope = this)
        var expiredCount = 0

        manager.startEndOfTrack { expiredCount++ }
        assertTrue(manager.state.value.isActive)
        assertTrue(manager.state.value.stopAfterCurrentTrack)
        assertEquals(0L, manager.state.value.remainingMs)

        val triggered = manager.onTrackEnded()
        assertTrue(triggered)
        assertEquals(1, expiredCount)
        assertFalse(manager.state.value.isActive)
        assertFalse(manager.state.value.stopAfterCurrentTrack)

        // Subsequent track endings should be no-ops
        assertFalse(manager.onTrackEnded())
        assertEquals(1, expiredCount)
    }

    @Test
    fun `starting end of track cancels any active countdown`() = runTest {
        val manager = SleepTimerManager(scope = this, tickIntervalMs = 1_000L)
        var countdownExpired = false
        var endOfTrackExpired = false

        manager.startCountdown(5_000L) { countdownExpired = true }
        manager.startEndOfTrack { endOfTrackExpired = true }

        advanceTimeBy(10_000L)
        runCurrent()
        assertFalse(countdownExpired)
        assertFalse(endOfTrackExpired)
        assertTrue(manager.state.value.stopAfterCurrentTrack)

        assertTrue(manager.onTrackEnded())
        assertTrue(endOfTrackExpired)
    }

    @Test
    fun `replacing countdown cancels old timer and only invokes new callback`() = runTest {
        val manager = SleepTimerManager(scope = this, tickIntervalMs = 1_000L)
        var oldExpired = false
        var newExpired = false

        manager.startCountdown(2_000L) { oldExpired = true }
        advanceTimeBy(1_000L)
        runCurrent()
        assertEquals(1_000L, manager.state.value.remainingMs)

        manager.startCountdown(4_000L) { newExpired = true }
        assertEquals(4_000L, manager.state.value.remainingMs)

        advanceTimeBy(2_000L)
        runCurrent()
        assertFalse(oldExpired)
        assertFalse(newExpired)
        assertEquals(2_000L, manager.state.value.remainingMs)

        advanceTimeBy(2_000L)
        runCurrent()
        assertFalse(oldExpired)
        assertTrue(newExpired)
        assertFalse(manager.state.value.isActive)
    }
}
