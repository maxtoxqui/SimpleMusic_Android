package com.simpleopen.music.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AbLoopControllerTest {

    @Test
    fun `setting point A and valid point B activates loop and triggers seek-back`() {
        val controller = AbLoopController()

        controller.setPointA(10_000L)
        assertEquals(10_000L, controller.state.value.pointAMs)
        assertNull(controller.state.value.pointBMs)
        assertFalse(controller.state.value.isEnabled)
        assertNull(controller.checkSeekTarget(15_000L))

        val accepted = controller.setPointB(25_000L)
        assertTrue(accepted)
        assertEquals(25_000L, controller.state.value.pointBMs)
        assertTrue(controller.state.value.isEnabled)
        assertTrue(controller.state.value.isValid)

        assertNull(controller.checkSeekTarget(24_999L))
        assertEquals(10_000L, controller.checkSeekTarget(25_000L))
        assertEquals(10_000L, controller.checkSeekTarget(26_500L))
    }

    @Test
    fun `rejects point B when point A is unset or B is less than or equal to A`() {
        val controller = AbLoopController()

        // Point B before point A is set
        assertFalse(controller.setPointB(20_000L))
        assertFalse(controller.state.value.isEnabled)

        controller.setPointA(15_000L)
        // B == A
        assertFalse(controller.setPointB(15_000L))
        assertNull(controller.state.value.pointBMs)
        assertFalse(controller.state.value.isEnabled)

        // B < A
        assertFalse(controller.setPointB(10_000L))
        assertNull(controller.state.value.pointBMs)
        assertFalse(controller.state.value.isEnabled)
    }

    @Test
    fun `setting new point A past existing point B clears B and disables loop`() {
        val controller = AbLoopController()
        controller.setPointA(5_000L)
        assertTrue(controller.setPointB(10_000L))
        assertTrue(controller.state.value.isEnabled)

        controller.setPointA(12_000L)
        assertEquals(12_000L, controller.state.value.pointAMs)
        assertNull(controller.state.value.pointBMs)
        assertFalse(controller.state.value.isEnabled)
        assertNull(controller.checkSeekTarget(20_000L))
    }

    @Test
    fun `clear resets loop state completely`() {
        val controller = AbLoopController()
        controller.setPointA(2_000L)
        controller.setPointB(8_000L)

        controller.clear()
        assertNull(controller.state.value.pointAMs)
        assertNull(controller.state.value.pointBMs)
        assertFalse(controller.state.value.isEnabled)
        assertNull(controller.checkSeekTarget(9_000L))
    }

    @Test
    fun `negative positions are clamped to zero`() {
        val controller = AbLoopController()
        controller.setPointA(-500L)
        assertEquals(0L, controller.state.value.pointAMs)
        assertTrue(controller.setPointB(1_000L))
        assertEquals(0L, controller.checkSeekTarget(1_000L))
    }
}
