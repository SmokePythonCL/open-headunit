package com.andrerinas.openheadunit.utils.cancapture

import com.andrerinas.openheadunit.utils.TopwayCarState

/** One frame of a capture file. [step] is the [CanCaptureStep] id, or [CanCaptureSession.TRIP]. */
internal class CapturedFrame(
    val uptimeMs: Long,
    val step: String,
    val phase: String,
    val arg1: Int,
    val payload: ByteArray,
)

/** The capture file: plain CSV, so one from the car can be replayed in a unit test. */
internal object CanFrames {
    const val HEADER = "uptime_ms,step,phase,arg1_hex,payload_hex"
    private const val VIN_FILLER = 'X'.code.toByte()

    fun line(uptimeMs: Long, step: String, phase: String, arg1: Int, payload: ByteArray): String =
        "$uptimeMs,$step,$phase,${hex(arg1)},${withoutVin(arg1, payload).joinToString(" ") { hex(it.toInt()) }}"

    fun parse(line: String): CapturedFrame? {
        val fields = line.split(',')
        if (fields.size != 5) return null
        val uptimeMs = fields[0].toLongOrNull() ?: return null
        val arg1 = fields[3].toIntOrNull(16) ?: return null
        val bytes = fields[4].split(' ').filter { it.isNotEmpty() }.map { it.toIntOrNull(16) ?: return null }
        return CapturedFrame(uptimeMs, fields[1], fields[2], arg1, ByteArray(bytes.size) { bytes[it].toByte() })
    }

    /** Same length, so the frame still parses. */
    fun withoutVin(arg1: Int, payload: ByteArray): ByteArray {
        if (arg1 != TopwayCarState.CAN_CMD_DFM_VEHICLE_INFO || payload.firstOrNull()?.toInt() != 0) return payload
        return ByteArray(payload.size) { if (it == 0) 0 else VIN_FILLER }
    }

    fun hex(value: Int): String = "%02X".format(value and 0xFF)
}
