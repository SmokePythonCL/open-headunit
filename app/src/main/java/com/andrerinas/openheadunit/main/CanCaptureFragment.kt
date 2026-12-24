package com.andrerinas.openheadunit.main

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.utils.ToastUtils
import com.andrerinas.openheadunit.utils.TopwayCarState
import com.andrerinas.openheadunit.utils.cancapture.CanCaptureSession
import com.andrerinas.openheadunit.utils.cancapture.CanCaptureSession.Phase
import com.andrerinas.openheadunit.utils.cancapture.CanCaptureStep
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton

/** Walks the driver through one action at a time and shows which CANbus bits it moved. */
class CanCaptureFragment : Fragment() {

    private lateinit var txtProgress: TextView
    private lateinit var txtStep: TextView
    private lateinit var txtInstruction: TextView
    private lateinit var txtResult: TextView
    private lateinit var btnMain: MaterialButton
    private lateinit var btnRepeat: MaterialButton
    private lateinit var btnPrevious: MaterialButton
    private lateinit var btnSkip: MaterialButton
    private lateinit var btnTrip: MaterialButton
    private lateinit var btnExport: MaterialButton
    private lateinit var btnDelete: MaterialButton

    private val handler = Handler(Looper.getMainLooper())
    private val endBaseline = Runnable {
        CanCaptureSession.startAction()
        render()
    }
    private val refresh = object : Runnable {
        override fun run() {
            render()
            handler.postDelayed(this, REFRESH_MS)
        }
    }
    // Registering is what opens the bus.
    private val carListener = object : TopwayCarState.Listener {}

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.fragment_can_capture, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        view.findViewById<MaterialToolbar>(R.id.toolbar).setNavigationOnClickListener {
            findNavController().popBackStack()
        }
        txtProgress = view.findViewById(R.id.txt_capture_progress)
        txtStep = view.findViewById(R.id.txt_capture_step)
        txtInstruction = view.findViewById(R.id.txt_capture_instruction)
        txtResult = view.findViewById(R.id.txt_capture_result)
        btnMain = view.findViewById(R.id.btn_capture_main)
        btnRepeat = view.findViewById(R.id.btn_capture_repeat)
        btnPrevious = view.findViewById(R.id.btn_capture_previous)
        btnSkip = view.findViewById(R.id.btn_capture_skip)
        btnTrip = view.findViewById(R.id.btn_capture_trip)
        btnExport = view.findViewById(R.id.btn_capture_export)
        btnDelete = view.findViewById(R.id.btn_capture_delete)

        btnMain.setOnClickListener {
            when (CanCaptureSession.phase) {
                Phase.IDLE -> startStep()
                Phase.ACTION -> CanCaptureSession.finishAction()
                Phase.DONE -> move(1)
                else -> Unit
            }
            render()
        }
        btnRepeat.setOnClickListener { startStep(); render() }
        btnPrevious.setOnClickListener { move(-1); render() }
        btnSkip.setOnClickListener { move(1); render() }
        btnTrip.setOnClickListener {
            if (CanCaptureSession.phase == Phase.TRIP_RUNNING) {
                CanCaptureSession.stopTrip()
            } else {
                handler.removeCallbacks(endBaseline)
                if (!CanCaptureSession.startTrip(requireContext())) toast(getString(R.string.can_capture_file_error))
            }
            render()
        }
        btnExport.setOnClickListener {
            val path = CanCaptureSession.export(requireContext())
            toast(if (path == null) getString(R.string.can_capture_file_error)
            else getString(R.string.vehicle_telemetry_exported, path))
        }
        btnDelete.setOnClickListener {
            AlertDialog.Builder(requireContext())
                .setMessage(R.string.can_capture_delete_confirm)
                .setPositiveButton(R.string.can_capture_delete) { _, _ ->
                    handler.removeCallbacks(endBaseline)
                    CanCaptureSession.delete(requireContext())
                    render()
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
    }

    override fun onStart() {
        super.onStart()
        TopwayCarState.registerListener(requireContext(), carListener)
        handler.post(refresh)
    }

    override fun onStop() {
        super.onStop()
        handler.removeCallbacksAndMessages(null)
        TopwayCarState.unregisterListener(carListener)
        // The reverse camera covers this screen during its own step, so ACTION has to survive.
        if (CanCaptureSession.phase == Phase.BASELINE) CanCaptureSession.select(CanCaptureSession.step)
    }

    override fun onDestroy() {
        super.onDestroy()
        if ((isRemoving || activity?.isFinishing == true) && CanCaptureSession.phase != Phase.TRIP_RUNNING) CanCaptureSession.close()
    }

    private fun startStep() {
        if ((TopwayCarState.telemetryState.speedKmh ?: 0f) > MAX_SPEED_KMH) {
            toast(getString(R.string.can_capture_moving))
            return
        }
        if (!CanCaptureSession.startBaseline(requireContext())) {
            toast(getString(R.string.can_capture_file_error))
            return
        }
        handler.removeCallbacks(endBaseline)
        handler.postDelayed(endBaseline, CanCaptureSession.BASELINE_MS)
    }

    private fun move(by: Int) {
        handler.removeCallbacks(endBaseline)
        val steps = CanCaptureStep.values()
        CanCaptureSession.select(steps[(CanCaptureSession.step.ordinal + by).coerceIn(0, steps.lastIndex)])
    }

    private fun render() {
        if (!isAdded) return
        val phase = CanCaptureSession.phase
        val step = CanCaptureSession.step
        val steps = CanCaptureStep.values()
        val trip = phase == Phase.TRIP_RUNNING
        val last = step.ordinal == steps.lastIndex
        val supported = TopwayCarState.isSupported

        txtProgress.text = if (supported) {
            getString(R.string.can_capture_progress, step.ordinal + 1, steps.size, CanCaptureSession.frameCount)
        } else {
            getString(R.string.vehicle_telemetry_bus_unavailable)
        }
        txtStep.text = getString(if (trip) R.string.can_capture_trip_running else step.title)
        txtInstruction.text = getString(when (phase) {
            Phase.IDLE -> R.string.can_capture_hint_idle
            Phase.BASELINE -> R.string.can_capture_hint_baseline
            Phase.ACTION -> if (step == CanCaptureStep.ENGINE) R.string.can_capture_hint_engine else R.string.can_capture_hint_action
            Phase.DONE -> R.string.can_capture_hint_done
            Phase.TRIP_RUNNING -> R.string.can_capture_hint_trip
        })
        txtResult.text = resultText()

        btnMain.setText(when (phase) {
            Phase.ACTION -> R.string.can_capture_done
            Phase.DONE -> R.string.can_capture_next
            else -> R.string.can_capture_start
        })
        btnMain.isEnabled = supported && (phase == Phase.IDLE || phase == Phase.ACTION || (phase == Phase.DONE && !last))
        btnRepeat.isEnabled = phase == Phase.DONE
        btnPrevious.isEnabled = !trip && step.ordinal > 0
        btnSkip.isEnabled = !trip && !last
        btnTrip.isEnabled = supported
        btnTrip.setText(if (trip) R.string.can_capture_trip_stop else R.string.can_capture_trip_start)
        val hasFile = CanCaptureSession.hasFile(requireContext())
        btnExport.isEnabled = hasFile
        btnDelete.isEnabled = hasFile && !trip
    }

    private fun resultText(): String {
        val result = CanCaptureSession.result ?: return ""
        val verdict = when {
            result.framesSeen == 0 -> R.string.can_capture_result_silent
            result.matchesTable -> R.string.can_capture_result_match
            result.changes.isEmpty() && result.newFrames.isEmpty() -> R.string.can_capture_result_nothing
            else -> R.string.can_capture_result_other
        }
        val lines = result.changes.map { it.toString() } + result.newFrames.map { "$it (new)" }
        val shown = lines.take(MAX_LINES)
        val hidden = lines.size - shown.size
        return (listOf(getString(verdict)) + shown + (if (hidden > 0) listOf("+$hidden") else emptyList())).joinToString("\n")
    }

    private fun toast(text: String) = ToastUtils.showToast(requireContext(), text, Toast.LENGTH_LONG, force = true)

    private companion object {
        const val REFRESH_MS = 500L
        const val MAX_SPEED_KMH = 3f
        const val MAX_LINES = 12
    }
}
