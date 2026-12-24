package com.andrerinas.openheadunit.aap.protocol.messages

import com.andrerinas.openheadunit.utils.TopwayCarState.VehicleTelemetryState

/**
 * Sensor events for the phone, or null while the car has not given the reading. The protocol has no
 * "unknown", and a made-up handbrake or a zero speed would tell the phone the car is parked.
 */
object TopwaySensorEvents {
    private const val FAKE_SPEED_E3 = 500

    fun speed(telemetry: VehicleTelemetryState, fakeSpeed: Boolean): CarSpeedEvent? =
        if (fakeSpeed) CarSpeedEvent(FAKE_SPEED_E3) else telemetry.speedMetersPerSecE3?.let { CarSpeedEvent(it) }

    fun rpm(telemetry: VehicleTelemetryState): RpmEvent? = telemetry.rpm?.let { RpmEvent(it) }

    fun parkingBrake(telemetry: VehicleTelemetryState, fakeSpeed: Boolean): ParkingBrakeEvent? =
        if (fakeSpeed) ParkingBrakeEvent(true) else telemetry.handbrakeEngaged?.let { ParkingBrakeEvent(it) }

    fun gear(telemetry: VehicleTelemetryState): GearEvent? {
        val reverse = telemetry.reverseGear == true
        if (!reverse && telemetry.handbrakeEngaged == null) return null
        return GearEvent.fromReverseAndHandbrake(reverse, telemetry.handbrakeEngaged)
    }
}
