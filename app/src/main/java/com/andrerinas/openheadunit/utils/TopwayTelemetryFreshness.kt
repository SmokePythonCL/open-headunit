package com.andrerinas.openheadunit.utils

import com.andrerinas.openheadunit.utils.TopwayCarState.VehicleTelemetryState

/**
 * Turns a reading back into "unknown" once its frame stops coming.
 *
 * The timeouts are guesses until the car's real frame rates are measured. Reverse is left out on
 * purpose: if the box only reports it on change, expiring it would bring the projection back over
 * the camera while still reversing. Odometer, range, fuel and temperatures change slowly enough to
 * keep, and ACC has its own broadcast.
 */
internal class TopwayTelemetryFreshness {

    private enum class Group(
        val timeoutMs: Long,
        val isIn: (VehicleTelemetryState) -> Boolean,
        val clear: (VehicleTelemetryState) -> VehicleTelemetryState,
    ) {
        SPEED(3_000L, { it.speedKmh != null }, { it.copy(speedKmh = null) }),
        RPM(3_000L, { it.rpm != null }, { it.copy(rpm = null) }),
        STATUS(10_000L, { it.handbrakeEngaged != null }, {
            it.copy(handbrakeEngaged = null, driverSeatBeltFastened = null, passengerSeatBeltFastened = null)
        }),
        LIGHTS(10_000L, { it.exteriorLights != null }, { it.copy(exteriorLights = null) }),
    }

    private val lastSeenMs = HashMap<Group, Long>()

    val isTracking: Boolean get() = lastSeenMs.isNotEmpty()

    /** [reading] holds only what one frame carried. */
    fun seen(reading: VehicleTelemetryState, uptimeMs: Long) {
        for (group in Group.values()) if (group.isIn(reading)) lastSeenMs[group] = uptimeMs
    }

    fun expire(state: VehicleTelemetryState, uptimeMs: Long): VehicleTelemetryState {
        var result = state
        val entries = lastSeenMs.entries.iterator()
        while (entries.hasNext()) {
            val (group, seenMs) = entries.next()
            if (uptimeMs - seenMs <= group.timeoutMs) continue
            result = group.clear(result)
            entries.remove()
        }
        return result
    }

    fun reset() = lastSeenMs.clear()
}
