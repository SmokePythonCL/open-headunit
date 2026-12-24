package com.andrerinas.openheadunit.phonecall.topway

import android.view.KeyEvent
import com.andrerinas.openheadunit.input.InputAction
import com.andrerinas.openheadunit.input.KeyCode

/**
 * What the phone keys of a Topway unit do while Android Auto runs.
 *
 * The firmware acts on them too. `com.tw.service` opens its phone screen over the projection, and
 * `com.tw.bt` answers or hangs up when the phone is on its hands-free link. So a call it knows about
 * is left to it, every other press goes to Android Auto, and the projection comes back in front.
 */
object TopwayCallKeyPolicy {

    const val KEY_PHONE = 0x18
    const val KEY_REJECT = 0x19
    const val KEY_BT_SCREEN = 0x2F

    const val VENDOR_PACKAGE = "com.tw.bt"
    const val ACTION_ACCEPT = "action.intent.AIOS_ACCEPT"

    /** The call `com.tw.bt` last reported. */
    enum class Call { IDLE, RINGING, ACTIVE }

    val CALL_ACTIONS: Map<String, Call> = mapOf(
        "action.bt.AIOS_INCOMING_RINGING" to Call.RINGING,
        "action.bt.AIOS_INCOMING_OFFHOOK" to Call.ACTIVE,
        "action.bt.AIOS_INCOMING_IDLE" to Call.IDLE,
        "action.bt.AIOS_OUTGOING_RINGING" to Call.ACTIVE,
        "action.bt.AIOS_OUTGOING_OFFHOOK" to Call.ACTIVE,
        "action.bt.AIOS_OUTGOING_IDLE" to Call.IDLE,
    )

    enum class Route {
        /** The press goes on like any other key. */
        PLAIN,

        /** `com.tw.bt` answers or hangs up on this same press, so a copy to the phone would undo it. */
        VENDOR,

        /** `com.tw.bt` only shows its screen on this key, so it is asked to answer. */
        VENDOR_ACCEPT,

        /** Android Auto answers what rings there, and shows its phone screen. */
        PROJECTION,
    }

    /** What [Route.PROJECTION] sends. The first answers a call only the phone knows about, the second opens the phone screen. */
    val PROJECTION_KEYS: List<Int> = listOf(KeyEvent.KEYCODE_CALL, KeyCode.KEY_TEL)

    /** When to look whether the firmware's screen is over the projection. It opens at its own pace. */
    val RAISE_CHECKS_MS: List<Long> = listOf(400L, 900L, 1_600L, 2_500L)

    fun route(code: Int, synthetic: Boolean, call: Call, binding: InputAction?, sessionLive: Boolean): Route {
        if (!sessionLive || isOwnChoice(binding)) return Route.PLAIN
        return when (code) {
            KEY_PHONE -> if (call == Call.IDLE) Route.PROJECTION else Route.VENDOR
            KEY_REJECT -> if (call == Call.IDLE) Route.PLAIN else Route.VENDOR
            KEY_BT_SCREEN -> when {
                // com.tw.bt makes this one itself during a call.
                call == Call.ACTIVE || synthetic -> Route.VENDOR
                call == Call.RINGING -> Route.VENDOR_ACCEPT
                else -> Route.PROJECTION
            }
            else -> Route.PLAIN
        }
    }

    /**
     * Whether to bring the projection back after the press. Only a press meant for Android Auto may
     * bring it up from behind another app, and a key the user bound to a screen of their own never does.
     */
    fun raises(code: Int, route: Route, binding: InputAction?, sessionLive: Boolean, wasInFront: Boolean): Boolean {
        if (!sessionLive || (code != KEY_PHONE && code != KEY_BT_SCREEN)) return false
        if (isOwnChoice(binding) && binding !is InputAction.AaKey) return false
        return wasInFront || route == Route.PROJECTION
    }

    /** A binding to one of [PROJECTION_KEYS] asks for what the key does anyway. */
    private fun isOwnChoice(binding: InputAction?): Boolean = when (binding) {
        null, InputAction.None -> false
        is InputAction.AaKey -> binding !in PROJECTION_KEYS.map { InputAction.AaKey(it) }
        else -> true
    }
}
