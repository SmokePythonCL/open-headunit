package com.andrerinas.openheadunit.utils.cancapture

import android.content.Context
import org.robolectric.RuntimeEnvironment
import com.andrerinas.openheadunit.utils.TopwayCarState
import com.andrerinas.openheadunit.utils.cancapture.CanCaptureSession.Phase
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = android.app.Application::class)
class CanCaptureTest {

    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val info = TopwayCarState.CAN_CMD_DFM_VEHICLE_INFO
    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }
    private fun frame(at: Long, vararg values: Int) =
        TopwayCarState.handleTwMessage(TopwayCarState.WHAT_CANBUS, info, 0, bytes(*values), nowMs = at, uptimeMs = at)

    @Before
    fun setUp() {
        TopwayCarState.resetForTests()
        CanCaptureSession.delete(context)
        CanCaptureSession.select(CanCaptureStep.REVERSE)
    }

    @After
    fun tearDown() {
        CanCaptureSession.delete(context)
        TopwayCarState.resetForTests()
    }

    @Test
    fun `a counter that never rests is not a change but a blink is`() {
        val diff = CanBitDiff()
        diff.startBaseline()
        diff.add(info, bytes(0x01, 0x00, 0x01))
        diff.add(info, bytes(0x01, 0x00, 0x00))
        diff.startAction()
        diff.add(info, bytes(0x01, 0x10, 0x01))
        diff.add(info, bytes(0x01, 0x00, 0x00))
        assertEquals(listOf(BitChange(FrameKey(info, 1), 1, 4)), diff.changes())
    }

    @Test
    fun `a frame silent during the baseline is compared with the last one seen`() {
        val diff = CanBitDiff()
        diff.add(0x24, bytes(0x80))
        diff.startBaseline()
        diff.startAction()
        diff.add(0x24, bytes(0x00))
        diff.add(0x33, bytes(0x01))
        assertEquals(listOf(BitChange(FrameKey(0x24, null), 0, 7)), diff.changes())
        assertEquals(listOf(FrameKey(0x33, null)), diff.newFrames())
    }

    @Test
    fun `a captured step matches the table, hides the VIN and replays`() {
        assertTrue(CanCaptureSession.startBaseline(context))
        frame(1_000L, *(intArrayOf(0x00) + "LGG00000000000001".map { it.code }))
        frame(1_100L, 0x06, 0x09)
        CanCaptureSession.startAction()
        frame(4_000L, 0x06, 0x0B)
        CanCaptureSession.finishAction()

        assertEquals(Phase.DONE, CanCaptureSession.phase)
        assertTrue(CanCaptureSession.result!!.matchesTable)
        assertEquals(1, CanCaptureSession.result!!.changes.size)

        val lines = File(context.filesDir, "can_capture/capture.csv").readLines()
        assertEquals(CanFrames.HEADER, lines.first())
        assertFalse(lines.any { "4C 47 47" in it })
        val frames = lines.drop(1).map { CanFrames.parse(it)!! }
        assertEquals(listOf("before", "before", "action"), frames.map { it.phase })
        assertArrayEquals(bytes(0x06, 0x0B), frames.last().payload)

        CanCaptureSession.close()
        TopwayCarState.resetForTests()
        for (f in frames) {
            TopwayCarState.handleTwMessage(TopwayCarState.WHAT_CANBUS, f.arg1, 0, f.payload, f.uptimeMs, f.uptimeMs)
        }
        assertEquals(true, TopwayCarState.telemetryState.reverseGear)
        assertEquals(17, TopwayCarState.telemetryState.vin!!.length)
    }

    /** Frames recorded on the user's T5 L: reverse in, then out, with nothing sent before. */
    @Test
    fun `the real reverse capture matches without a baseline`() {
        CanCaptureSession.startBaseline(context)
        CanCaptureSession.startAction()
        frame(1_006_545L, 0x06, 0x0B)
        assertEquals(true, TopwayCarState.telemetryState.reverseGear)
        frame(1_010_449L, 0x06, 0x09)
        assertEquals(false, TopwayCarState.telemetryState.reverseGear)
        CanCaptureSession.finishAction()
        assertEquals(listOf(BitChange(FrameKey(info, 6), 1, 1)), CanCaptureSession.result!!.changes)
        assertTrue(CanCaptureSession.result!!.matchesTable)
    }

    /** The whole guided capture of the user's T5 L, as exported by the app. */
    @Test
    fun `the car capture matches the table for what the car reports`() {
        TopwayCarState.handleTwMessage(
            TopwayCarState.WHAT_CANBOX_MODEL, 0, 0, "T3L.3.19-100-FF1-A3931D-221213-X5")
        val frames = javaClass.getResourceAsStream("/cancapture/t5l_x5_2026-12-24.csv")!!
            .bufferedReader().readLines().mapNotNull { CanFrames.parse(it) }
        val matched = CanCaptureStep.values().filter { step ->
            val diff = CanBitDiff()
            diff.startBaseline()
            diff.startAction()
            frames.filter { it.step == step.id && it.phase == "action" }.forEach { diff.add(it.arg1, it.payload) }
            step.expected.any { it in diff.changes() }
        }
        assertEquals(
            listOf(
                CanCaptureStep.REVERSE, CanCaptureStep.DOOR_FL, CanCaptureStep.DOOR_FR, CanCaptureStep.DOOR_RL,
                CanCaptureStep.DOOR_RR, CanCaptureStep.TRUNK, CanCaptureStep.LIGHTS_POSITION, CanCaptureStep.LIGHTS_LOW,
                CanCaptureStep.LIGHTS_HIGH, CanCaptureStep.TURN_LEFT, CanCaptureStep.TURN_RIGHT,
            ),
            matched,
        )
        for (f in frames) {
            TopwayCarState.handleTwMessage(TopwayCarState.WHAT_CANBUS, f.arg1, 0, f.payload, f.uptimeMs, f.uptimeMs)
        }
        assertNull(TopwayCarState.telemetryState.handbrakeEngaged)
        assertNull(TopwayCarState.telemetryState.driverSeatBeltFastened)
        assertEquals(false, TopwayCarState.telemetryState.reverseGear)
        assertEquals("the key was out at the end", false, TopwayCarState.telemetryState.accOn)
    }

    @Test
    fun `a wrong bit does not match the table`() {
        CanCaptureSession.startBaseline(context)
        frame(1L, 0x06, 0x00)
        CanCaptureSession.startAction()
        frame(2L, 0x06, 0x20)
        CanCaptureSession.finishAction()
        assertFalse(CanCaptureSession.result!!.matchesTable)
    }

    @Test
    fun `a trip is marked in the file and a header line is not a frame`() {
        assertTrue(CanCaptureSession.startTrip(context))
        frame(1L, 0x03, 0x10, 0x27)
        CanCaptureSession.stopTrip()
        val lines = File(context.filesDir, "can_capture/capture.csv").readLines()
        assertEquals(CanCaptureSession.TRIP, CanFrames.parse(lines[1])!!.step)
        assertNull(CanFrames.parse(lines[0]))
    }
}
