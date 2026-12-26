package com.andrerinas.openheadunit.utils.cancapture

import android.content.Context
import com.andrerinas.openheadunit.utils.AppLog
import com.andrerinas.openheadunit.utils.TopwayCarState
import com.andrerinas.openheadunit.utils.TripLogger
import java.io.File
import java.io.Writer

/**
 * Records CANbus frames to a private file, marked with what the driver was doing. Lives outside the
 * screen so a trip keeps recording while projecting. Main thread only, like the frames.
 */
internal object CanCaptureSession {
    const val TRIP = "trip"
    const val BASELINE_MS = 3_000L

    enum class Phase(val id: String) { IDLE("idle"), BASELINE("before"), ACTION("action"), DONE("after"), TRIP_RUNNING("trip") }

    /** Read off the main thread too, to keep the app open during a trip. */
    @Volatile var phase: Phase = Phase.IDLE
        private set
    var step: CanCaptureStep = CanCaptureStep.values().first()
        private set
    var frameCount = 0
        private set
    /** Null until a step finishes, and again when the next one starts. */
    var result: Result? = null
        private set

    class Result(val changes: List<BitChange>, val newFrames: List<FrameKey>, step: CanCaptureStep, val framesSeen: Int) {
        val matchesTable: Boolean = step.expected.any { it in changes }
    }

    private var diff = CanBitDiff()
    private var writer: Writer? = null
    private var bytesWritten = 0L
    private var lastFlushMs = 0L
    private var framesInStep = 0

    private fun file(context: Context) = File(File(context.filesDir, "can_capture"), "capture.csv")

    fun hasFile(context: Context): Boolean = file(context).length() > 0L

    fun select(next: CanCaptureStep) {
        if (phase == Phase.TRIP_RUNNING) return
        step = next
        phase = Phase.IDLE
        result = null
        flush()
    }

    fun startBaseline(context: Context): Boolean {
        if (phase == Phase.TRIP_RUNNING || !open(context)) return false
        result = null
        framesInStep = 0
        diff.startBaseline()
        phase = Phase.BASELINE
        return true
    }

    fun startAction() {
        if (phase != Phase.BASELINE) return
        diff.startAction()
        phase = Phase.ACTION
    }

    fun finishAction() {
        if (phase != Phase.ACTION) return
        result = Result(diff.changes(), diff.newFrames(), step, framesInStep)
        phase = Phase.DONE
        flush()
    }

    fun startTrip(context: Context): Boolean {
        if (!open(context)) return false
        result = null
        phase = Phase.TRIP_RUNNING
        return true
    }

    fun stopTrip() {
        if (phase != Phase.TRIP_RUNNING) return
        phase = Phase.IDLE
        flush()
    }

    /** Stops listening. The file stays until [delete]. */
    fun close() {
        TopwayCarState.frameTap = null
        runCatching { writer?.close() }
        writer = null
        phase = Phase.IDLE
        result = null
    }

    fun export(context: Context): String? {
        flush()
        return TripLogger.exportFileToDocuments(context, "can_capture", file(context))
    }

    fun delete(context: Context) {
        close()
        diff = CanBitDiff()
        frameCount = 0
        file(context).delete()
    }

    private fun open(context: Context): Boolean {
        if (writer != null) return true
        return try {
            val target = file(context)
            target.parentFile?.mkdirs()
            bytesWritten = target.length()
            val opened = target.bufferedWriterAppending()
            if (bytesWritten == 0L) opened.write(CanFrames.HEADER + "\n")
            writer = opened
            TopwayCarState.frameTap = ::onFrame
            true
        } catch (e: Exception) {
            AppLog.e("CanCaptureSession: cannot open the capture file", e)
            false
        }
    }

    private fun File.bufferedWriterAppending(): Writer =
        java.io.FileOutputStream(this, true).bufferedWriter()

    internal fun onFrame(uptimeMs: Long, arg1: Int, payload: ByteArray) {
        diff.add(arg1, payload)
        framesInStep++
        val out = writer ?: return
        val stepId = if (phase == Phase.TRIP_RUNNING) TRIP else step.id
        val line = CanFrames.line(uptimeMs, stepId, phase.id, arg1, payload)
        try {
            out.write(line)
            out.write("\n")
            frameCount++
            bytesWritten += line.length + 1
            // Turning the key off can cut the power, so a trip never holds much unwritten.
            if (uptimeMs - lastFlushMs >= FLUSH_EVERY_MS) {
                out.flush()
                lastFlushMs = uptimeMs
            }
            if (bytesWritten >= MAX_BYTES) {
                AppLog.w("CanCaptureSession: capture file is full, stopping")
                close()
            }
        } catch (e: Exception) {
            AppLog.e("CanCaptureSession: write failed, stopping", e)
            close()
        }
    }

    private fun flush() {
        runCatching { writer?.flush() }
    }

    private const val FLUSH_EVERY_MS = 2_000L
    private const val MAX_BYTES = 64L * 1024 * 1024
}
