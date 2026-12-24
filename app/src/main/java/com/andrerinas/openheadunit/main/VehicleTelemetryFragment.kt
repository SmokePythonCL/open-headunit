package com.andrerinas.openheadunit.main

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.utils.ToastUtils
import com.andrerinas.openheadunit.utils.TopwayCarState
import com.andrerinas.openheadunit.utils.TripLogger
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import java.util.Locale

/**
 * Read-only live vehicle telemetry and diagnostics screen (CANbus 0x7D, 0x24, 0x41).
 * Strictly separated from ECU/BCM write settings ([VehicleSettingsFragment]) and static
 * projection identity metadata ([VehicleInfoFragment]).
 */
class VehicleTelemetryFragment : Fragment() {

    private lateinit var txtStatus: TextView
    private lateinit var txtPowertrain: TextView
    private lateinit var txtTrips: TextView
    private lateinit var txtBody: TextView
    private lateinit var txtDiagnostics: TextView
    private lateinit var btnToggleSniffer: MaterialButton

    private val carListener = object : TopwayCarState.Listener {
        override fun onTelemetryChanged(telemetry: TopwayCarState.VehicleTelemetryState) {
            renderAll()
        }

        override fun onDoorsChanged(doors: TopwayCarState.DoorState) {
            renderAll()
        }

        override fun onFaultsChanged(faults: TopwayCarState.VehicleFaultState) {
            renderAll()
        }

        override fun onCanFrameSniffed(record: TopwayCarState.CanFrameRecord) {
            renderDiagnosticsOnly()
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = inflater.inflate(R.layout.fragment_vehicle_telemetry, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        view.findViewById<MaterialToolbar>(R.id.toolbar).setNavigationOnClickListener {
            findNavController().popBackStack()
        }

        txtStatus = view.findViewById(R.id.txt_telemetry_status)
        txtPowertrain = view.findViewById(R.id.txt_powertrain_data)
        txtTrips = view.findViewById(R.id.txt_trips_data)
        txtBody = view.findViewById(R.id.txt_body_data)
        txtDiagnostics = view.findViewById(R.id.txt_diagnostics_data)
        btnToggleSniffer = view.findViewById(R.id.btn_toggle_sniffer)

        view.findViewById<MaterialButton>(R.id.btn_capture_telemetry).setOnClickListener {
            if (TopwayCarState.isSupported) {
                TopwayCarState.retryStart(requireContext())
                TopwayCarState.queryCurrentState()
                TopwayCarState.queryDfmConfig()
                renderAll()
                ToastUtils.showToast(requireContext(), getString(R.string.vehicle_settings_sync_requested), Toast.LENGTH_SHORT, force = true)
            } else {
                renderAll()
                ToastUtils.showToast(requireContext(), getString(R.string.vehicle_telemetry_bus_unavailable), Toast.LENGTH_SHORT, force = true)
            }
        }

        view.findViewById<MaterialButton>(R.id.btn_export_trips).setOnClickListener {
            val ctx = requireContext()
            val trips = TripLogger.loadTrips(ctx)
            if (trips.isEmpty()) {
                ToastUtils.showToast(ctx, getString(R.string.vehicle_telemetry_no_trips), Toast.LENGTH_SHORT, force = true)
            } else {
                val path = TripLogger.exportCsvToDocuments(ctx, "trips", TripLogger.buildTripsCsv(trips))
                ToastUtils.showToast(ctx, getString(R.string.vehicle_telemetry_exported, path ?: "-"), Toast.LENGTH_LONG, force = true)
            }
        }

        btnToggleSniffer.setOnClickListener {
            val next = !TopwayCarState.snifferEnabled
            TopwayCarState.setSnifferEnabled(next)
            updateSnifferButton()
            renderDiagnosticsOnly()
        }

        view.findViewById<MaterialButton>(R.id.btn_export_sniffer).setOnClickListener {
            val ctx = requireContext()
            val frames = TopwayCarState.getSniffedFrames()
            if (frames.isEmpty()) {
                ToastUtils.showToast(ctx, getString(R.string.vehicle_telemetry_sniffer_empty), Toast.LENGTH_SHORT, force = true)
            } else {
                val path = TripLogger.exportCsvToDocuments(ctx, "canbus_sniffer", TripLogger.buildSnifferCsv(frames))
                ToastUtils.showToast(ctx, getString(R.string.vehicle_telemetry_exported, path ?: "-"), Toast.LENGTH_LONG, force = true)
            }
        }

        view.findViewById<MaterialButton>(R.id.btn_guided_capture).setOnClickListener {
            findNavController().navigate(R.id.action_vehicleTelemetryFragment_to_canCaptureFragment)
        }

        updateSnifferButton()
        renderAll()
    }

    override fun onStart() {
        super.onStart()
        TopwayCarState.registerListener(requireContext(), carListener)
        if (TopwayCarState.isSupported) {
            TopwayCarState.queryCurrentState()
        }
        renderAll()
    }

    override fun onStop() {
        super.onStop()
        TopwayCarState.unregisterListener(carListener)
    }

    private fun updateSnifferButton() {
        btnToggleSniffer.setText(
            if (TopwayCarState.snifferEnabled) R.string.vehicle_telemetry_sniffer_stop
            else R.string.vehicle_telemetry_sniffer_start
        )
    }

    private fun renderAll() {
        if (!isAdded) return
        val t = TopwayCarState.telemetryState
        val d = TopwayCarState.doorState

        val busLine = if (TopwayCarState.isSupported) {
            getString(R.string.vehicle_telemetry_bus_connected)
        } else {
            getString(R.string.vehicle_telemetry_bus_unavailable)
        }
        txtStatus.text = "$busLine\n${TopwayCarState.diagnosticSummary()}"

        val voltStr = t.batteryVoltage?.let {
            val warn = if (it < 12.1f) " (LOW)" else ""
            String.format(Locale.US, "%.2f V%s", it, warn)
        } ?: "--"
        txtPowertrain.text = buildString {
            appendLine("Speed: ${t.speedKmh?.let { String.format(Locale.US, "%.1f km/h", it) } ?: "--"}  |  Avg: ${t.avgSpeedKmh?.let { String.format(Locale.US, "%.1f km/h", it) } ?: "--"}")
            appendLine("RPM: ${t.rpm ?: "--"}  |  Battery: $voltStr")
            appendLine("Coolant: ${t.coolantTempC?.let { "$it °C" } ?: "--"}  |  Oil: ${t.oilTempC?.let { "$it °C" } ?: "--"}  |  Ext: ${t.exteriorTempC?.let { "$it °C" } ?: "--"}")
            append("Wipers: ${t.wiperLevel ?: "--"}")
        }

        val savedTrips = TripLogger.loadTrips(requireContext()).size
        txtTrips.text = buildString {
            appendLine("Odometer: ${t.odometerKm?.let { String.format(Locale.US, "%.1f km", it) } ?: "--"}  |  Range: ${t.rangeKm?.let { "$it km" } ?: "--"}")
            appendLine("Trip A: ${t.tripAKm?.let { String.format(Locale.US, "%.1f km", it) } ?: "--"}  |  Trip B: ${t.tripBKm?.let { String.format(Locale.US, "%.1f km", it) } ?: "--"}")
            appendLine("Fuel (inst / avg): ${t.instantKmPerLiter?.let { String.format(Locale.US, "%.1f km/L", it) } ?: "--"} / ${t.avgKmPerLiter?.let { String.format(Locale.US, "%.1f km/L", it) } ?: "--"}")
            append("Recorded trips stored: $savedTrips")
        }

        val lights = t.exteriorLights
        val locks = t.doorLocks
        val pulses = t.wheelPulses
        txtBody.text = buildString {
            appendLine("Doors open: FL=${yn(d.frontLeftOpen)} FR=${yn(d.frontRightOpen)} RL=${yn(d.rearLeftOpen)} RR=${yn(d.rearRightOpen)} Trunk=${yn(d.trunkOpen)} Hood=${yn(d.hoodOpen)}")
            if (locks != null) {
                appendLine("Door locks: FL=${lockStr(locks.frontLeftLocked)} FR=${lockStr(locks.frontRightLocked)} RL=${lockStr(locks.rearLeftLocked)} RR=${lockStr(locks.rearRightLocked)}")
            }
            appendLine("Handbrake: ${yn(t.handbrakeEngaged)}  |  Reverse: ${yn(t.reverseGear)}  |  ACC: ${yn(t.accOn)}  |  Skylight: ${yn(t.skylightOpen)}")
            appendLine("Seatbelts: Driver=${yn(t.driverSeatBeltFastened)}  Passenger=${yn(t.passengerSeatBeltFastened)}")
            if (lights != null) {
                appendLine("Lights: Pos=${yn(lights.widthLights)} Low=${yn(lights.lowBeam)} High=${yn(lights.highBeam)} FogF=${yn(lights.frontFog)} FogR=${yn(lights.rearFog)}")
            }
            if (pulses != null) {
                append("ABS wheel pulses: FL=${pulses.frontLeft} FR=${pulses.frontRight} RL=${pulses.rearLeft} RR=${pulses.rearRight}")
            }
        }

        renderDiagnosticsOnly()
    }

    private fun renderDiagnosticsOnly() {
        if (!isAdded) return
        val t = TopwayCarState.telemetryState
        val faults = TopwayCarState.faultState
        val frames = TopwayCarState.getSniffedFrames()
        txtDiagnostics.text = buildString {
            appendLine("VIN: ${t.vin ?: "--"}")
            appendLine("ECU Faults (0x41): ${if (faults.hasFaults) "${faults.activeBitCount} active flag(s)" else "None detected"}")
            append("CANbus Sniffer: ${if (TopwayCarState.snifferEnabled) "RECORDING" else "OFF"} (${frames.size} frame(s) buffered)")
            if (frames.isNotEmpty()) {
                val last = frames.last()
                append("\nLast: 0x%02X -> %s".format(last.arg1, last.payloadHex))
            }
        }
    }

    private fun yn(v: Boolean?): String = when (v) {
        true -> "ON"
        false -> "OFF"
        null -> "--"
    }

    private fun lockStr(v: Boolean?): String = when (v) {
        true -> "LOCK"
        false -> "OPEN"
        null -> "--"
    }
}
