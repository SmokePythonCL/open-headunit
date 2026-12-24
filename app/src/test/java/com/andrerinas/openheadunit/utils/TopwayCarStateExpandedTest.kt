package com.andrerinas.openheadunit.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
    fun `parseDfmTelemetry parses 0x7D sub 0x0C wheel pulses`() {
        val pulsesPayload = byteArrayOf(0x0C, 0x30, 0x00, 0x10, 0x00, 0x11, 0x00, 0x12, 0x00, 0x13, 0x00)
        val pulseState = TopwayCarState.parseDfmTelemetry(
            arg1 = 0x7D,
            payload = pulsesPayload,
            previous = TopwayCarState.VehicleTelemetryState(),
        )
        assertEquals(48, pulseState?.wheelPulses?.perTurn)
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
    fun `parseDfmReadback decodes 0x29 followMeHome, ADAS, ambient, tailgate and 0x40 courtesy and locks and 0x27 sideView`() {
        // OEM 0x29: byte[0] bits 7..6 = followMeHome (3 -> 0xC0), bit 5 = drivingLatch (0x20), bit 4 = aeb (0x10)
        // byte[4] bits 7..5 = meterBrightness (2 -> 0x40), bit 4 = ambientSwitch (0x10), bits 3..0 = ambientColor (5 -> 0x05) => 0x55
        // byte[6] bits 4..2 = electricTailgateDelay (3 -> 0x0C)
        val p29 = ByteArray(10)
        p29[0] = (0xC0 or 0x20 or 0x10).toByte()
        p29[4] = 0x55
        p29[6] = 0x0C
        val cfg29 = TopwayCarState.parseDfmReadback(0x29, p29, nowMs = 999L)
        assertNotNull(cfg29)
        assertTrue(cfg29!!.syncedFromEcu)
        assertEquals(3, cfg29.followMeHome)
        assertEquals(true, cfg29.drivingLatch)
        assertEquals(true, cfg29.aebEnabled)
        assertEquals(2, cfg29.meterBrightness)
        assertEquals(true, cfg29.ambientLightEnabled)
        assertEquals(5, cfg29.ambientLightColor)
        assertEquals(3, cfg29.electricTailgateDelay)

        // OEM 0x40: byte[0] bits 7..6 = ceilingLightDelay (2 -> 0x80), bits 5..4 = powerSavingTime (3 -> 0x30) => 0xB0
        // byte[1] bit 7 = speedLock (0x80), bit 6 = autoRelock (0x40), bit 5 = remoteLockFeedback (0x20),
        //         bit 4 = remoteWindowClose (0x10), bit 3 = externalMirrorsAutoFold (0x08) => 0xF8
        val p40 = byteArrayOf(0xB0.toByte(), 0xF8.toByte())
        val cfg40 = TopwayCarState.parseDfmReadback(0x40, p40, previous = cfg29, nowMs = 1000L)!!
        assertEquals(2, cfg40.ceilingLightDelay)
        assertEquals(3, cfg40.powerSavingTime)
        assertEquals(true, cfg40.speedLock)
        assertEquals(true, cfg40.autoRelock)
        assertEquals(1, cfg40.remoteLockFeedback)
        assertEquals(true, cfg40.remoteWindowClose)
        assertEquals(true, cfg40.externalMirrorsAutoFold)

        // OEM 0x27: byte[0] bit 1 = steeringSideView (0x02), bit 0 = psaBlindZoneDetect (0x01)
        val cfg27 = TopwayCarState.parseDfmReadback(0x27, byteArrayOf(0x03), previous = cfg40, nowMs = 1001L)!!
        assertEquals(true, cfg27.steeringSideView)
        assertEquals(true, cfg27.psaBlindZoneDetect)
    }

    @Test
    fun `detectProtocolVariant and resolveDfmWriteCommand match OEM Dfjy17 vs Dffg 0x97`() {
        assertEquals(
            TopwayCarState.DfmProtocolVariant.DFJY17,
            TopwayCarState.detectProtocolVariant("RZC-DF-01-02-03-T5L")
        )
        assertEquals(
            TopwayCarState.DfmProtocolVariant.DFFG_97,
            TopwayCarState.detectProtocolVariant("RZC-DF-01-02-03-S560")
        )
        assertEquals(
            TopwayCarState.DfmWriteCommand(0x89, 0x01, 2),
            TopwayCarState.resolveDfmWriteCommand("follow_me_home", 2, TopwayCarState.DfmProtocolVariant.DFJY17)
        )
        assertEquals(
            TopwayCarState.DfmWriteCommand(0x80, 0x02, 1),
            TopwayCarState.resolveDfmWriteCommand("speed_lock", 1, TopwayCarState.DfmProtocolVariant.DFJY17)
        )
        assertEquals(
            TopwayCarState.DfmWriteCommand(0x89, 0x10, 1),
            TopwayCarState.resolveDfmWriteCommand("quick_climate_0", 1, TopwayCarState.DfmProtocolVariant.DFJY17)
        )
    }

    @Test
    fun `nothing is written without a known command`() {
        val dfjy = TopwayCarState.DfmProtocolVariant.DFJY17
        assertNull(TopwayCarState.resolveDfmWriteCommand("no_such_setting", 1, dfjy))
        // The Fengon box takes 0x97 with other sub-ids: there 0x03 is a charge level, not AEB.
        assertNull(TopwayCarState.resolveDfmWriteCommand("aeb", 0, TopwayCarState.DfmProtocolVariant.DFFG_97))
    }

    @Test
    fun `side view is one byte that keeps the blind zone bit, and waits until it was read`() {
        val dfjy = TopwayCarState.DfmProtocolVariant.DFJY17
        fun write(value: Int, blindZone: Boolean?) = TopwayCarState.resolveDfmWriteCommand(
            "steering_side_view", value, dfjy, TopwayCarState.DfmVehicleConfig(psaBlindZoneDetect = blindZone))
        assertNull(write(1, null))
        assertEquals(listOf<Byte>(3), write(1, true)!!.payload.toList())
        assertEquals(listOf<Byte>(1), write(0, true)!!.payload.toList())
        assertEquals(listOf<Byte>(2), write(1, false)!!.payload.toList())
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

    @Test
    fun `handleTwMessage dispatches CANbus 0x41 faults and 0x29 readback and tracks diagnostics`() {
        val beforeFrames = TopwayCarState.totalCanFramesReceived
        val faultPayload = byteArrayOf(0x03)
        TopwayCarState.handleTwMessage(
            TopwayCarState.WHAT_CANBUS,
            TopwayCarState.CAN_CMD_DFM_FAULT,
            faultPayload.size,
            faultPayload,
            nowMs = 5000L,
        )
        assertEquals(beforeFrames + 1, TopwayCarState.totalCanFramesReceived)
        assertEquals(TopwayCarState.CAN_CMD_DFM_FAULT, TopwayCarState.lastCanArg1)
        assertEquals(2, TopwayCarState.faultState.activeBitCount)

        val readbackPayload = byteArrayOf(
            0xC0.toByte(), // followMeHome = 3 (90s) in bits 7..6
            0x00,
            0x00,
            0x00,
            0x00,
            0x00,
            0x00,
        )
        TopwayCarState.handleTwMessage(
            TopwayCarState.WHAT_CANBUS,
            TopwayCarState.CAN_CMD_DFM_CONFIG_29,
            readbackPayload.size,
            readbackPayload,
            nowMs = 6000L,
        )
        assertTrue(TopwayCarState.dfmConfig.syncedFromEcu)
        assertEquals(3, TopwayCarState.dfmConfig.followMeHome)
        TopwayCarState.handleTwMessage(
            TopwayCarState.WHAT_CANBUS,
            TopwayCarState.CAN_CMD_DFM_CONFIG_40,
            2,
            byteArrayOf(0x20, 0x80.toByte()),
            nowMs = 6100L,
        )
        assertEquals(true, TopwayCarState.dfmConfig.speedLock)
        assertEquals(2, TopwayCarState.dfmConfig.powerSavingTime)
    }
}
