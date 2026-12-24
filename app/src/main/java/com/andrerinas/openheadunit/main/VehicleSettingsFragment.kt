package com.andrerinas.openheadunit.main

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import java.util.concurrent.TimeUnit

/**
 * Bidirectional ECU/BCM vehicle configuration screen (Follow-Me-Home, ceiling delay, power saving,
 * door locks, remote windows, ADAS, ambient lighting, tailgate, maintenance reminders, and Quick Climate).
 */
class VehicleSettingsFragment : Fragment() {

    private lateinit var settings: Settings
    private lateinit var txtSyncStatus: TextView
    private lateinit var swEnableBcmControls: SwitchMaterial
    private lateinit var cardLightingBcm: View
    private lateinit var cardLocksBcm: View
    private lateinit var cardAdasBcm: View
    private lateinit var cardAmbientBcm: View
    private lateinit var cardTailgateBcm: View
    private lateinit var cardQuickClimate: View
    private lateinit var btnFollowMeHome: MaterialButton
    private lateinit var btnCeilingDelay: MaterialButton
    private lateinit var btnPowerSaving: MaterialButton
    private lateinit var btnRemoteFeedback: MaterialButton
    private lateinit var swSpeedLock: SwitchMaterial
    private lateinit var swAutoRelock: SwitchMaterial
    private lateinit var swDrivingLatch: SwitchMaterial
    private lateinit var swRemoteWindows: SwitchMaterial
    private lateinit var swAeb: SwitchMaterial
    private lateinit var swFcw: SwitchMaterial
    private lateinit var swBsm: SwitchMaterial
    private lateinit var swLka: SwitchMaterial
    private lateinit var swSteeringSideView: SwitchMaterial
    private lateinit var btnTpmsReset: MaterialButton
    private lateinit var swAmbientLight: SwitchMaterial
    private lateinit var btnAmbientColor: MaterialButton
    private lateinit var btnAmbientBrightness: MaterialButton
    private lateinit var btnMeterBrightness: MaterialButton
    private lateinit var swTailgateEnabled: SwitchMaterial
    private lateinit var swTailgateAutoLock: SwitchMaterial
    private lateinit var swTailgateKick: SwitchMaterial
    private lateinit var swMirrorsAutoFold: SwitchMaterial
    private lateinit var swRainCloseWindows: SwitchMaterial
    private lateinit var txtMaintenanceSummary: TextView

    private var bindingSilently = false
    private var captureDialogMessageView: TextView? = null

    private val carListener = object : TopwayCarState.Listener {
        override fun onDfmConfigChanged(config: TopwayCarState.DfmVehicleConfig) {
            applyEcuReadbackToSettings(config)
            renderControls()
            captureDialogMessageView?.text = TopwayCarState.formatBcmCaptureReport()
        }

        override fun onFaultsChanged(faults: TopwayCarState.VehicleFaultState) {
            captureDialogMessageView?.text = TopwayCarState.formatBcmCaptureReport()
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
        swEnableBcmControls = view.findViewById(R.id.sw_enable_bcm_controls)
        cardLightingBcm = view.findViewById(R.id.card_lighting_bcm)
        cardLocksBcm = view.findViewById(R.id.card_locks_bcm)
        cardAdasBcm = view.findViewById(R.id.card_adas_bcm)
        cardAmbientBcm = view.findViewById(R.id.card_ambient_bcm)
        cardTailgateBcm = view.findViewById(R.id.card_tailgate_bcm)
        cardQuickClimate = view.findViewById(R.id.card_quick_climate)
        btnFollowMeHome = view.findViewById(R.id.btn_follow_me_home)
        btnCeilingDelay = view.findViewById(R.id.btn_ceiling_delay)
        btnPowerSaving = view.findViewById(R.id.btn_power_saving)
        btnRemoteFeedback = view.findViewById(R.id.btn_remote_feedback)
        swSpeedLock = view.findViewById(R.id.sw_speed_lock)
        swAutoRelock = view.findViewById(R.id.sw_auto_relock)
        swDrivingLatch = view.findViewById(R.id.sw_driving_latch)
        swRemoteWindows = view.findViewById(R.id.sw_remote_windows)
        swAeb = view.findViewById(R.id.sw_aeb)
        swFcw = view.findViewById(R.id.sw_fcw)
        swBsm = view.findViewById(R.id.sw_bsm)
        swLka = view.findViewById(R.id.sw_lka)
        swSteeringSideView = view.findViewById(R.id.sw_steering_side_view)
        btnTpmsReset = view.findViewById(R.id.btn_tpms_reset)
        swAmbientLight = view.findViewById(R.id.sw_ambient_light)
        btnAmbientColor = view.findViewById(R.id.btn_ambient_color)
        btnAmbientBrightness = view.findViewById(R.id.btn_ambient_brightness)
        btnMeterBrightness = view.findViewById(R.id.btn_meter_brightness)
        swTailgateEnabled = view.findViewById(R.id.sw_tailgate_enabled)
        swTailgateAutoLock = view.findViewById(R.id.sw_tailgate_auto_lock)
        swTailgateKick = view.findViewById(R.id.sw_tailgate_kick)
        swMirrorsAutoFold = view.findViewById(R.id.sw_mirrors_auto_fold)
        swRainCloseWindows = view.findViewById(R.id.sw_rain_close_windows)
        txtMaintenanceSummary = view.findViewById(R.id.txt_maintenance_summary)

        swEnableBcmControls.setOnCheckedChangeListener { _, checked ->
            if (bindingSilently) return@setOnCheckedChangeListener
            settings.enableDfmVehicleSettings = checked
            settings.commit()
            renderControls()
        }

        view.findViewById<MaterialButton>(R.id.btn_sync_ecu).setOnClickListener {
            if (TopwayCarState.isSupported) {
                TopwayCarState.retryStart(requireContext())
                TopwayCarState.queryCurrentState()
                TopwayCarState.queryDfmConfig()
                renderControls()
                ToastUtils.showToast(requireContext(), getString(R.string.vehicle_settings_sync_requested), Toast.LENGTH_SHORT, force = true)
            } else {
                renderControls()
                ToastUtils.showToast(requireContext(), getString(R.string.vehicle_telemetry_bus_unavailable), Toast.LENGTH_SHORT, force = true)
            }
        }

        view.findViewById<MaterialButton>(R.id.btn_capture_bcm_snapshot).setOnClickListener {
            showCaptureBcmSnapshotDialog()
        }

        view.findViewById<MaterialButton>(R.id.btn_visible_features).setOnClickListener {
            showVisibleFeaturesDialog()
        }

        setupFeatureSwitch(swSpeedLock, "speed_lock") { settings.dfmSpeedLock = it }
        setupFeatureSwitch(swAutoRelock, "auto_relock") { settings.dfmAutoRelock = it }
        setupFeatureSwitch(swDrivingLatch, "driving_latch") { settings.dfmDrivingLatch = it }
        setupFeatureSwitch(swRemoteWindows, "remote_window_close") { settings.dfmRemoteWindowClose = it }

        setupFeatureSwitch(swAeb, "aeb") {}
        setupFeatureSwitch(swFcw, "fcw") {}
        setupFeatureSwitch(swBsm, "blind_spot_monitoring") {}
        setupFeatureSwitch(swLka, "lka") {}
        setupFeatureSwitch(swSteeringSideView, "steering_side_view") {}
        btnTpmsReset.setOnClickListener {
            if (TopwayCarState.isSupported) {
                val sent = TopwayCarState.resetTpms()
                val text = if (sent) R.string.vehicle_settings_tpms_reset_sent else R.string.vehicle_settings_write_refused
                ToastUtils.showToast(requireContext(), getString(text), Toast.LENGTH_SHORT, force = true)
            } else {
                ToastUtils.showToast(requireContext(), getString(R.string.vehicle_telemetry_bus_unavailable), Toast.LENGTH_SHORT, force = true)
            }
        }

        setupFeatureSwitch(swAmbientLight, "ambient_light_switch") {}
        btnAmbientColor.setOnClickListener {
            val colors = Array(8) { idx -> "Color ${idx + 1}" }
            showSingleChoice(R.string.vehicle_settings_ambient_color, colors, TopwayCarState.dfmConfig.ambientLightColor ?: 0) { idx ->
                sendBcmFeature("ambient_light_color", idx)
            }
        }
        btnAmbientBrightness.setOnClickListener {
            val levels = Array(8) { idx -> "${(idx + 1) * 12}%" }
            showSingleChoice(R.string.vehicle_settings_ambient_brightness, levels, TopwayCarState.dfmConfig.ambientLightBrightness ?: 0) { idx ->
                sendBcmFeature("ambient_light_brightness", idx)
            }
        }
        btnMeterBrightness.setOnClickListener {
            val levels = Array(5) { idx -> "${(idx + 1) * 20}%" }
            showSingleChoice(R.string.vehicle_settings_meter_brightness, levels, TopwayCarState.dfmConfig.meterBrightness ?: 0) { idx ->
                sendBcmFeature("meter_brightness", idx)
            }
        }

        setupFeatureSwitch(swTailgateEnabled, "electric_tailgate_switch") {}
        setupFeatureSwitch(swTailgateAutoLock, "electric_tailgate_auto_lock") {}
        setupFeatureSwitch(swTailgateKick, "electric_tailgate_kick") {}
        setupFeatureSwitch(swMirrorsAutoFold, "external_mirrors_auto_fold") {}
        setupFeatureSwitch(swRainCloseWindows, "rain_auto_close_window") {}

        btnFollowMeHome.setOnClickListener {
            val labels = arrayOf(
                getString(R.string.dfm_follow_me_home_off),
                getString(R.string.dfm_follow_me_home_30s),
                getString(R.string.dfm_follow_me_home_60s),
                getString(R.string.dfm_follow_me_home_90s),
            )
            showSingleChoice(R.string.dfm_follow_me_home, labels, settings.dfmFollowMeHome) { idx ->
                if (sendBcmFeature("follow_me_home", idx)) settings.dfmFollowMeHome = idx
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
                if (sendBcmFeature("ceiling_light_delay", idx)) settings.dfmCeilingLightDelay = idx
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
                if (sendBcmFeature("power_saving_time", idx)) settings.dfmPowerSavingTime = idx
                renderControls()
            }
        }

        btnRemoteFeedback.setOnClickListener {
            val labels = arrayOf(
                getString(R.string.dfm_remote_feedback_lights),
                getString(R.string.dfm_remote_feedback_both),
            )
            showSingleChoice(R.string.dfm_remote_feedback, labels, settings.dfmRemoteLockFeedback) { idx ->
                if (sendBcmFeature("remote_lock_feedback", idx)) settings.dfmRemoteLockFeedback = idx
                renderControls()
            }
        }

        view.findViewById<MaterialButton>(R.id.btn_reset_oil).setOnClickListener {
            val odo = TopwayCarState.telemetryState.odometerKm
            if (odo != null) {
                settings.maintenanceOilLastKm = odo
                settings.maintenanceOilLastDateMs = System.currentTimeMillis()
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
                settings.maintenanceTireLastDateMs = System.currentTimeMillis()
                renderMaintenance()
                ToastUtils.showToast(requireContext(), getString(R.string.vehicle_settings_maintenance_updated), Toast.LENGTH_SHORT, force = true)
            } else {
                ToastUtils.showToast(requireContext(), getString(R.string.vehicle_settings_no_odometer), Toast.LENGTH_SHORT, force = true)
            }
        }

        view.findViewById<MaterialButton>(R.id.btn_reset_general).setOnClickListener {
            val odo = TopwayCarState.telemetryState.odometerKm
            if (odo != null) {
                settings.maintenanceGeneralLastKm = odo
                settings.maintenanceGeneralLastDateMs = System.currentTimeMillis()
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
                    sendBcmFeature("quick_climate_$which", 1)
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

    private fun setupFeatureSwitch(
        sw: SwitchMaterial,
        featureKey: String,
        persist: (Boolean) -> Unit,
    ) {
        sw.setOnCheckedChangeListener { _, checked ->
            if (bindingSilently) return@setOnCheckedChangeListener
            if (sendBcmFeature(featureKey, if (checked) 1 else 0)) persist(checked) else renderControls()
        }
    }

    /** False when nothing was sent, and the user has been told so. */
    private fun sendBcmFeature(featureKey: String, value: Int): Boolean {
        if (!TopwayCarState.isSupported) {
            ToastUtils.showToast(requireContext(), getString(R.string.vehicle_telemetry_bus_unavailable), Toast.LENGTH_SHORT, force = true)
            return false
        }
        if (!TopwayCarState.writeDfmFeature(featureKey, value)) {
            ToastUtils.showToast(requireContext(), getString(R.string.vehicle_settings_write_refused), Toast.LENGTH_SHORT, force = true)
            return false
        }
        TopwayCarState.queryDfmConfig()
        return true
    }

    private fun showVisibleFeaturesDialog() {
        val labels = arrayOf(
            getString(R.string.vehicle_settings_vis_fmh),
            getString(R.string.vehicle_settings_vis_courtesy),
            getString(R.string.vehicle_settings_vis_locks),
            getString(R.string.vehicle_settings_vis_adas),
            getString(R.string.vehicle_settings_vis_ambient),
            getString(R.string.vehicle_settings_vis_tailgate),
            getString(R.string.vehicle_settings_vis_climate),
            getString(R.string.vehicle_settings_vis_tpms),
        )
        val checked = booleanArrayOf(
            settings.dfmVisFollowMeHome,
            settings.dfmVisCourtesyLights,
            settings.dfmVisLocksAndWindows,
            settings.dfmVisAdas,
            settings.dfmVisAmbientAndCluster,
            settings.dfmVisTailgate,
            settings.dfmVisQuickClimate,
            settings.dfmVisTpms,
        )
        MaterialAlertDialogBuilder(requireContext(), R.style.DarkAlertDialog)
            .setTitle(R.string.vehicle_settings_visible_features_title)
            .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                checked[which] = isChecked
            }
            .setPositiveButton(android.R.string.ok) { _, _ ->
                settings.dfmVisFollowMeHome = checked[0]
                settings.dfmVisCourtesyLights = checked[1]
                settings.dfmVisLocksAndWindows = checked[2]
                settings.dfmVisAdas = checked[3]
                settings.dfmVisAmbientAndCluster = checked[4]
                settings.dfmVisTailgate = checked[5]
                settings.dfmVisQuickClimate = checked[6]
                settings.dfmVisTpms = checked[7]
                settings.commit()
                renderControls()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showCaptureBcmSnapshotDialog() {
        if (TopwayCarState.isSupported) {
            TopwayCarState.retryStart(requireContext())
            TopwayCarState.queryCurrentState()
            TopwayCarState.queryDfmConfig()
        }
        val msgView = TextView(requireContext()).apply {
            val pad = (16 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
            textSize = 12f
            typeface = android.graphics.Typeface.MONOSPACE
            text = TopwayCarState.formatBcmCaptureReport()
        }
        captureDialogMessageView = msgView
        val scroll = android.widget.ScrollView(requireContext()).apply { addView(msgView) }
        MaterialAlertDialogBuilder(requireContext(), R.style.DarkAlertDialog)
            .setTitle(R.string.vehicle_settings_capture_dialog_title)
            .setView(scroll)
            .setPositiveButton(R.string.vehicle_settings_capture_copy) { _, _ ->
                val cm = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("BCM Snapshot", msgView.text))
                ToastUtils.showToast(requireContext(), getString(R.string.vehicle_settings_capture_copied), Toast.LENGTH_SHORT, force = true)
            }
            .setNeutralButton(R.string.vehicle_settings_sync_ecu) { _, _ ->
                if (TopwayCarState.isSupported) {
                    TopwayCarState.queryDfmConfig()
                }
            }
            .setNegativeButton(R.string.close, null)
            .setOnDismissListener { captureDialogMessageView = null }
            .show()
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
            val bcmVisible = settings.enableDfmVehicleSettings
            swEnableBcmControls.isChecked = bcmVisible

            val showFmh = bcmVisible && settings.dfmVisFollowMeHome
            val showCourtesy = bcmVisible && settings.dfmVisCourtesyLights
            btnFollowMeHome.visibility = if (showFmh) View.VISIBLE else View.GONE
            btnCeilingDelay.visibility = if (showCourtesy) View.VISIBLE else View.GONE
            btnPowerSaving.visibility = if (showCourtesy) View.VISIBLE else View.GONE
            cardLightingBcm.visibility = if (showFmh || showCourtesy) View.VISIBLE else View.GONE

            cardLocksBcm.visibility = if (bcmVisible && settings.dfmVisLocksAndWindows) View.VISIBLE else View.GONE
            cardAdasBcm.visibility = if (bcmVisible && (settings.dfmVisAdas || settings.dfmVisTpms)) View.VISIBLE else View.GONE
            val showAdasSwitches = bcmVisible && settings.dfmVisAdas
            swAeb.visibility = if (showAdasSwitches) View.VISIBLE else View.GONE
            swFcw.visibility = if (showAdasSwitches) View.VISIBLE else View.GONE
            swBsm.visibility = if (showAdasSwitches) View.VISIBLE else View.GONE
            swLka.visibility = if (showAdasSwitches) View.VISIBLE else View.GONE
            swSteeringSideView.visibility = if (showAdasSwitches) View.VISIBLE else View.GONE
            btnTpmsReset.visibility = if (bcmVisible && settings.dfmVisTpms) View.VISIBLE else View.GONE

            cardAmbientBcm.visibility = if (bcmVisible && settings.dfmVisAmbientAndCluster) View.VISIBLE else View.GONE
            cardTailgateBcm.visibility = if (bcmVisible && settings.dfmVisTailgate) View.VISIBLE else View.GONE
            cardQuickClimate.visibility = if (bcmVisible && settings.dfmVisQuickClimate) View.VISIBLE else View.GONE

            val cfg = TopwayCarState.dfmConfig
            val baseStatus = if (cfg.syncedFromEcu) {
                getString(R.string.vehicle_settings_synced_ecu)
            } else {
                getString(R.string.vehicle_settings_local_cache)
            }
            val faultSummary = if (TopwayCarState.faultState.hasFaults) {
                "\nFaults (0x41): ${TopwayCarState.faultState.activeBitCount} active bit(s)"
            } else {
                ""
            }
            txtSyncStatus.text = "$baseStatus\n${TopwayCarState.diagnosticSummary()}$faultSummary"

            swSpeedLock.isChecked = settings.dfmSpeedLock
            swAutoRelock.isChecked = settings.dfmAutoRelock
            swDrivingLatch.isChecked = settings.dfmDrivingLatch
            swRemoteWindows.isChecked = settings.dfmRemoteWindowClose

            swAeb.isChecked = cfg.aebEnabled ?: false
            swFcw.isChecked = cfg.fcwEnabled ?: false
            swBsm.isChecked = cfg.blindSpotMonitoring ?: false
            swLka.isChecked = cfg.lkaEnabled ?: false
            swSteeringSideView.isChecked = cfg.steeringSideView ?: false

            swAmbientLight.isChecked = cfg.ambientLightEnabled ?: false
            btnAmbientColor.text = "${getString(R.string.vehicle_settings_ambient_color)}: ${cfg.ambientLightColor?.plus(1) ?: "--"}"
            btnAmbientBrightness.text = "${getString(R.string.vehicle_settings_ambient_brightness)}: ${cfg.ambientLightBrightness?.let { "${(it + 1) * 12}%" } ?: "--"}"
            btnMeterBrightness.text = "${getString(R.string.vehicle_settings_meter_brightness)}: ${cfg.meterBrightness?.let { "${(it + 1) * 20}%" } ?: "--"}"

            swTailgateEnabled.isChecked = cfg.electricTailgateEnabled ?: false
            swTailgateAutoLock.isChecked = cfg.electricTailgateAutoLock ?: false
            swTailgateKick.isChecked = cfg.electricTailgateKick ?: false
            swMirrorsAutoFold.isChecked = cfg.externalMirrorsAutoFold ?: false
            swRainCloseWindows.isChecked = cfg.rainAutoCloseWindow ?: false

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
        val nowMs = System.currentTimeMillis()
        fun formatRem(lastKm: Float, intervalKm: Int, lastDateMs: Long): String {
            val kmStr = if (odo != null && lastKm >= 0f) {
                String.format(Locale.US, "%.0f km", (lastKm + intervalKm) - odo)
            } else {
                "--"
            }
            val dayStr = if (lastDateMs > 0L) {
                val elapsedDays = TimeUnit.MILLISECONDS.toDays((nowMs - lastDateMs).coerceAtLeast(0L))
                "${settings.maintenanceIntervalDays - elapsedDays}d"
            } else {
                "--"
            }
            return "$kmStr ($dayStr)"
        }
        val oilRem = formatRem(settings.maintenanceOilLastKm, settings.maintenanceOilIntervalKm, settings.maintenanceOilLastDateMs)
        val tireRem = formatRem(settings.maintenanceTireLastKm, settings.maintenanceTireIntervalKm, settings.maintenanceTireLastDateMs)
        val genRem = formatRem(settings.maintenanceGeneralLastKm, settings.maintenanceGeneralIntervalKm, settings.maintenanceGeneralLastDateMs)
        txtMaintenanceSummary.text = "Oil: $oilRem  |  Tires: $tireRem  |  General: $genRem"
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
