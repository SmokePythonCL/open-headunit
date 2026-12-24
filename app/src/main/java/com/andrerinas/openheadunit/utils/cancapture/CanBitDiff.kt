package com.andrerinas.openheadunit.utils.cancapture

import com.andrerinas.openheadunit.utils.TopwayCarState

/** A frame kind: `0x7D` carries many under one command, told apart by the first payload byte. */
internal data class FrameKey(val arg1: Int, val sub: Int?) {
    override fun toString(): String =
        "0x${CanFrames.hex(arg1)}" + (sub?.let { "/${CanFrames.hex(it)}" } ?: "")

    companion object {
        fun of(arg1: Int, payload: ByteArray): FrameKey = FrameKey(
            arg1,
            if (arg1 == TopwayCarState.CAN_CMD_DFM_VEHICLE_INFO) payload.firstOrNull()?.let { it.toInt() and 0xFF } else null,
        )
    }
}

internal data class BitChange(val frame: FrameKey, val byteIndex: Int, val bit: Int) {
    override fun toString(): String = "$frame byte $byteIndex bit $bit"
}

/**
 * Finds the bits a driver action moved: those that held still beforehand and took the other value at
 * any moment afterwards. So a blinking indicator counts, and a counter that never rests does not.
 */
internal class CanBitDiff {
    private class Seen(first: ByteArray) {
        var high = first.copyOf()
        var low = first.copyOf()

        fun add(payload: ByteArray) {
            val size = minOf(high.size, payload.size)
            high = ByteArray(size) { (high[it].toInt() or payload[it].toInt()).toByte() }
            low = ByteArray(size) { (low[it].toInt() and payload[it].toInt()).toByte() }
        }
    }

    private val latest = HashMap<FrameKey, ByteArray>()
    private val before = HashMap<FrameKey, Seen>()
    private val after = LinkedHashMap<FrameKey, Seen>()
    private var acting = false

    fun startBaseline() {
        acting = false
        before.clear()
        after.clear()
        // A frame sent only on change may stay silent during the baseline.
        for ((key, payload) in latest) before[key] = Seen(payload)
    }

    fun startAction() {
        acting = true
    }

    fun add(arg1: Int, payload: ByteArray) {
        val key = FrameKey.of(arg1, payload)
        latest[key] = payload.copyOf()
        val target = if (acting) after else before
        val seen = target[key]
        if (seen == null) target[key] = Seen(payload) else seen.add(payload)
    }

    fun changes(): List<BitChange> = after.flatMap { (key, now) ->
        val was = before[key] ?: return@flatMap emptyList<BitChange>()
        (0 until minOf(was.high.size, now.high.size)).flatMap { at ->
            val wentHigh = now.high[at].toInt() and was.high[at].toInt().inv()
            val wentLow = now.low[at].toInt().inv() and was.low[at].toInt()
            val moved = (wentHigh or wentLow) and 0xFF
            (7 downTo 0).filter { (moved ushr it) and 1 == 1 }.map { BitChange(key, at, it) }
        }
    }

    /** Frames that appeared only after the action, which leaves nothing to compare them with. */
    fun newFrames(): List<FrameKey> = after.keys.filter { it !in before }
}
