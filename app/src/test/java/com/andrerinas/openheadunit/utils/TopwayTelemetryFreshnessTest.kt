package com.andrerinas.openheadunit.utils

import com.andrerinas.openheadunit.aap.protocol.messages.TopwaySensorEvents
import com.andrerinas.openheadunit.aap.protocol.proto.Sensors.SensorBatch.GearData.GEAR
import com.andrerinas.openheadunit.utils.TopwayCarState.VehicleTelemetryState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class TopwayTelemetryFreshnessTest {

    @Before
    fun setUp() = TopwayCarState.resetForTests()

    @After
    fun tearDown() = TopwayCarState.resetForTests()

    private fun frame(uptimeMs: Long, vararg bytes: Int) = TopwayCarState.handleTwMessage(
        TopwayCarState.WHAT_CANBUS, TopwayCarState.CAN_CMD_DFM_VEHICLE_INFO, 0,
        ByteArray(bytes.size) { bytes[it].toByte() }, nowMs = 0L, uptimeMs = uptimeMs)

    private val state get() = TopwayCarState.telemetryState

    @Test
    fun `speed expires when its frame stops and stays while it comes`() {
        for (at in 0L..20_000L step 1_000L) {
            frame(at, 0x03, 0x00, 0x32)
            TopwayCarState.expireStaleTelemetry(at)
            assertEquals(90f, state.speedKmh!!, 0f)
        }
        TopwayCarState.expireStaleTelemetry(23_000L)
        assertNotNull(state.speedKmh)
        TopwayCarState.expireStaleTelemetry(23_001L)
        assertNull(state.speedKmh)
    }

    @Test
    fun `a stopped car stays at 0 while the box is silent`() {
        frame(0L, 0x03, 0x00, 0x32)
        frame(1_000L, 0x03, 0x00, 0x00)
        TopwayCarState.expireStaleTelemetry(97_000L)
        assertEquals(0f, state.speedKmh!!, 0f)
        frame(98_000L, 0x03, 0x00, 0x32)
        TopwayCarState.expireStaleTelemetry(101_001L)
        assertNull(state.speedKmh)
    }

    @Test
    fun `a frame that says no value does not renew the old speed`() {
        frame(0L, 0x03, 0x00, 0x32)
        frame(2_900L, 0x03, 0xFF, 0xFF)
        TopwayCarState.expireStaleTelemetry(3_001L)
        assertNull(state.speedKmh)
    }

    @Test
    fun `readings the car sends once per change never expire`() {
        frame(0L, 0x06, 0x0B)
        frame(0L, 0x01, 0xC0)
        frame(0L, 0x09, 130)
        TopwayCarState.expireStaleTelemetry(60_000L)
        assertEquals(true, state.handbrakeEngaged)
        assertEquals(true, state.reverseGear)
        assertEquals(true, state.accOn)
        assertEquals(true, state.exteriorLights!!.lowBeam)
        assertEquals(90, state.coolantTempC)
    }

    @Test
    fun `nothing is told to the phone before the car says it`() {
        val unknown = VehicleTelemetryState()
        assertNull(TopwaySensorEvents.speed(unknown, fakeSpeed = false))
        assertNull(TopwaySensorEvents.rpm(unknown))
        assertNull(TopwaySensorEvents.parkingBrake(unknown, fakeSpeed = false))
        assertNull(TopwaySensorEvents.gear(unknown))
        assertNull(TopwaySensorEvents.gear(VehicleTelemetryState(reverseGear = false)))
    }

    @Test
    fun `known readings and fake speed are still sent`() {
        val released = VehicleTelemetryState(speedKmh = 36f, handbrakeEngaged = false)
        assertEquals(10_000, TopwaySensorEvents.speed(released, false)!!.speedMetersPerSecE3)
        assertEquals(false, TopwaySensorEvents.parkingBrake(released, false)!!.isEngaged)
        assertEquals(GEAR.DRIVE, TopwaySensorEvents.gear(released)!!.gear)
        assertEquals(GEAR.REVERSE, TopwaySensorEvents.gear(VehicleTelemetryState(reverseGear = true))!!.gear)
        assertEquals(500, TopwaySensorEvents.speed(released, true)!!.speedMetersPerSecE3)
        assertTrue(TopwaySensorEvents.parkingBrake(released, true)!!.isEngaged)
    }

    @Test
    fun `a reading after the key is out does not open a trip`() {
        TripLogger.resetActive()
        TripLogger.onTelemetrySample(VehicleTelemetryState(accOn = false), nowMs = 5L)
        assertNull(TripLogger.currentActiveTrip(10L))
        TripLogger.onTelemetrySample(VehicleTelemetryState(accOn = true), nowMs = 5L)
        assertNotNull(TripLogger.currentActiveTrip(10L))
        TripLogger.resetActive()
    }
}
