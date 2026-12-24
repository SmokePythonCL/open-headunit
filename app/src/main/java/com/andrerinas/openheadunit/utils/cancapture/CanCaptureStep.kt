package com.andrerinas.openheadunit.utils.cancapture

import androidx.annotation.StringRes
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.utils.TopwayCarState

/**
 * What the driver is asked to do, and the bits [TopwayCarState] reads for it. Any one of [expected]
 * is a match. The engine goes last because cranking can restart the unit.
 */
internal enum class CanCaptureStep(
    val id: String,
    @StringRes val title: Int,
    val expected: List<BitChange>,
) {
    HANDBRAKE("handbrake", R.string.can_capture_step_handbrake, info(0x06, 0)),
    REVERSE("reverse", R.string.can_capture_step_reverse, info(0x06, 1)),
    DOOR_FL("door_fl", R.string.can_capture_step_door_fl, door(7, x5Bit = 6)),
    DOOR_FR("door_fr", R.string.can_capture_step_door_fr, door(6, x5Bit = 7)),
    DOOR_RL("door_rl", R.string.can_capture_step_door_rl, door(5, x5Bit = 4)),
    DOOR_RR("door_rr", R.string.can_capture_step_door_rr, door(4, x5Bit = 5)),
    TRUNK("trunk", R.string.can_capture_step_trunk, door(3, x5Bit = 3)),
    HOOD("hood", R.string.can_capture_step_hood, listOf(BitChange(DOORS, 0, 2))),
    LIGHTS_POSITION("lights_position", R.string.can_capture_step_lights_position, info(0x01, 7)),
    LIGHTS_LOW("lights_low", R.string.can_capture_step_lights_low, info(0x01, 6)),
    LIGHTS_HIGH("lights_high", R.string.can_capture_step_lights_high, info(0x01, 5)),
    TURN_LEFT("turn_left", R.string.can_capture_step_turn_left, info(0x01, 4)),
    TURN_RIGHT("turn_right", R.string.can_capture_step_turn_right, info(0x01, 3)),
    WIPERS("wipers", R.string.can_capture_step_wipers, info(0x02, 0) + info(0x02, 1) + info(0x02, 2)),
    BELT_DRIVER("belt_driver", R.string.can_capture_step_belt_driver, info(0x06, 5)),
    BELT_PASSENGER("belt_passenger", R.string.can_capture_step_belt_passenger, info(0x06, 4)),
    LOCKS("locks", R.string.can_capture_step_locks, info(0x0D, 5) + info(0x0D, 4) + info(0x0D, 3) + info(0x0D, 2)),
    ENGINE("engine", R.string.can_capture_step_engine, (0..7).flatMap { info(0x0A, it) + info(0x0A, it, at = 2) }),
}

private val DOORS = FrameKey(TopwayCarState.CAN_CMD_DOORS, null)

private fun info(sub: Int, bit: Int, at: Int = 1): List<BitChange> =
    listOf(BitChange(FrameKey(TopwayCarState.CAN_CMD_DFM_VEHICLE_INFO, sub), at, bit))

/** Doors come in one of three frames, depending on the CANbox; see [TopwayCarState.parseRaiseDoors]. */
private fun door(bit: Int, x5Bit: Int): List<BitChange> =
    listOf(BitChange(DOORS, 0, bit)) + info(0x0E, bit) + info(0x05, x5Bit)
