package com.andrerinas.openheadunit.main

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.utils.Settings
import com.andrerinas.openheadunit.utils.ToastUtils
import com.andrerinas.openheadunit.utils.TopwayCarState
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.switchmaterial.SwitchMaterial
import java.util.Locale

/**
 * Bidirectional ECU/BCM vehicle configuration screen (Follow-Me-Home, ceiling delay, power saving,
 * door locks, remote windows, maintenance reminders, and separate Quick Climate scenarios).
 */
class VehicleSettingsFragment : Fragment() {

    private lateinit var settings: Settings
    private lateinit var txtSyncStatus: TextView
    private lateinit var btnFollowMeHome: MaterialButton
    private lateinit var btnCeilingDelay: MaterialButton
    private lateinit var btnPowerSaving: MaterialButton
    private lateinit var btnRemoteFeedback: MaterialButton
    private lateinit var swSpeedLock: SwitchMaterial
    private lateinit var swAutoRelock: SwitchMaterial
    private lateinit var swDrivingLatch: SwitchMaterial
    private lateinit var swRemoteWindows: SwitchMaterial
    private lateinit var txtMaintenanceSummary: TextView

    private var bindingSilently = false

    private val carListener = object : TopwayCarState.Listener {
        override fun onDfmConfigChanged(config: TopwayCarState.DfmVehicleConfig) {
            applyEcuReadbackToSettings(config)
            renderControls()
        }

        override fun onTelemetryChanged(telemetry: TopwayCarState.VehicleTelemetryState) {
            renderMaintenance()
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = inflater.inflate(R.layout.fragment_vehicle_settings, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        settings = App.provide(requireContext()).settings

        view.findViewById<MaterialToolbar>(R.id.toolbar).setNavigationOnClickListener {
            findNavController().popBackStack()
        }

        txtSyncStatus = view.findViewById(R.id.txt_ecu_sync_status)
        btnFollowMeHome = view.findViewById(R.id.btn_follow_me_home)
        btnCeilingDelay = view.findViewById(R.id.btn_ceiling_delay)
        btnPowerSaving = view.findViewById(R.id.btn_power_saving)
        btnRemoteFeedback = view.findViewById(R.id.btn_remote_feedback)
        swSpeedLock = view.findViewById(R.id.sw_speed_lock)
        swAutoRelock = view.findViewById(R.id.sw_auto_relock)
        swDrivingLatch = view.findViewById(R.id.sw_driving_latch)
        swRemoteWindows = view.findViewById(R.id.sw_remote_windows)
        txtMaintenanceSummary = view.findViewById(R.id.txt_maintenance_summary)

        view.findViewById<MaterialButton>(R.id.btn_sync_ecu).setOnClickListener {
            if (TopwayCarState.isSupported) {
                TopwayCarState.queryDfmConfig()
                ToastUtils.showToast(requireContext(), getString(R.string.vehicle_settings_sync_requested), Toast.LENGTH_SHORT, force = true)
            } else {
                ToastUtils.showToast(requireContext(), getString(R.string.vehicle_telemetry_bus_unavailable), Toast.LENGTH_SHORT, force = true)
            }
        }

        setupSwitch(swSpeedLock, cmd = 0x80, sub = 0) { settings.dfmSpeedLock = it }
        setupSwitch(swAutoRelock, cmd = 0x80, sub = 1) { settings.dfmAutoRelock = it }
        setupSwitch(swDrivingLatch, cmd = 0x80, sub = 2) { settings.dfmDrivingLatch = it }
        setupSwitch(swRemoteWindows, cmd = 0x89, sub = 2) { settings.dfmRemoteWindowClose = it }

        btnFollowMeHome.setOnClickListener {
            val labels = arrayOf(
                getString(R.string.dfm_follow_me_home_off),
                getString(R.string.dfm_follow_me_home_30s),
                getString(R.string.dfm_follow_me_home_60s),
                getString(R.string.dfm_follow_me_home_90s),
            )
            showSingleChoice(R.string.dfm_follow_me_home, labels, settings.dfmFollowMeHome) { idx ->
                settings.dfmFollowMeHome = idx
                sendBcmSetting(0x80, 5, idx)
                renderControls()
            }
        }

        btnCeilingDelay.setOnClickListener {
            val labels = arrayOf(
                getString(R.string.dfm_ceiling_delay_0),
                getString(R.string.dfm_ceiling_delay_15),
                getString(R.string.dfm_ceiling_delay_30),
            )
            showSingleChoice(R.string.dfm_ceiling_light_delay, labels, settings.dfmCeilingLightDelay) { idx ->
                settings.dfmCeilingLightDelay = idx
                sendBcmSetting(0x80, 3, idx)
                renderControls()
            }
        }

        btnPowerSaving.setOnClickListener {
            val labels = arrayOf(
                getString(R.string.dfm_power_save_10),
                getString(R.string.dfm_power_save_20),
                getString(R.string.dfm_power_save_30),
            )
            showSingleChoice(R.string.dfm_power_saving_time, labels, settings.dfmPowerSavingTime) { idx ->
                settings.dfmPowerSavingTime = idx
                sendBcmSetting(0x80, 4, idx)
                renderControls()
            }
        }

        btnRemoteFeedback.setOnClickListener {
            val labels = arrayOf(
                getString(R.string.dfm_remote_feedback_lights),
                getString(R.string.dfm_remote_feedback_both),
            )
            showSingleChoice(R.string.dfm_remote_feedback, labels, settings.dfmRemoteLockFeedback) { idx ->
                settings.dfmRemoteLockFeedback = idx
                sendBcmSetting(0x89, 1, idx)
                renderControls()
            }
        }

        view.findViewById<MaterialButton>(R.id.btn_reset_oil).setOnClickListener {
            val odo = TopwayCarState.telemetryState.odometerKm
            if (odo != null) {
                settings.maintenanceOilLastKm = odo
                renderMaintenance()
                ToastUtils.showToast(requireContext(), getString(R.string.vehicle_settings_maintenance_updated), Toast.LENGTH_SHORT, force = true)
            } else {
                ToastUtils.showToast(requireContext(), getString(R.string.vehicle_settings_no_odometer), Toast.LENGTH_SHORT, force = true)
            }
        }

        view.findViewById<MaterialButton>(R.id.btn_reset_tires).setOnClickListener {
            val odo = TopwayCarState.telemetryState.odometerKm
            if (odo != null) {
                settings.maintenanceTireLastKm = odo
                renderMaintenance()
                ToastUtils.showToast(requireContext(), getString(R.string.vehicle_settings_maintenance_updated), Toast.LENGTH_SHORT, force = true)
            } else {
                ToastUtils.showToast(requireContext(), getString(R.string.vehicle_settings_no_odometer), Toast.LENGTH_SHORT, force = true)
            }
        }

        view.findViewById<MaterialButton>(R.id.btn_quick_climate).setOnClickListener {
            val modes = arrayOf(
                getString(R.string.vehicle_climate_rapid_cooling),
                getString(R.string.vehicle_climate_one_button_warm),
                getString(R.string.vehicle_climate_haze_pattern),
                getString(R.string.vehicle_climate_parking_mode),
                getString(R.string.vehicle_climate_care_baby),
                getString(R.string.vehicle_climate_smoking_mode),
                getString(R.string.vehicle_climate_rain_snow),
            )
            MaterialAlertDialogBuilder(requireContext(), R.style.DarkAlertDialog)
                .setTitle(R.string.vehicle_settings_quick_climate_header)
                .setItems(modes) { _, which ->
                    sendBcmSetting(0x8A, 1, which + 1)
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }

        renderControls()
    }

    override fun onStart() {
        super.onStart()
        TopwayCarState.registerListener(requireContext(), carListener)
        if (TopwayCarState.isSupported) {
            TopwayCarState.queryDfmConfig()
        }
        renderControls()
    }

    override fun onStop() {
        super.onStop()
        TopwayCarState.unregisterListener(carListener)
    }

    private fun setupSwitch(
        sw: SwitchMaterial,
        cmd: Int,
        sub: Int,
        persist: (Boolean) -> Unit,
    ) {
        sw.setOnCheckedChangeListener { _, checked ->
            if (bindingSilently) return@setOnCheckedChangeListener
            persist(checked)
            sendBcmSetting(cmd, sub, if (checked) 1 else 0)
        }
    }

    private fun sendBcmSetting(cmd: Int, sub: Int, value: Int) {
        if (!TopwayCarState.isSupported) {
            ToastUtils.showToast(requireContext(), getString(R.string.vehicle_telemetry_bus_unavailable), Toast.LENGTH_SHORT, force = true)
            return
        }
        TopwayCarState.writeDfmSetting(cmd, sub, value)
        TopwayCarState.queryDfmConfig()
    }

    private fun applyEcuReadbackToSettings(cfg: TopwayCarState.DfmVehicleConfig) {
        if (!cfg.syncedFromEcu) return
        cfg.speedLock?.let { settings.dfmSpeedLock = it }
        cfg.autoRelock?.let { settings.dfmAutoRelock = it }
        cfg.drivingLatch?.let { settings.dfmDrivingLatch = it }
        cfg.remoteLockFeedback?.let { settings.dfmRemoteLockFeedback = it }
        cfg.remoteWindowClose?.let { settings.dfmRemoteWindowClose = it }
        cfg.followMeHome?.let { if (it in 0..3) settings.dfmFollowMeHome = it }
        cfg.ceilingLightDelay?.let { if (it in 0..2) settings.dfmCeilingLightDelay = it }
        cfg.powerSavingTime?.let { if (it in 0..2) settings.dfmPowerSavingTime = it }
    }

    private fun renderControls() {
        if (!isAdded) return
        bindingSilently = true
        try {
            val cfg = TopwayCarState.dfmConfig
            txtSyncStatus.text = if (cfg.syncedFromEcu) {
                getString(R.string.vehicle_settings_synced_ecu)
            } else {
                getString(R.string.vehicle_settings_local_cache)
            }

            swSpeedLock.isChecked = settings.dfmSpeedLock
            swAutoRelock.isChecked = settings.dfmAutoRelock
            swDrivingLatch.isChecked = settings.dfmDrivingLatch
            swRemoteWindows.isChecked = settings.dfmRemoteWindowClose

            val fmh = listOf(
                getString(R.string.dfm_follow_me_home_off),
                getString(R.string.dfm_follow_me_home_30s),
                getString(R.string.dfm_follow_me_home_60s),
                getString(R.string.dfm_follow_me_home_90s),
            ).getOrElse(settings.dfmFollowMeHome) { "--" }
            btnFollowMeHome.text = "${getString(R.string.dfm_follow_me_home)}: $fmh"

            val ceil = listOf(
                getString(R.string.dfm_ceiling_delay_0),
                getString(R.string.dfm_ceiling_delay_15),
                getString(R.string.dfm_ceiling_delay_30),
            ).getOrElse(settings.dfmCeilingLightDelay) { "--" }
            btnCeilingDelay.text = "${getString(R.string.dfm_ceiling_light_delay)}: $ceil"

            val pwr = listOf(
                getString(R.string.dfm_power_save_10),
                getString(R.string.dfm_power_save_20),
                getString(R.string.dfm_power_save_30),
            ).getOrElse(settings.dfmPowerSavingTime) { "--" }
            btnPowerSaving.text = "${getString(R.string.dfm_power_saving_time)}: $pwr"

            val feed = if (settings.dfmRemoteLockFeedback == 1) {
                getString(R.string.dfm_remote_feedback_both)
            } else {
                getString(R.string.dfm_remote_feedback_lights)
            }
            btnRemoteFeedback.text = "${getString(R.string.dfm_remote_feedback)}: $feed"

            renderMaintenance()
        } finally {
            bindingSilently = false
        }
    }

    private fun renderMaintenance() {
        if (!isAdded) return
        val odo = TopwayCarState.telemetryState.odometerKm
        val oilRem = if (odo != null && settings.maintenanceOilLastKm >= 0f) {
            String.format(Locale.US, "%.0f km", (settings.maintenanceOilLastKm + settings.maintenanceOilIntervalKm) - odo)
        } else {
            "--"
        }
        val tireRem = if (odo != null && settings.maintenanceTireLastKm >= 0f) {
            String.format(Locale.US, "%.0f km", (settings.maintenanceTireLastKm + settings.maintenanceTireIntervalKm) - odo)
        } else {
            "--"
        }
        txtMaintenanceSummary.text = "Oil service remaining: $oilRem  |  Tire rotation remaining: $tireRem"
    }

    private fun showSingleChoice(
        titleRes: Int,
        options: Array<String>,
        current: Int,
        onSelected: (Int) -> Unit,
    ) {
        MaterialAlertDialogBuilder(requireContext(), R.style.DarkAlertDialog)
            .setTitle(titleRes)
            .setSingleChoiceItems(options, current.coerceIn(0, options.lastIndex)) { dialog, which ->
                dialog.dismiss()
                onSelected(which)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }
}
