package com.andrerinas.openheadunit.input

import android.annotation.SuppressLint
import android.view.KeyEvent

/**
 * Tells a short press from a long one on the Topway buttons that carry two actions. The MCU sends no
 * release, only repeats while a button is down, so a press is short once it goes quiet and long once
 * it outlasts [LONG_PRESS_MS].
 */
class TopwayPressTracker {

    data class Press(val code: Int, val isLong: Boolean)

    private var code = TopwayKey.NO_KEY
    private var firstAtMs = 0L
    private var lastAtMs = 0L
    // Reported already: what still arrives is the tail of the same press.
    private var reported = false

    /** Feeds one message. A different button ends the press before it, so both can be reported. */
    fun onMessage(newCode: Int, nowMs: Long): List<Press> {
        val presses = mutableListOf<Press>()
        if (newCode == code && nowMs - lastAtMs < TopwayKey.BUTTON_DEBOUNCE_MS) {
            lastAtMs = nowMs
        } else {
            if (code != TopwayKey.NO_KEY && !reported) presses += Press(code, isLong = false)
            code = newCode
            firstAtMs = nowMs
            lastAtMs = nowMs
            reported = false
        }
        longPress(nowMs)?.let { presses += it }
        return presses
    }

    /** When [onTimer] has something to decide, or null when nothing is pending. */
    fun nextCheckAtMs(): Long? =
        if (code == TopwayKey.NO_KEY || reported) null
        else minOf(lastAtMs + QUIET_MS, firstAtMs + LONG_PRESS_MS)

    fun onTimer(nowMs: Long): Press? {
        if (code == TopwayKey.NO_KEY || reported) return null
        longPress(nowMs)?.let { return it }
        if (nowMs - lastAtMs < QUIET_MS) return null
        reported = true
        return Press(code, isLong = false)
    }

    fun reset() {
        code = TopwayKey.NO_KEY
        reported = false
    }

    private fun longPress(nowMs: Long): Press? {
        // Quiet for longer than a repeat gap is a release, however late the timer ran.
        if (reported || nowMs - firstAtMs < LONG_PRESS_MS || nowMs - lastAtMs >= QUIET_MS) return null
        reported = true
        return Press(code, isLong = true)
    }

    companion object {
        /** Just over the longest repeat gap the MCU leaves, 364 ms. */
        const val QUIET_MS = 380L
        const val LONG_PRESS_MS = 600L

        @SuppressLint("InlinedApi") // only the number is used, and it is compiled in
        private val LONG_PRESS_CODES = mapOf(
            0x05 to KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
            0x06 to KeyEvent.KEYCODE_MEDIA_REWIND,
            0x07 to KeyEvent.KEYCODE_VOICE_ASSIST,
            0x12 to KeyEvent.KEYCODE_HOME,
        )

        val DUAL_ACTION_KEYS: Set<Int> = LONG_PRESS_CODES.keys

        fun longPressCode(topwayCode: Int): Int = LONG_PRESS_CODES.getValue(topwayCode)
    }
}
