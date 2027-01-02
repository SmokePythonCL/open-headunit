package com.andrerinas.openheadunit.utils

import com.andrerinas.openheadunit.utils.TopwayCarState.VehicleTelemetryState

/**
 * Turns a reading back into "unknown" once its frame stops coming.
 *
 * Only for readings that never rest while driving. A T5 L captured on 2026-12-24 sends the status
 * and lights frames once per change, so a handbrake, a reverse gear or a lamp left as it is stays
 * silent and still holds. A trip on 2027-01-02 never went more than 1 s without a speed frame while
 * moving, but a stopped car went silent for up to 97 s after a last 0, so a 0 holds too.
 */
internal class TopwayTelemetryFreshness {

    private enum class Group(
        val timeoutMs: Long,
        val isIn: (VehicleTelemetryState) -> Boolean,
        val clear: (VehicleTelemetryState) -> VehicleTelemetryState,
        val rests: (VehicleTelemetryState) -> Boolean = { false },
    ) {
        SPEED(3_000L, { it.speedKmh != null }, { it.copy(speedKmh = null) }, { it.speedKmh == 0f }),
        RPM(3_000L, { it.rpm != null }, { it.copy(rpm = null) }),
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
            if (!group.rests(result)) result = group.clear(result)
            entries.remove()
        }
        return result
    }

    fun reset() = lastSeenMs.clear()
}
