package com.andrerinas.openheadunit.utils

import com.andrerinas.openheadunit.aap.protocol.messages.CarSpeedEvent
import com.andrerinas.openheadunit.aap.protocol.messages.FuelLevelEvent
import com.andrerinas.openheadunit.aap.protocol.messages.GearEvent
import com.andrerinas.openheadunit.aap.protocol.messages.ParkingBrakeEvent
import com.andrerinas.openheadunit.aap.protocol.messages.RpmEvent
import com.andrerinas.openheadunit.aap.protocol.proto.Sensors
import com.andrerinas.openheadunit.view.TopwayVehicleOsdOverlay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TopwayCarStateTest {

    @Test
    fun `parseHeadlightNight parses 0x0204 and 0x0102 binary states`() {
        assertFalse(TopwayCarState.parseHeadlightNight(TopwayCarState.WHAT_HEADLIGHT, 0)!!)
        assertTrue(TopwayCarState.parseHeadlightNight(TopwayCarState.WHAT_HEADLIGHT, 1)!!)
        // arg1 == 3 on 0x0204 is a non-headlight status frame in TWService
        assertNull(TopwayCarState.parseHeadlightNight(TopwayCarState.WHAT_HEADLIGHT, 3))

        assertFalse(TopwayCarState.parseHeadlightNight(TopwayCarState.WHAT_BACKLIGHT, 0)!!)
        assertTrue(TopwayCarState.parseHeadlightNight(TopwayCarState.WHAT_BACKLIGHT, 1)!!)
        assertNull(TopwayCarState.parseHeadlightNight(0x0201, 1))
    }

    @Test
    fun `extractBacklightLevels unpacks low byte as day and high byte as night`() {
        val arg2 = (3 shl 8) or 10
        val (day, night) = TopwayCarState.extractBacklightLevels(arg2)
        assertEquals(10, day)
        assertEquals(3, night)
    }

    @Test
    fun `scaleTopwayLevelTo255 maps Topway 0_10 scale to 0_255`() {
        assertEquals(-1, TopwayCarState.scaleTopwayLevelTo255(-1))
        assertEquals(0, TopwayCarState.scaleTopwayLevelTo255(0))
        assertEquals(77, TopwayCarState.scaleTopwayLevelTo255(3))
        assertEquals(128, TopwayCarState.scaleTopwayLevelTo255(5))
        assertEquals(255, TopwayCarState.scaleTopwayLevelTo255(10))
    }

    @Test
    fun `resolveActiveBrightness255 picks day or night level based on headlight state`() {
        assertEquals(
            255,
            TopwayCarState.resolveActiveBrightness255(isNight = false, dayRaw = 10, nightRaw = 3),
        )
        assertEquals(
            77,
            TopwayCarState.resolveActiveBrightness255(isNight = true, dayRaw = 10, nightRaw = 3),
        )
    }

    @Test
    fun `parseDfmCanbusHeadlightNight decodes Raise Dongfeng 0x7D sub 1 and sub 6 frames`() {
        // sub=1: bit 7 (0x80) = width lights, bit 6 (0x40) = low-beam headlights
        assertFalse(
            TopwayCarState.parseDfmCanbusHeadlightNight(
                TopwayCarState.CAN_CMD_DFM_VEHICLE_INFO,
                byteArrayOf(0x01, 0x00),
            )!!,
        )
        assertTrue(
            TopwayCarState.parseDfmCanbusHeadlightNight(
                TopwayCarState.CAN_CMD_DFM_VEHICLE_INFO,
                byteArrayOf(0x01, 0x40),
            )!!,
        )
        assertTrue(
            TopwayCarState.parseDfmCanbusHeadlightNight(
                TopwayCarState.CAN_CMD_DFM_VEHICLE_INFO,
                byteArrayOf(0x01, 0x80.toByte()),
            )!!,
        )

        // sub=6: bit 2 (0x04) = rzcdf_light vehicle illumination
        assertFalse(
            TopwayCarState.parseDfmCanbusHeadlightNight(
                TopwayCarState.CAN_CMD_DFM_VEHICLE_INFO,
                byteArrayOf(0x06, 0x08), // ACC on (bit 3), light off (bit 2 = 0)
            )!!,
        )
        assertTrue(
            TopwayCarState.parseDfmCanbusHeadlightNight(
                TopwayCarState.CAN_CMD_DFM_VEHICLE_INFO,
                byteArrayOf(0x06, 0x0C), // ACC on (bit 3) + light on (bit 2 = 1)
            )!!,
        )

        // Other sub-frames (the wipers are sub=2) do not affect headlight state
        assertNull(
            TopwayCarState.parseDfmCanbusHeadlightNight(TopwayCarState.CAN_CMD_DFM_VEHICLE_INFO, byteArrayOf(0x02, 0x00)),
        )
        assertNull(
            TopwayCarState.parseDfmCanbusHeadlightNight(
                TopwayCarState.CAN_CMD_DFM_VEHICLE_INFO,
                byteArrayOf(0x04, 0xFF.toByte()),
            ),
        )
    }

    private fun telemetry(vararg bytes: Int, previous: TopwayCarState.VehicleTelemetryState = TopwayCarState.VehicleTelemetryState()) =
        TopwayCarState.parseDfmTelemetry(
            TopwayCarState.CAN_CMD_DFM_VEHICLE_INFO, ByteArray(bytes.size) { bytes[it].toByte() }, previous)

    @Test
    fun `sub 03 carries the speeds`() {
        val state = telemetry(0x03, 0x00, 0x28, 0x00, 0x19)!! // 72.00 and 45.00 km/h
        assertEquals(72.0f, state.speedKmh!!, 0.01f)
        assertEquals(45.0f, state.avgSpeedKmh!!, 0.01f)
        assertEquals(20_000, state.speedMetersPerSecE3)
    }

    @Test
    fun `sub 04 carries odometer, range and trips, and never touches the speed`() {
        val moving = TopwayCarState.VehicleTelemetryState(speedKmh = 72f)
        // 45 678 km, 425.0 km, 312.5 km, 70 000.0 km (needs the third byte)
        val state = telemetry(
            0x04, 0x6E, 0xB2, 0x00, 0x9A, 0x10, 0x35, 0x0C, 0x00, 0x60, 0xAE, 0x0A, previous = moving)!!
        assertEquals(45_678f, state.odometerKm!!, 0.1f)
        assertEquals(425, state.rangeKm)
        assertEquals(312.5f, state.tripAKm!!, 0.01f)
        assertEquals(70_000f, state.tripBKm!!, 0.1f)
        assertEquals(72f, state.speedKmh!!, 0f)
    }

    @Test
    fun `sub 06 carries belts, ACC, reverse and handbrake`() {
        val state = telemetry(0x06, 0b0010_1011)!!
        assertEquals(true, state.driverSeatBeltFastened)
        assertEquals(false, state.passengerSeatBeltFastened)
        assertEquals(true, state.accOn)
        assertEquals(true, state.reverseGear)
        assertEquals(true, state.handbrakeEngaged)
        assertNull(state.rpm)
    }

    @Test
    fun `sub 07 carries fuel use`() {
        val state = telemetry(0x07, 80, 0, 75, 0)!!
        assertEquals(8.0f, state.instantFuelL100km!!, 0.01f)
        assertEquals(7.5f, state.avgFuelL100km!!, 0.01f)
        assertEquals(12.5f, state.instantKmPerLiter!!, 0.01f)
        assertEquals(13.33f, state.avgKmPerLiter!!, 0.05f)
    }

    @Test
    fun `sub 09 carries coolant, exterior and oil, in that order`() {
        val state = telemetry(0x09, 130, 62, 135)!!
        assertEquals(90, state.coolantTempC)
        assertEquals(22, state.exteriorTempC)
        assertEquals(95, state.oilTempC)
    }

    @Test
    fun `sub 0A is rpm in quarters and sub 0B the battery in millivolts`() {
        assertEquals(2_500, telemetry(0x0A, 0x10, 0x27)!!.rpm)
        val state = telemetry(0x0B, 0x38, 0x31)!!
        assertEquals(12.6f, state.batteryVoltage!!, 0.01f)
        assertEquals(12.6f, telemetry(0x0B, 0, 0, previous = state)!!.batteryVoltage!!, 0.01f)
    }

    @Test
    fun `sub 0D is the skylight and the unlocked doors, sub 05 is nothing`() {
        val state = telemetry(0x0D, 0b0110_0000)!!
        assertEquals(false, state.skylightOpen)
        assertEquals(false, state.doorLocks!!.frontLeftLocked)
        assertEquals(true, state.doorLocks!!.frontRightLocked)
        assertNull(telemetry(0x05, 0xFF))
    }

    @Test
    fun `all ones keeps the last value`() {
        val state = TopwayCarState.VehicleTelemetryState(speedKmh = 50f, odometerKm = 10f)
        assertEquals(state, telemetry(0x03, 0xFF, 0xFF, previous = state))
        assertEquals(10f, telemetry(0x04, 0xFF, 0xFF, 0xFF, previous = state)!!.odometerKm!!, 0f)
    }

    @Test
    fun `the status frame gives the lights only until the lights frame shows up`() {
        fun frame(vararg bytes: Int) = TopwayCarState.handleTwMessage(
            TopwayCarState.WHAT_CANBUS, TopwayCarState.CAN_CMD_DFM_VEHICLE_INFO, 0,
            ByteArray(bytes.size) { bytes[it].toByte() }, nowMs = 1_000L)
        TopwayCarState.resetForTests()
        frame(0x06, 0x0C)
        assertEquals(true, TopwayCarState.headlightNight)
        frame(0x01, 0xC0)
        frame(0x06, 0x08)
        assertEquals(true, TopwayCarState.headlightNight)
        TopwayCarState.resetForTests()
    }

    /** Captured on the user's T5 L, one door at a time; `0x01` is everything closed. */
    @Test
    fun `parseRaiseDoors decodes the X5 box frame`() {
        fun doors(b1: Int) = TopwayCarState.parseRaiseDoors(
            TopwayCarState.CAN_CMD_DFM_VEHICLE_INFO, byteArrayOf(0x05, b1.toByte()))
        assertEquals(TopwayCarState.DoorState(), doors(0x01))
        assertEquals(TopwayCarState.DoorState(frontLeftOpen = true), doors(0x41))
        assertEquals(TopwayCarState.DoorState(frontRightOpen = true), doors(0x81))
        assertEquals(TopwayCarState.DoorState(rearLeftOpen = true), doors(0x11))
        assertEquals(TopwayCarState.DoorState(rearRightOpen = true), doors(0x21))
        assertEquals(TopwayCarState.DoorState(trunkOpen = true), doors(0x09))
    }

    @Test
    fun `parseRaiseDoors decodes 0x24 and 0x7D sub 0x0E door bitmasks`() {
        // 0x24 requires bit0 (0x01) validity flag + bit7 (0x80 = frontRight) + bit3 (0x08 = trunk)
        val doors24 = TopwayCarState.parseRaiseDoors(
            arg1 = TopwayCarState.CAN_CMD_DOORS,
            payload = byteArrayOf((0x80 or 0x08).toByte()),
        )
        assertNotNull(doors24)
        assertTrue(doors24!!.frontLeftOpen)
        assertFalse(doors24.frontRightOpen)
        assertTrue(doors24.trunkOpen)
        assertTrue(doors24.anyOpen)

        val doors7d = TopwayCarState.parseRaiseDoors(
            arg1 = TopwayCarState.CAN_CMD_DFM_VEHICLE_INFO,
            payload = byteArrayOf(0x0E, (0x40 or 0x20).toByte()), // Front right + rear left
        )
        assertNotNull(doors7d)
        assertFalse(doors7d!!.frontLeftOpen)
        assertTrue(doors7d.frontRightOpen)
        assertTrue(doors7d.rearLeftOpen)
        assertTrue(doors7d.anyOpen)
    }

    @Test
    fun `parseRaiseClimate decodes 0x21 climate and glass heater defrost state`() {
        // b0: powerOn (0x80) + acOn (0x40) + frontDefrostMax (0x02) + rearHeater (0x01) = 0xC3
        // b1: fanSpeed = 4
        // b2: leftTemp = 11 -> 18.0 + (11 - 1) * 0.5 = 23.0°C
        // b3: rightTemp = 0x1F -> HI
        val climate = TopwayCarState.parseRaiseClimate(
            arg1 = TopwayCarState.CAN_CMD_HVAC,
            payload = byteArrayOf(0xC3.toByte(), 0x04, 11, 0x1F),
            exteriorTempC = 19,
        )
        assertNotNull(climate)
        assertTrue(climate!!.powerOn)
        assertTrue(climate.acOn)
        assertTrue(climate.frontDefrostMax)
        assertTrue(climate.rearHeater)
        assertEquals(4, climate.fanSpeed)
        assertEquals("23.0°C", climate.leftTempText)
        assertEquals("HI", climate.rightTempText)

        val osdEs = TopwayVehicleOsdOverlay.formatClimateLine(climate, outsideTempC = 19, spanish = true)
        assertTrue(osdEs.contains("Desempañador Frontal"))
        assertTrue(osdEs.contains("Calefactor Luneta"))
        assertTrue(osdEs.contains("A/C ON"))
        assertTrue(osdEs.contains("23.0°C / HI"))
        assertTrue(osdEs.contains("Ext: 19°C"))
    }

    @Test
    fun `vehicle sensor protobuf messages serialize valid SensorBatch payloads`() {
        val speedMsg = CarSpeedEvent(20_000)
        val speedBatch = Sensors.SensorBatch.parseFrom(speedMsg.data.copyOfRange(speedMsg.dataOffset, speedMsg.size))
        assertEquals(20_000, speedBatch.speedDataList[0].speedE3)

        val rpmMsg = RpmEvent(2500)
        val rpmBatch = Sensors.SensorBatch.parseFrom(rpmMsg.data.copyOfRange(rpmMsg.dataOffset, rpmMsg.size))
        assertEquals(2500, rpmBatch.rpmList[0].rpm)

        val brakeMsg = ParkingBrakeEvent(true)
        val brakeBatch = Sensors.SensorBatch.parseFrom(brakeMsg.data.copyOfRange(brakeMsg.dataOffset, brakeMsg.size))
        assertTrue(brakeBatch.parkingbrakeDataList[0].isEngaged)

        val gearMsg = GearEvent.fromReverseAndHandbrake(reverseGear = true, handbrakeEngaged = false)
        val gearBatch = Sensors.SensorBatch.parseFrom(gearMsg.data.copyOfRange(gearMsg.dataOffset, gearMsg.size))
        assertEquals(Sensors.SensorBatch.GearData.GEAR.REVERSE, gearBatch.gearDataList[0].gear)

        val fuelMsg = FuelLevelEvent(rangeKm = 380, lowFuel = false)
        val fuelBatch = Sensors.SensorBatch.parseFrom(fuelMsg.data.copyOfRange(fuelMsg.dataOffset, fuelMsg.size))
        assertEquals(380, fuelBatch.fuelDataList[0].range)
    }

    @Test
    fun `stalk rotation Auto to Off to posicion to bajas distinguishes manual highway lights from Auto tunnel lights`() {
        TopwayCarState.resetForTests()

        // 1. AUTO mode entering a tunnel during daytime: 0x00 -> 0xC0 (width + low beam simultaneously)
        TopwayCarState.handleTwMessage(
            what = TopwayCarState.WHAT_CANBUS,
            arg1 = TopwayCarState.CAN_CMD_DFM_VEHICLE_INFO,
            arg2 = 0,
            obj = byteArrayOf(0x01, 0x00),
            nowMs = 1_000L,
        )
        assertFalse(TopwayCarState.headlightNight!!)
        assertFalse(TopwayCarState.isManualHeadlightOn)

        TopwayCarState.handleTwMessage(
            what = TopwayCarState.WHAT_CANBUS,
            arg1 = TopwayCarState.CAN_CMD_DFM_VEHICLE_INFO,
            arg2 = 0,
            obj = byteArrayOf(0x01, 0xC0.toByte()),
            nowMs = 10_000L,
        )
        assertTrue(TopwayCarState.headlightNight!!)
        assertFalse(TopwayCarState.isManualHeadlightOn)
        // Daytime in a tunnel -> Night Mode = true
        assertTrue(TopwayCarState.resolveEffectiveCarSignalNight(isAstronomicalNight = false)!!)

        // Exit tunnel -> lights off (stay off for > 2.5s)
        TopwayCarState.handleTwMessage(
            what = TopwayCarState.WHAT_CANBUS,
            arg1 = TopwayCarState.CAN_CMD_DFM_VEHICLE_INFO,
            arg2 = 0,
            obj = byteArrayOf(0x01, 0x00),
            nowMs = 40_000L,
        )
        assertFalse(TopwayCarState.headlightNight!!)
        assertFalse(TopwayCarState.resolveEffectiveCarSignalNight(isAstronomicalNight = false)!!)

        // 2. Manual rotation entering highway during daytime: Auto -> Off -> posición (0x80) -> bajas (0xC0)
        TopwayCarState.handleTwMessage(
            what = TopwayCarState.WHAT_CANBUS,
            arg1 = TopwayCarState.CAN_CMD_DFM_VEHICLE_INFO,
            arg2 = 0,
            obj = byteArrayOf(0x01, 0x80.toByte()),
            nowMs = 60_000L,
        )
        assertTrue(TopwayCarState.headlightNight!!)
        assertTrue(TopwayCarState.isManualHeadlightOn)

        TopwayCarState.handleTwMessage(
            what = TopwayCarState.WHAT_CANBUS,
            arg1 = TopwayCarState.CAN_CMD_DFM_VEHICLE_INFO,
            arg2 = 0,
            obj = byteArrayOf(0x01, 0xC0.toByte()),
            nowMs = 60_250L,
        )
        assertTrue(TopwayCarState.headlightNight!!)
        assertTrue(TopwayCarState.isManualHeadlightOn)
        // Daytime on highway with manual lights -> stays in Day Mode (false)
        assertFalse(TopwayCarState.resolveEffectiveCarSignalNight(isAstronomicalNight = false)!!)
        // Once sunset arrives (isAstronomicalNight = true) -> switches to Night Mode (true)
        assertTrue(TopwayCarState.resolveEffectiveCarSignalNight(isAstronomicalNight = true)!!)
    }

    @Test
    fun `daytime highway continuous speed filter marks lights as manual after 3 minutes at highway speed`() {
        TopwayCarState.resetForTests()

        // Lights turn on without sampling 0x80 (e.g. ultra-fast twist or already on at boot)
        TopwayCarState.handleTwMessage(
            what = TopwayCarState.WHAT_CANBUS,
            arg1 = TopwayCarState.CAN_CMD_DFM_VEHICLE_INFO,
            arg2 = 0,
            obj = byteArrayOf(0x01, 0xC0.toByte()),
            nowMs = 1_000L,
        )
        assertTrue(TopwayCarState.headlightNight!!)
        assertFalse(TopwayCarState.isManualHeadlightOn)

        // Driving at 90.00 km/h (12800 = 0x3200 -> b1=0x00, b2=0x32) at t = 2s (inside tunnel window)
        TopwayCarState.handleTwMessage(
            what = TopwayCarState.WHAT_CANBUS,
            arg1 = TopwayCarState.CAN_CMD_DFM_VEHICLE_INFO,
            arg2 = 0,
            obj = byteArrayOf(0x03, 0x00, 0x32, 0x00, 0x00),
            nowMs = 2_000L,
        )
        assertTrue(TopwayCarState.resolveEffectiveCarSignalNight(isAstronomicalNight = false)!!)

        // Still driving at 90 km/h after 3 minutes + 1s (183_000 ms) -> exceeds tunnel duration -> manual highway lights
        TopwayCarState.handleTwMessage(
            what = TopwayCarState.WHAT_CANBUS,
            arg1 = TopwayCarState.CAN_CMD_DFM_VEHICLE_INFO,
            arg2 = 0,
            obj = byteArrayOf(0x03, 0x00, 0x32, 0x00, 0x00),
            nowMs = 183_000L,
        )
        assertTrue(TopwayCarState.isManualHeadlightOn)
        assertFalse(TopwayCarState.resolveEffectiveCarSignalNight(isAstronomicalNight = false)!!)
        assertTrue(TopwayCarState.resolveEffectiveCarSignalNight(isAstronomicalNight = true)!!)
    }

    @Test
    fun `computeGalaOffset applies volume steps with hysteresis`() {
        // Sensitivity 0 (Off)
        assertEquals(0, TopwayCarState.computeGalaOffset(120.0f, sensitivity = 0))

        // Sensitivity 2 (Medium): thresholds 70 -> +1, 95 -> +2, 115 -> +3
        assertEquals(0, TopwayCarState.computeGalaOffset(50.0f, sensitivity = 2, previousOffset = 0))
        assertEquals(1, TopwayCarState.computeGalaOffset(72.0f, sensitivity = 2, previousOffset = 0))
        assertEquals(2, TopwayCarState.computeGalaOffset(97.0f, sensitivity = 2, previousOffset = 1))
        assertEquals(3, TopwayCarState.computeGalaOffset(116.0f, sensitivity = 2, previousOffset = 2))

        // Hysteresis dropping from 72 km/h: 67 km/h stays 1
        assertEquals(1, TopwayCarState.computeGalaOffset(67.0f, sensitivity = 2, previousOffset = 1))
        // Dropping below 65 km/h drops to 0
        assertEquals(0, TopwayCarState.computeGalaOffset(64.0f, sensitivity = 2, previousOffset = 1))
    }

    @Test
    fun `formatTripSummary builds bilingual summary with distance, km_L and battery`() {
        val summaryEs = TopwayVehicleOsdOverlay.formatTripSummary(
            distanceKm = 18.4f,
            avgKmL = 13.2f,
            voltage = 14.1f,
            spanish = true,
        )
        assertTrue(summaryEs.contains("Fin de viaje: 18.4 km"))
        assertTrue(summaryEs.contains("Rendimiento: 13.2 km/L"))
        assertTrue(summaryEs.contains("Batería: 14.1 V"))

        val summaryEn = TopwayVehicleOsdOverlay.formatTripSummary(
            distanceKm = 18.4f,
            avgKmL = 13.2f,
            voltage = 14.1f,
            spanish = false,
        )
        assertTrue(summaryEn.contains("Trip: 18.4 km"))
        assertTrue(summaryEn.contains("Avg: 13.2 km/L"))
        assertTrue(summaryEn.contains("Battery: 14.1 V"))
    }
}
