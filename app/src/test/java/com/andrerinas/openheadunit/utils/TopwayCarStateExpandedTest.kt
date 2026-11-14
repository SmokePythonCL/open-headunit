package com.andrerinas.openheadunit.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TopwayCarStateExpandedTest {

    @Test
    fun `parseDfmTelemetry parses 0x7D sub 0x00 VIN`() {
        val vin = "LVVDB11B5ND012345"
        val payload = byteArrayOf(0x00) + vin.toByteArray(Charsets.US_ASCII)
        val result = TopwayCarState.parseDfmTelemetry(
            arg1 = 0x7D,
            payload = payload,
            previous = TopwayCarState.VehicleTelemetryState(),
        )
        assertNotNull(result)
        assertEquals(vin, result!!.vin)
    }

    @Test
    fun `parseDfmTelemetry parses 0x7D sub 0x01 exterior lights`() {
        // bit6=1 (lowBeam), bit5=1 (highBeam), bit4=1 (leftTurnSignal), bit2=1 (frontFog)
        val b1 = 0b0111_0100.toByte()
        val payload = byteArrayOf(0x01, b1, 0x00)
        val result = TopwayCarState.parseDfmTelemetry(
            arg1 = 0x7D,
            payload = payload,
            previous = TopwayCarState.VehicleTelemetryState(),
        )
        assertNotNull(result?.exteriorLights)
        assertTrue(result!!.exteriorLights!!.lowBeam)
        assertTrue(result.exteriorLights!!.highBeam)
        assertTrue(result.exteriorLights!!.frontFog)
        assertTrue(result.exteriorLights!!.leftTurnSignal)
        assertFalse(result.exteriorLights!!.rightTurnSignal)
    }

    @Test
    fun `parseDfmTelemetry parses 0x7D sub 0x0A steering angle and 0x0C wheel pulses`() {
        // -90 deg in signed 16-bit LE = 0xFFA6 -> [0x0A, 0xA6, 0xFF]
        val steerPayload = byteArrayOf(0x0A, 0xA6.toByte(), 0xFF.toByte())
        val steerState = TopwayCarState.parseDfmTelemetry(
            arg1 = 0x7D,
            payload = steerPayload,
            previous = TopwayCarState.VehicleTelemetryState(),
        )
        assertEquals(-90, steerState?.steeringAngleDeg)

        val pulsesPayload = byteArrayOf(0x0C, 0x10, 0x00, 0x11, 0x00, 0x12, 0x00, 0x13, 0x00)
        val pulseState = TopwayCarState.parseDfmTelemetry(
            arg1 = 0x7D,
            payload = pulsesPayload,
            previous = steerState!!,
        )
        assertEquals(16, pulseState?.wheelPulses?.frontLeft)
        assertEquals(17, pulseState?.wheelPulses?.frontRight)
        assertEquals(18, pulseState?.wheelPulses?.rearLeft)
        assertEquals(19, pulseState?.wheelPulses?.rearRight)
    }

    @Test
    fun `parseDfmFaults counts active fault bits on 0x41`() {
        val faults = TopwayCarState.parseDfmFaults(0x41, byteArrayOf(0b0000_0101, 0b0000_0010), nowMs = 1234L)
        assertNotNull(faults)
        assertEquals(3, faults!!.activeBitCount)
        assertEquals(1234L, faults.updatedAtMs)
    }

    @Test
    fun `parseDfmReadback decodes 0x29 followMeHome and ceilingDelay`() {
        // byte 4: ceilingDelay=2 (bits 5..7 = 0x40), powerSave=3 (bits 0..3 = 0x03) -> 0x43
        // byte 6: followMeHome=3 (bits 2..4 = 0x0C)
        val payload = ByteArray(8)
        payload[4] = 0x43
        payload[6] = 0x0C
        val cfg = TopwayCarState.parseDfmReadback(0x29, payload, nowMs = 999L)
        assertNotNull(cfg)
        assertTrue(cfg!!.syncedFromEcu)
        assertEquals(3, cfg.followMeHome)
        assertEquals(2, cfg.ceilingLightDelay)
        assertEquals(3, cfg.powerSavingTime)
    }

    @Test
    fun `TripLogger accumulates samples and formats CSV`() {
        TripLogger.onTelemetrySample(
            TopwayCarState.VehicleTelemetryState(speedKmh = 60f, odometerKm = 1000f, batteryVoltage = 14.1f),
            nowMs = 1000L,
        )
        TripLogger.onTelemetrySample(
            TopwayCarState.VehicleTelemetryState(speedKmh = 80f, odometerKm = 1010f, batteryVoltage = 13.8f),
            nowMs = 61000L,
        )
        val csv = TripLogger.buildTripsCsv(
            listOf(
                TripLogger.TripSummary(
                    id = "t1",
                    startedAtMs = 1000L,
                    endedAtMs = 61000L,
                    startOdometerKm = 1000f,
                    endOdometerKm = 1010f,
                    maxSpeedKmh = 80f,
                    avgSpeedKmh = 70f,
                    minVoltage = 13.8f,
                    maxVoltage = 14.1f,
                    avgFuelL100km = 7.5f,
                )
            )
        )
        assertTrue(csv.contains("id,started_ms,ended_ms,distance_km"))
        assertTrue(csv.contains("t1,"))
        assertTrue(csv.contains(",10.00,"))
    }
}
