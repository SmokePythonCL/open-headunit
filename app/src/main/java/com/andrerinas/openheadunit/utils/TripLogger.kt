package com.andrerinas.openheadunit.utils

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Lightweight trip and CANbus sniffer recorder stored in private app storage (`filesDir/trips`),
 * with one-tap export to `Documents/OpenHeadunit/` (no storage permissions required on API 29+,
 * direct file fallback on API 21-28 when writable).
 */
object TripLogger {

    data class TripSummary(
        val id: String,
        val startedAtMs: Long,
        val endedAtMs: Long,
        val startOdometerKm: Float?,
        val endOdometerKm: Float?,
        val maxSpeedKmh: Float,
        val avgSpeedKmh: Float,
        val minVoltage: Float?,
        val maxVoltage: Float?,
        val avgFuelL100km: Float?,
    ) {
        val distanceKm: Float?
            get() = if (startOdometerKm != null && endOdometerKm != null && endOdometerKm >= startOdometerKm) {
                endOdometerKm - startOdometerKm
            } else {
                null
            }
    }

    private var activeStartMs: Long = 0L
    private var activeStartOdo: Float? = null
    private var activeEndOdo: Float? = null
    private var maxSpeed: Float = 0f
    private var speedSum: Double = 0.0
    private var speedSamples: Int = 0
    private var minVolt: Float? = null
    private var maxVolt: Float? = null
    private var lastAvgFuel: Float? = null

    @Synchronized
    fun onTelemetrySample(telemetry: TopwayCarState.VehicleTelemetryState, nowMs: Long = System.currentTimeMillis()) {
        // Readings still change after the key is out, and would open a trip that lasts all night.
        if (telemetry.accOn == false) return
        if (activeStartMs == 0L) {
            activeStartMs = nowMs
            activeStartOdo = telemetry.odometerKm
        }
        if (activeStartOdo == null && telemetry.odometerKm != null) {
            activeStartOdo = telemetry.odometerKm
        }
        if (telemetry.odometerKm != null) {
            activeEndOdo = telemetry.odometerKm
        }
        telemetry.speedKmh?.let { spd ->
            if (spd > maxSpeed) maxSpeed = spd
            speedSum += spd
            speedSamples++
        }
        telemetry.batteryVoltage?.let { v ->
            minVolt = minVolt?.let { minOf(it, v) } ?: v
            maxVolt = maxVolt?.let { maxOf(it, v) } ?: v
        }
        if (telemetry.avgFuelL100km != null) {
            lastAvgFuel = telemetry.avgFuelL100km
        }
    }

    @Synchronized
    fun currentActiveTrip(nowMs: Long = System.currentTimeMillis()): TripSummary? {
        if (activeStartMs == 0L) return null
        val avg = if (speedSamples > 0) (speedSum / speedSamples).toFloat() else 0f
        return TripSummary(
            id = activeStartMs.toString(),
            startedAtMs = activeStartMs,
            endedAtMs = nowMs,
            startOdometerKm = activeStartOdo,
            endOdometerKm = activeEndOdo,
            maxSpeedKmh = maxSpeed,
            avgSpeedKmh = avg,
            minVoltage = minVolt,
            maxVoltage = maxVolt,
            avgFuelL100km = lastAvgFuel,
        )
    }

    @Synchronized
    fun finishAndSaveTrip(context: Context, nowMs: Long = System.currentTimeMillis()): TripSummary? {
        val summary = currentActiveTrip(nowMs) ?: return null
        val hasDistance = (summary.distanceKm ?: 0f) >= 0.1f || summary.maxSpeedKmh >= 5f
        resetActive()
        if (!hasDistance) return null

        val list = loadTrips(context).toMutableList()
        list.add(0, summary)
        while (list.size > 50) list.removeAt(list.lastIndex)
        saveTrips(context, list)
        return summary
    }

    @Synchronized
    fun resetActive() {
        activeStartMs = 0L
        activeStartOdo = null
        activeEndOdo = null
        maxSpeed = 0f
        speedSum = 0.0
        speedSamples = 0
        minVolt = null
        maxVolt = null
        lastAvgFuel = null
    }

    fun loadTrips(context: Context): List<TripSummary> {
        val file = File(File(context.filesDir, "trips"), "history.json")
        if (!file.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText())
            (0 until arr.length()).map { idx ->
                val obj = arr.getJSONObject(idx)
                TripSummary(
                    id = obj.optString("id"),
                    startedAtMs = obj.optLong("startedAtMs"),
                    endedAtMs = obj.optLong("endedAtMs"),
                    startOdometerKm = if (obj.has("startOdo")) obj.getDouble("startOdo").toFloat() else null,
                    endOdometerKm = if (obj.has("endOdo")) obj.getDouble("endOdo").toFloat() else null,
                    maxSpeedKmh = obj.optDouble("maxSpeed", 0.0).toFloat(),
                    avgSpeedKmh = obj.optDouble("avgSpeed", 0.0).toFloat(),
                    minVoltage = if (obj.has("minVolt")) obj.getDouble("minVolt").toFloat() else null,
                    maxVoltage = if (obj.has("maxVolt")) obj.getDouble("maxVolt").toFloat() else null,
                    avgFuelL100km = if (obj.has("avgFuel")) obj.getDouble("avgFuel").toFloat() else null,
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun saveTrips(context: Context, trips: List<TripSummary>) {
        val dir = File(context.filesDir, "trips").apply { mkdirs() }
        val arr = JSONArray()
        for (t in trips) {
            val o = JSONObject()
                .put("id", t.id)
                .put("startedAtMs", t.startedAtMs)
                .put("endedAtMs", t.endedAtMs)
                .put("maxSpeed", t.maxSpeedKmh.toDouble())
                .put("avgSpeed", t.avgSpeedKmh.toDouble())
            t.startOdometerKm?.let { o.put("startOdo", it.toDouble()) }
            t.endOdometerKm?.let { o.put("endOdo", it.toDouble()) }
            t.minVoltage?.let { o.put("minVolt", it.toDouble()) }
            t.maxVoltage?.let { o.put("maxVolt", it.toDouble()) }
            t.avgFuelL100km?.let { o.put("avgFuel", it.toDouble()) }
            arr.put(o)
        }
        File(dir, "history.json").writeText(arr.toString())
    }

    fun exportCsvToDocuments(context: Context, fileNamePrefix: String, csvContent: String): String? =
        exportToDocuments(context, fileNamePrefix) { it.write(csvContent.toByteArray()) }

    /** Streams [source], which can be too large to hold in memory. */
    fun exportFileToDocuments(context: Context, fileNamePrefix: String, source: File): String? =
        runCatching {
            exportToDocuments(context, fileNamePrefix) { out -> source.inputStream().use { it.copyTo(out) } }
        }.getOrNull()

    private fun exportToDocuments(context: Context, fileNamePrefix: String, write: (OutputStream) -> Unit): String? {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val fileName = "${fileNamePrefix}_$stamp.csv"
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, "text/csv")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOCUMENTS}/OpenHeadunit")
                }
                val uri = context.contentResolver.insert(MediaStore.Files.getContentUri("external"), values)
                    ?: return null
                context.contentResolver.openOutputStream(uri)?.use(write)
                "Documents/OpenHeadunit/$fileName"
            } else {
                val docs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
                } else {
                    File(Environment.getExternalStorageDirectory(), "Documents")
                }
                val targetDir = File(docs, "OpenHeadunit").apply { mkdirs() }
                val outFile = File(targetDir, fileName)
                outFile.outputStream().use(write)
                outFile.absolutePath
            }
        }.getOrElse {
            val privateFile = File(File(context.filesDir, "exports").apply { mkdirs() }, fileName)
            privateFile.outputStream().use(write)
            privateFile.absolutePath
        }
    }

    fun buildTripsCsv(trips: List<TripSummary>): String {
        val sb = StringBuilder("id,started_ms,ended_ms,distance_km,max_speed_kmh,avg_speed_kmh,min_volt,max_volt,avg_fuel_l100km\n")
        for (t in trips) {
            sb.append(t.id).append(',')
                .append(t.startedAtMs).append(',')
                .append(t.endedAtMs).append(',')
                .append(t.distanceKm?.let { "%.2f".format(Locale.US, it) } ?: "").append(',')
                .append("%.1f".format(Locale.US, t.maxSpeedKmh)).append(',')
                .append("%.1f".format(Locale.US, t.avgSpeedKmh)).append(',')
                .append(t.minVoltage?.let { "%.2f".format(Locale.US, it) } ?: "").append(',')
                .append(t.maxVoltage?.let { "%.2f".format(Locale.US, it) } ?: "").append(',')
                .append(t.avgFuelL100km?.let { "%.1f".format(Locale.US, it) } ?: "")
                .append('\n')
        }
        return sb.toString()
    }

    fun buildSnifferCsv(frames: List<TopwayCarState.CanFrameRecord>): String {
        val sb = StringBuilder("timestamp_ms,what_hex,arg1_hex,arg2,payload_hex\n")
        for (f in frames) {
            sb.append(f.timestampMs).append(',')
                .append("0x%04X".format(f.what)).append(',')
                .append("0x%02X".format(f.arg1)).append(',')
                .append(f.arg2).append(',')
                .append('"').append(f.payloadHex).append('"')
                .append('\n')
        }
        return sb.toString()
    }
}
