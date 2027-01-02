package com.andrerinas.openheadunit.utils

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.Message
import androidx.core.content.ContextCompat
import java.io.File
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Process-wide monitor for Topway / XYAUTO (`t3_p1`, T3L/T8/TS9/TS10) MCU illumination (`0x0204`)
 * and backlight (`0x0102`) state via `/dev/tw` (`android.tw.john.TWUtil`) and `TWService` broadcasts.
 *
 * On Topway head units:
 * - `Settings.System.car_mode` does not exist; headlight (ILL+) state is delivered via `/dev/tw`
 *   messages `0x0204` (`arg1`: `0` = day, `1` = night) and `0x0102` (`arg1`: `0` = day, `1` = night),
 *   as well as system broadcasts `com.zjinnova.zlink.action.OUT_DARK_START` / `OUT_DARK_STOP`.
 * - `Settings.System.SCREEN_BRIGHTNESS` is permanently stuck at `255`; actual screen backlight is
 *   controlled by the MCU on a `0..10` scale and reported in `0x0102` (`arg2 & 0xFF` = day level,
 *   `(arg2 ushr 8) & 0xFF` = night level).
 */
object TopwayCarState {

    const val TWUTIL_CLASS = "android.tw.john.TWUtil"
    const val HANDLER_TAG = "OpenHeadunitCarState"

    /** `/dev/tw` message: Backlight state (`arg1`: 0=day, 1=night; `arg2`: low byte=day, high byte=night). */
    const val WHAT_BACKLIGHT = 0x0102

    /** `/dev/tw` message: CANbox model/protocol handshake (`0x010A`, e.g. `...-S560` / `...-360` / `...-X5`). */
    const val WHAT_CANBOX_MODEL = 0x010A

    /** `/dev/tw` message: CANbox query sequence end / commit (`0x010B`). */
    const val WHAT_CANBOX_END = 0x010B

    /** `/dev/tw` auxiliary IDs opened by OEM `com.tw.car.a.ad()`. */
    const val WHAT_AUX_201 = 0x0201
    const val WHAT_AUX_301 = 0x0301
    const val WHAT_AUX_508 = 0x0508
    const val WHAT_AUX_20B = 0x020B
    const val WHAT_AUX_9F1C = 0x9F1C

    /** `/dev/tw` message: Headlight ILL+ state (`arg1`: 0=day, 1=night). */
    const val WHAT_HEADLIGHT = 0x0204

    /** `/dev/tw` message: CANbox pass-through frame (`arg1` = CAN data type, `obj` = `ByteArray`). */
    const val WHAT_CANBUS = 0x0501

    /** Raise (`02:Raise / FF:Dongfeng`) HVAC / climate control / glass heater frame ID (`0x21`). */
    const val CAN_CMD_HVAC = 0x21

    /** Raise (`02:Raise / FF:Dongfeng`) door status frame ID (`0x24`). */
    const val CAN_CMD_DOORS = 0x24

    /** Raise (`02:Raise / FF:Dongfeng`) vehicle body & lighting telemetry frame ID (`0x7D`). */
    const val CAN_CMD_DFM_VEHICLE_INFO = 0x7D

    /** Sub-frames of [CAN_CMD_DFM_VEHICLE_INFO] read in more than one place; see [parseDfmTelemetry]. */
    /**
     * The CAN standard 0.05625 km/h step, shifted left by 3. Over 17 km on a T5 L with the X5 box it
     * matched the odometer on every kilometre, where the 1/100 of the stock app read 42 % high.
     */
    internal const val DFM_SPEED_KMH_PER_BIT = 0.05625f / 8f

    private const val DFM_SUB_LIGHTS = 0x01
    private const val DFM_SUB_STATUS = 0x06
    private const val DFM_SUB_DOORS_X5 = 0x05
    private const val DFM_SKYLIGHT_CLOSED = 1

    /** Raise (`02:Raise / FF:Dongfeng`) vehicle fault/failure diagnostic frame ID (`0x41`). */
    const val CAN_CMD_DFM_FAULT = 0x41

    /** Raise (`02:Raise / FF:Dongfeng`) BCM configuration readback frames (`0x27`, `0x29`, `0x40`). */
    const val CAN_CMD_DFM_CONFIG_27 = 0x27
    const val CAN_CMD_DFM_CONFIG_29 = 0x29
    const val CAN_CMD_DFM_CONFIG_40 = 0x40

    /** Raise CANbox query command ID (`0x90`). */
    const val CAN_CMD_QUERY = 0x90

    /** Query parameter written to `/dev/tw` to request current state from the MCU/driver. */
    const val QUERY_STATE_ARG = 0xFF

    /** Topway MCU analog radio audio ducking (`arg1`: 1=duck FM radio for navigation/speech, 0=restore FM volume). */
    const val WHAT_FM_DUCKING = 0x0308

    /** Topway MCU hardware master volume command (`arg1`: 1, `arg2`: volume level 0..40). */
    const val WHAT_MCU_VOLUME = 0x0203

    /** Topway MCU master clock synchronization command (`arg1` = time, `arg2` = date). */
    const val WHAT_CLOCK_SYNC = 0x0107

    const val ACTION_OUT_DARK_START = "com.zjinnova.zlink.action.OUT_DARK_START"
    const val ACTION_OUT_DARK_STOP = "com.zjinnova.zlink.action.OUT_DARK_STOP"
    const val ACTION_ACC_ON = "xy.android.acc.on"
    const val ACTION_ACC_OFF = "xy.android.acc.off"

    data class ExteriorLightsState(
        val widthLights: Boolean = false,
        val lowBeam: Boolean = false,
        val highBeam: Boolean = false,
        val leftTurnSignal: Boolean = false,
        val rightTurnSignal: Boolean = false,
        val frontFog: Boolean = false,
        val rearFog: Boolean = false,
    )

    data class DoorLocksState(
        val frontLeftLocked: Boolean? = null,
        val frontRightLocked: Boolean? = null,
        val rearLeftLocked: Boolean? = null,
        val rearRightLocked: Boolean? = null,
    )

    data class WheelPulsesState(
        val perTurn: Int = 0,
        val frontLeft: Int = 0,
        val frontRight: Int = 0,
        val rearLeft: Int = 0,
        val rearRight: Int = 0,
    )

    data class VehicleFaultState(
        val rawPayload: ByteArray = ByteArray(0),
        val activeBitCount: Int = 0,
        val updatedAtMs: Long = 0L,
    ) {
        val hasFaults: Boolean get() = activeBitCount > 0

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is VehicleFaultState) return false
            return activeBitCount == other.activeBitCount &&
                rawPayload.contentEquals(other.rawPayload)
        }

        override fun hashCode(): Int = 31 * rawPayload.contentHashCode() + activeBitCount
    }

    enum class DfmProtocolVariant {
        /** Standard Dongfeng (`Dfjy17RZCActivity`): writes via `0x80` / `0x87` / `0x89`. */
        DFJY17,
        /** Fengon (`Dffg360RZCActivity` / `DffgS560RZCActivity` / `Dffg_X5_RZCActivity`): writes via `0x97`, not supported here. */
        DFFG_97,
    }

    data class DfmWriteCommand(
        val cmd: Int,
        /** Null for the commands whose payload is the value alone. */
        val sub: Int?,
        val value: Int,
    ) {
        val payload: ByteArray
            get() = if (sub == null) byteArrayOf(value.toByte()) else byteArrayOf(sub.toByte(), value.toByte())
    }

    data class DfmVehicleConfig(
        // --- 0x40 block ---
        val ceilingLightDelay: Int? = null,
        val powerSavingTime: Int? = null,
        val speedLock: Boolean? = null,
        val autoRelock: Boolean? = null,
        val remoteLockFeedback: Int? = null,
        val remoteWindowClose: Boolean? = null,
        val externalMirrorsAutoFold: Boolean? = null,
        // --- 0x29 block ---
        val followMeHome: Int? = null,
        val drivingLatch: Boolean? = null,
        val aebEnabled: Boolean? = null,
        val fcwEnabled: Boolean? = null,
        val steepSlopeDescent: Boolean? = null,
        val blindSpotMonitoring: Boolean? = null,
        val rainAutoCloseWindow: Boolean? = null,
        val autoLockLeavingCar: Boolean? = null,
        val pmPurification: Boolean? = null,
        val voiceControlSunroof: Boolean? = null,
        val sideViewImageAssist: Int? = null,
        val meterBrightness: Int? = null,
        val ambientLightEnabled: Boolean? = null,
        val ambientLightColor: Int? = null,
        val ambientLightBrightness: Int? = null,
        val electricTailgateEnabled: Boolean? = null,
        val electricTailgateAutoLock: Boolean? = null,
        val electricTailgateKick: Boolean? = null,
        val electricTailgateDelay: Int? = null,
        val preCollisionLevel: Int? = null,
        val autoMirrorFolding: Boolean? = null,
        val welcomeLights: Boolean? = null,
        val lkaEnabled: Boolean? = null,
        val assistMode: Int? = null,
        val tsrEnabled: Boolean? = null,
        val drivingModeMemory: Boolean? = null,
        // --- 0x27 block ---
        val steeringSideView: Boolean? = null,
        val psaBlindZoneDetect: Boolean? = null,
        // --- Sync & raw capture metadata ---
        val syncedFromEcu: Boolean = false,
        val lastSyncMs: Long = 0L,
        val raw27Hex: String? = null,
        val raw29Hex: String? = null,
        val raw40Hex: String? = null,
        val last27Ms: Long = 0L,
        val last29Ms: Long = 0L,
        val last40Ms: Long = 0L,
    )

    data class CanFrameRecord(
        val timestampMs: Long,
        val what: Int,
        val arg1: Int,
        val arg2: Int,
        val payloadHex: String,
    )

    data class VehicleTelemetryState(
        val speedKmh: Float? = null,
        val avgSpeedKmh: Float? = null,
        val rpm: Int? = null,
        val handbrakeEngaged: Boolean? = null,
        val reverseGear: Boolean? = null,
        val accOn: Boolean? = null,
        val rangeKm: Int? = null,
        val odometerKm: Float? = null,
        val exteriorTempC: Int? = null,
        val coolantTempC: Int? = null,
        val oilTempC: Int? = null,
        val batteryVoltage: Float? = null,
        val instantFuelL100km: Float? = null,
        val avgFuelL100km: Float? = null,
        val driverSeatBeltFastened: Boolean? = null,
        val passengerSeatBeltFastened: Boolean? = null,
        val tripAKm: Float? = null,
        val tripBKm: Float? = null,
        val vin: String? = null,
        val exteriorLights: ExteriorLightsState? = null,
        val skylightOpen: Boolean? = null,
        val doorLocks: DoorLocksState? = null,
        val wiperLevel: Int? = null,
        val wheelPulses: WheelPulsesState? = null,
    ) {
        /** Speed in `m/s * 1000` (`speed_e3` in Android Auto `Sensors.SpeedData`). */
        val speedMetersPerSecE3: Int?
            get() = speedKmh?.let { ((it / 3.6f) * 1000f).toInt().coerceAtLeast(0) }

        /** Instant fuel economy converted to km/L (Chilean standard). */
        val instantKmPerLiter: Float?
            get() = instantFuelL100km?.let { if (it > 0.05f) 100.0f / it else null }

        /** Average fuel economy converted to km/L (Chilean standard). */
        val avgKmPerLiter: Float?
            get() = avgFuelL100km?.let { if (it > 0.05f) 100.0f / it else null }
    }

    data class DoorState(
        val frontLeftOpen: Boolean = false,
        val frontRightOpen: Boolean = false,
        val rearLeftOpen: Boolean = false,
        val rearRightOpen: Boolean = false,
        val trunkOpen: Boolean = false,
        val hoodOpen: Boolean = false,
    ) {
        val anyOpen: Boolean
            get() = frontLeftOpen || frontRightOpen || rearLeftOpen || rearRightOpen || trunkOpen || hoodOpen
    }

    data class ClimateState(
        val powerOn: Boolean = false,
        val acOn: Boolean = false,
        val innerLoop: Boolean = true,
        val autoMode: Boolean = false,
        val dualMode: Boolean = false,
        val frontDefrostMax: Boolean = false,
        val rearHeater: Boolean = false,
        val windUpward: Boolean = false,
        val windParallel: Boolean = false,
        val windDownward: Boolean = false,
        val fanSpeed: Int = 0,
        val leftTempText: String? = null,
        val rightTempText: String? = null,
        val popupRequested: Boolean = false,
        val exteriorTempC: Int? = null,
    ) {
        fun hasSameHvacSettings(other: ClimateState): Boolean =
            powerOn == other.powerOn &&
                acOn == other.acOn &&
                innerLoop == other.innerLoop &&
                autoMode == other.autoMode &&
                dualMode == other.dualMode &&
                frontDefrostMax == other.frontDefrostMax &&
                rearHeater == other.rearHeater &&
                windUpward == other.windUpward &&
                windParallel == other.windParallel &&
                windDownward == other.windDownward &&
                fanSpeed == other.fanSpeed &&
                leftTempText == other.leftTempText &&
                rightTempText == other.rightTempText
    }

    interface Listener {
        fun onHeadlightChanged(isNight: Boolean) {}
        fun onBrightnessChanged(brightness0To255: Int) {}
        fun onTelemetryChanged(telemetry: VehicleTelemetryState) {}
        fun onAccChanged(accOn: Boolean) {}
        fun onDoorsChanged(doors: DoorState) {}
        fun onClimateChanged(climate: ClimateState) {}
        fun onFaultsChanged(faults: VehicleFaultState) {}
        fun onDfmConfigChanged(config: DfmVehicleConfig) {}
        fun onCanFrameSniffed(record: CanFrameRecord) {}
    }

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private val listeners = CopyOnWriteArraySet<Listener>()

    private var twUtil: Any? = null
    private var twHandler: Handler? = null
    private var broadcastRegistered = false

    private val freshness = TopwayTelemetryFreshness()
    private var expiryScheduled = false

    /** Sees every CANbus frame (uptime, command, payload) on the main thread. */
    @Volatile
    internal var frameTap: ((uptimeMs: Long, arg1: Int, payload: ByteArray) -> Unit)? = null

    /** Not the wall clock: a unit without a battery-backed clock jumps years when it syncs. */
    internal fun monotonicMs(): Long = System.nanoTime() / 1_000_000L

    /** Drops the readings whose frame stopped coming. Runs on the main thread, like the frames. */
    internal fun expireStaleTelemetry(uptimeMs: Long = monotonicMs()) {
        val expired = freshness.expire(telemetryState, uptimeMs)
        if (expired != telemetryState) {
            AppLog.i("TopwayCarState: vehicle readings expired, their frames stopped")
            updateTelemetryAndAcc(expired, forceAccDispatch = false)
        }
    }

    /**
     * The `X5` box always says handbrake on and belts off, and sends nothing when they change
     * (T5 L captured 2026-12-24). Passed on, the phone would think the car is parked for good.
     */
    private fun withoutUnreported(reading: VehicleTelemetryState): VehicleTelemetryState =
        if (boxCode(canboxModelString) != "X5") reading
        else reading.copy(handbrakeEngaged = null, driverSeatBeltFastened = null, passengerSeatBeltFastened = null)

    private fun scheduleExpiry() {
        val handler = twHandler ?: return
        if (expiryScheduled) return
        expiryScheduled = true
        handler.postDelayed({
            expiryScheduled = false
            expireStaleTelemetry()
            if (freshness.isTracking) scheduleExpiry()
        }, EXPIRY_CHECK_MS)
    }

    private const val EXPIRY_CHECK_MS = 1_000L

    /** Maximum time window (ms) for a brief OFF->ON transition when rotating stalk from `Auto` through `Off` to `bajas`. */
    const val STALK_QUICK_OFF_ON_WINDOW_MS = 2500L

    /** Highway/road speed threshold (km/h) for distinguishing daytime highway driving from underground parking. */
    const val HIGHWAY_SPEED_THRESHOLD_KMH = 50.0f

    /** Maximum duration (ms) of a daytime tunnel at highway speed before continuous lights are treated as manual highway lights (3 min). */
    const val DAYTIME_TUNNEL_MAX_DURATION_MS = 180_000L

    @Volatile
    var headlightNight: Boolean? = null
        private set

    /**
     * `true` when the current headlight-ON session was initiated manually on the stalk
     * (`Auto -> Off -> posición -> bajas`, passing through position-only `0x80` or a quick `<2.5s`
     * `Auto -> Off -> bajas` toggle) or has remained continuously ON for `>= 3 minutes` at highway
     * speed (`>= 50 km/h`).
     */
    @Volatile
    var isManualHeadlightOn: Boolean = false
        private set

    private var lastStalkLightsOn: Boolean = false
    private var lightsFrameSeen = false
    private var lastLightsOffTimestampMs: Long = 0L
    private var highwayContinuousLightStartMs: Long = 0L

    @Volatile
    var dayRawLevel: Int = -1
        private set

    @Volatile
    var nightRawLevel: Int = -1
        private set

    @Volatile
    var brightness0To255: Int = -1
        private set

    @Volatile
    var telemetryState: VehicleTelemetryState = VehicleTelemetryState()
        private set

    @Volatile
    var doorState: DoorState = DoorState()
        private set

    @Volatile
    var climateState: ClimateState? = null
        private set

    @Volatile
    var faultState: VehicleFaultState = VehicleFaultState()
        private set

    @Volatile
    var dfmConfig: DfmVehicleConfig = DfmVehicleConfig()
        private set

    @Volatile
    var snifferEnabled: Boolean = false
        private set

    private const val MAX_SNIFFER_FRAMES = 200
    private val snifferBuffer = ArrayDeque<CanFrameRecord>(MAX_SNIFFER_FRAMES)

    @Volatile var devTwExists: Boolean = false
        private set

    @Volatile var twOpenResult: Int? = null
        private set

    @Volatile var lastTwError: String? = null
        private set

    @Volatile var totalCanFramesReceived: Int = 0
        private set

    @Volatile var lastCanFrameMs: Long = 0L
        private set

    @Volatile var lastCanArg1: Int = -1
        private set

    @Volatile var lastCanPayloadHex: String? = null
        private set

    @Volatile var canboxModelString: String? = null
        private set

    @Volatile var dfmProtocolVariant: DfmProtocolVariant = DfmProtocolVariant.DFJY17
        private set

    @Volatile var lastCanQueryMs: Long = 0L
        private set

    val isSupported: Boolean by lazy {
        devTwExists = runCatching { File("/dev/tw").exists() }.getOrDefault(false)
        runCatching {
            Class.forName(TWUTIL_CLASS)
            true
        }.getOrDefault(false)
    }

    fun diagnosticSummary(): String {
        val twState = when {
            !isSupported -> "TWUtil class not found"
            twUtil != null -> "TWUtil active"
            twOpenResult != null -> "TWUtil.open=${twOpenResult}"
            lastTwError != null -> "Error: $lastTwError"
            else -> "TWUtil not started"
        }
        val frameInfo = if (totalCanFramesReceived > 0 && lastCanArg1 >= 0) {
            " | CAN frames=$totalCanFramesReceived (last=0x%02X)".format(lastCanArg1)
        } else {
            " | CAN frames=0"
        }
        val protoInfo = " | Proto=${dfmProtocolVariant.name}" +
            (canboxModelString?.let { " ($it)" } ?: "")
        return "$twState (/dev/tw=$devTwExists)$frameInfo$protoInfo"
    }

    /**
     * Detects the Dongfeng/Fengon CANbox protocol variant from the `0x010A` model string
     * (`split("-")[5]` == `"360"`, `"S560"`, or `"X5"` -> `DFFG_97`, else `DFJY17`),
     * matching `com.tw.car.o.handleMessage`.
     */
    fun detectProtocolVariant(modelString: String?): DfmProtocolVariant {
        return when (boxCode(modelString)) {
            "360", "S560", "X5" -> DfmProtocolVariant.DFFG_97
            else -> DfmProtocolVariant.DFJY17
        }
    }

    private fun boxCode(modelString: String?): String? = modelString?.split("-")?.getOrNull(5)?.trim()

    /** Sub-ids of command `0x80`, from the table `Dfjy17RZCActivity` fills in `bc(String, int[])`. */
    private val DFM_WRITES_80 = mapOf(
        "ceiling_light_delay" to 0x00,
        "power_saving_time" to 0x01,
        "speed_lock" to 0x02,
        "auto_relock" to 0x03,
        "remote_lock_feedback" to 0x04,
        "remote_window_close" to 0x05,
        "external_mirrors_auto_fold" to 0x06,
    )

    /** Sub-ids of command `0x89`, from the same table. */
    private val DFM_WRITES_89 = mapOf(
        "follow_me_home" to 0x01,
        "driving_latch" to 0x02,
        "aeb" to 0x03,
        "fcw" to 0x04,
        "steep_slope_descent" to 0x05,
        "blind_spot_monitoring" to 0x06,
        "rain_auto_close_window" to 0x07,
        "auto_lock_leaving_car" to 0x08,
        "tpms_reset" to 0x0C,
        "quick_climate_0" to 0x10,
        "quick_climate_1" to 0x11,
        "quick_climate_2" to 0x12,
        "quick_climate_3" to 0x13,
        "quick_climate_4" to 0x14,
        "quick_climate_5" to 0x15,
        "quick_climate_6" to 0x16,
        "meter_brightness" to 0x17,
        "ambient_light_switch" to 0x18,
        "ambient_light_color" to 0x19,
        "ambient_light_brightness" to 0x1A,
        "electric_tailgate_switch" to 0x1B,
        "electric_tailgate_auto_lock" to 0x1C,
        "electric_tailgate_kick" to 0x1D,
        "electric_tailgate_delay" to 0x1E,
        "pre_collision_level" to 0x1F,
        "auto_mirror_folding" to 0x20,
        "welcome_lights" to 0x22,
        "lka" to 0x27,
        "assist_mode" to 0x28,
        "tsr" to 0x29,
        "driving_mode_memory" to 0x2A,
    )

    /**
     * The stock app's write for a BCM setting, or null when there is none. The caller must not write then.
     * The Fengon box ([DfmProtocolVariant.DFFG_97]) takes `0x97` with sub-ids of its own (energy recovery,
     * HUD, charge level), so nothing of this table may go to it.
     */
    fun resolveDfmWriteCommand(
        featureKey: String,
        value: Int,
        variant: DfmProtocolVariant = dfmProtocolVariant,
        config: DfmVehicleConfig = dfmConfig,
    ): DfmWriteCommand? {
        if (variant != DfmProtocolVariant.DFJY17) return null
        if (featureKey == "steering_side_view") {
            // One byte for two settings, so the other one goes back as it was read.
            val blindZone = config.psaBlindZoneDetect ?: return null
            return DfmWriteCommand(0x87, null, (value and 1 shl 1) or (if (blindZone) 1 else 0))
        }
        DFM_WRITES_80[featureKey]?.let { return DfmWriteCommand(0x80, it, value) }
        return DFM_WRITES_89[featureKey]?.let { DfmWriteCommand(0x89, it, value) }
    }

    /**
     * Formats a human-readable snapshot of the current BCM readback blocks (`0x27`, `0x29`, `0x40`, `0x41`)
     * with raw hex payloads and decoded values for diagnostics and sharing.
     */
    fun formatBcmCaptureReport(cfg: DfmVehicleConfig = dfmConfig, faults: VehicleFaultState = faultState): String {
        val hex41 = if (faults.rawPayload.isNotEmpty()) {
            faults.rawPayload.joinToString(" ") { "%02X".format(it) }
        } else {
            "--"
        }
        return buildString {
            appendLine("=== BCM / Follow-Me-Home Capture ===")
            appendLine("Bus: ${diagnosticSummary()}")
            appendLine("0x27 (SideView/PSA BSM): ${cfg.raw27Hex ?: "No response"}")
            appendLine("0x29 (FMH/ADAS/Ambient/Tailgate): ${cfg.raw29Hex ?: "No response"}")
            appendLine("0x40 (Courtesy/Locks/Mirrors): ${cfg.raw40Hex ?: "No response"}")
            appendLine("0x41 (Faults): $hex41 (activeBits=${faults.activeBitCount})")
            appendLine("--- Decoded ---")
            appendLine("Follow Me Home (0x29 b0[7:6]): ${cfg.followMeHome ?: "--"}")
            appendLine("Ceiling Delay (0x40 b0[7:6]): ${cfg.ceilingLightDelay ?: "--"} | Power Save (0x40 b0[5:4]): ${cfg.powerSavingTime ?: "--"}")
            appendLine("SpeedLock=${cfg.speedLock ?: "--"} AutoRelock=${cfg.autoRelock ?: "--"} DrivingLatch=${cfg.drivingLatch ?: "--"}")
            appendLine("RemoteWin=${cfg.remoteWindowClose ?: "--"} RemoteFeed=${cfg.remoteLockFeedback ?: "--"} MirrorsAutoFold=${cfg.externalMirrorsAutoFold ?: "--"}")
            appendLine("AEB=${cfg.aebEnabled ?: "--"} FCW=${cfg.fcwEnabled ?: "--"} BSM=${cfg.blindSpotMonitoring ?: "--"} LKA=${cfg.lkaEnabled ?: "--"}")
            appendLine("Ambient=${cfg.ambientLightEnabled ?: "--"} Color=${cfg.ambientLightColor ?: "--"} Bright=${cfg.ambientLightBrightness ?: "--"}")
            appendLine("Tailgate=${cfg.electricTailgateEnabled ?: "--"} Delay=${cfg.electricTailgateDelay ?: "--"}")
        }
    }

    /**
     * Resolves the effective night mode for `CAR_SIGNAL` (and Topway light detection):
     * - Returns `null` if no Topway headlight state has been received yet.
     * - Returns `false` (Day Mode) when vehicle lights are OFF.
     * - Returns `true` (Night Mode) when it is astronomically night (between sunset and sunrise)
     *   and vehicle lights are ON (whether in `Auto` or `Manual`).
     * - During daytime (`!isAstronomicalNight`), returns `true` (Night Mode) ONLY when the lights
     *   were turned on automatically by the vehicle's ambient light sensor (`!isManualHeadlightOn`,
     *   e.g. entering a tunnel or underground parking), and returns `false` (Day Mode) when the
     *   driver turned on the lights manually (`Auto -> Off -> posición -> bajas` or continuous
     *   daytime highway driving).
     */
    fun resolveEffectiveCarSignalNight(isAstronomicalNight: Boolean): Boolean? {
        val rawNight = headlightNight ?: return null
        if (!rawNight) return false
        if (isAstronomicalNight) return true
        return !isManualHeadlightOn
    }

    /**
     * Parses `isNight` from a `/dev/tw` message `what` and `arg1`.
     * Returns `true` when headlights are ON, `false` when OFF, or `null` if the message/argument
     * does not carry a binary headlight state (e.g. `0x0204` with `arg1 == 3`).
     */
    fun parseHeadlightNight(what: Int, arg1: Int): Boolean? {
        if (what != WHAT_HEADLIGHT && what != WHAT_BACKLIGHT) return null
        return when (arg1) {
            0 -> false
            1 -> true
            else -> null
        }
    }

    /**
     * Parses `isNight` from a Dongfeng / Forthing T5L Raise CANbox (`0x0501`, `arg1 = 0x7D`) frame:
     * - `sub == 0x01`: bit 7 (`0x80`, position lights) or bit 6 (`0x40`, low beam).
     * - `sub == 0x06`: bit 2 (`0x04`, `rzcdf_light` illumination).
     */
    fun parseDfmCanbusHeadlightNight(arg1: Int, payload: ByteArray?): Boolean? {
        if (arg1 != CAN_CMD_DFM_VEHICLE_INFO || payload == null || payload.size < 2) return null
        val b1 = payload[1].toInt() and 0xFF
        return when (payload[0].toInt() and 0xFF) {
            DFM_SUB_LIGHTS -> (b1 and 0xC0) != 0
            DFM_SUB_STATUS -> (b1 and 0x04) != 0
            else -> null
        }
    }

    /**
     * Parses DFM T5L telemetry (`0x7D`). `payload[0]` is the sub-frame, and multi-byte values are
     * little endian. The layout is the one the stock app draws on its vehicle information screen:
     * `com.tw.car.n.handleMessage`, which fills `Dfjy17RZCMessageActivity` (`rzcdf_*` labels).
     *
     * | sub | content |
     * |-----|---------|
     * | 00  | VIN, 17 ASCII characters |
     * | 01  | lights: 7 position, 6 low, 5 high, 4 left, 3 right, 2 front fog, 1 rear fog |
     * | 02  | wiper level, bits 2..0 |
     * | 03  | speed, average speed: u16 * [DFM_SPEED_KMH_PER_BIT] (km/h) |
     * | 04  | odometer u24 (km), range u16/10, trip A u24/10, trip B u24/10 |
     * | 06  | 5 driver belt, 4 passenger belt, 3 ACC, 2 light, 1 reverse, 0 handbrake |
     * | 07  | fuel use u16/10, average u16/10 (L/100 km) |
     * | 09  | coolant, exterior, oil: u8 - 40 (degrees C) |
     * | 0A  | rpm u16/4 |
     * | 0B  | battery u16 (mV) |
     * | 0C  | wheel pulses: per turn, FL, FR, RL, RR (u16 each) |
     * | 0D  | skylight bits 7..6 (0 open, 1 closed, 2 half open), door unlocked: 5 FL, 4 FR, 3 RL, 2 RR |
     */
    fun parseDfmTelemetry(
        arg1: Int,
        payload: ByteArray?,
        previous: VehicleTelemetryState = VehicleTelemetryState(),
    ): VehicleTelemetryState? {
        if (arg1 != CAN_CMD_DFM_VEHICLE_INFO || payload == null || payload.size < 2) return null
        fun u8(at: Int): Int? = payload.getOrNull(at)?.let { it.toInt() and 0xFF }
        // All ones is how the box says "no value".
        fun u16(at: Int): Int? {
            val high = u8(at + 1) ?: return null
            return ((high shl 8) or u8(at)!!).takeIf { it != 0xFFFF }
        }
        fun u24(at: Int): Int? {
            val high = u8(at + 2) ?: return null
            return ((high shl 16) or (u8(at + 1)!! shl 8) or u8(at)!!).takeIf { it != 0xFFFFFF }
        }
        fun speed(at: Int): Float? = u16(at)?.let { (it * DFM_SPEED_KMH_PER_BIT).coerceIn(0f, 300f) }
        fun fuel(at: Int): Float? = u16(at)?.takeIf { it <= 1000 }?.let { it / 10f }
        fun temperature(at: Int): Int? = u8(at)?.takeIf { it in 1..215 }?.let { it - 40 }

        val b1 = u8(1)!!
        fun bit(index: Int): Boolean = (b1 ushr index) and 1 == 1

        return when (u8(0)) {
            0x00 -> {
                if (payload.size < 18) return null
                val vin = String(payload, 1, 17, Charsets.US_ASCII).filter { it in ' '..'~' }.trim()
                if (vin.isEmpty()) null else previous.copy(vin = vin)
            }
            DFM_SUB_LIGHTS -> previous.copy(
                exteriorLights = ExteriorLightsState(
                    widthLights = bit(7),
                    lowBeam = bit(6),
                    highBeam = bit(5),
                    leftTurnSignal = bit(4),
                    rightTurnSignal = bit(3),
                    frontFog = bit(2),
                    rearFog = bit(1),
                ),
            )
            0x02 -> previous.copy(wiperLevel = b1 and 0x07)
            0x03 -> previous.copy(
                speedKmh = speed(1) ?: previous.speedKmh,
                avgSpeedKmh = speed(3) ?: previous.avgSpeedKmh,
            )
            0x04 -> previous.copy(
                odometerKm = u24(1)?.toFloat() ?: previous.odometerKm,
                rangeKm = u16(4)?.let { (it / 10).coerceIn(0, 2000) } ?: previous.rangeKm,
                tripAKm = u24(6)?.let { it / 10f } ?: previous.tripAKm,
                tripBKm = u24(9)?.let { it / 10f } ?: previous.tripBKm,
            )
            DFM_SUB_STATUS -> previous.copy(
                driverSeatBeltFastened = bit(5),
                passengerSeatBeltFastened = bit(4),
                accOn = bit(3),
                reverseGear = bit(1),
                handbrakeEngaged = bit(0),
            )
            0x07 -> previous.copy(
                instantFuelL100km = fuel(1) ?: previous.instantFuelL100km,
                avgFuelL100km = fuel(3) ?: previous.avgFuelL100km,
            )
            0x09 -> previous.copy(
                coolantTempC = temperature(1) ?: previous.coolantTempC,
                exteriorTempC = temperature(2) ?: previous.exteriorTempC,
                oilTempC = temperature(3) ?: previous.oilTempC,
            )
            0x0A -> previous.copy(rpm = u16(1)?.let { it / 4 }?.takeIf { it <= 10_000 } ?: previous.rpm)
            0x0B -> previous.copy(
                batteryVoltage = u16(1)?.takeIf { it in 5_000..20_000 }?.let { it / 1000f } ?: previous.batteryVoltage,
            )
            0x0C -> {
                if (payload.size < 11) return null
                previous.copy(
                    wheelPulses = WheelPulsesState(
                        perTurn = u16(1) ?: 0,
                        frontLeft = u16(3) ?: 0,
                        frontRight = u16(5) ?: 0,
                        rearLeft = u16(7) ?: 0,
                        rearRight = u16(9) ?: 0,
                    ),
                )
            }
            0x0D -> previous.copy(
                skylightOpen = (b1 ushr 6) != DFM_SKYLIGHT_CLOSED,
                doorLocks = DoorLocksState(
                    frontLeftLocked = !bit(5),
                    frontRightLocked = !bit(4),
                    rearLeftLocked = !bit(3),
                    rearRightLocked = !bit(2),
                ),
            )
            else -> null
        }
    }

    /**
     * Parses Raise Dongfeng failure / fault frame (`arg1 = 0x41`).
     */
    fun parseDfmFaults(arg1: Int, payload: ByteArray?, nowMs: Long = System.currentTimeMillis()): VehicleFaultState? {
        if (arg1 != CAN_CMD_DFM_FAULT || payload == null || payload.isEmpty()) return null
        var bits = 0
        for (b in payload) {
            bits += Integer.bitCount(b.toInt() and 0xFF)
        }
        return VehicleFaultState(
            rawPayload = payload.copyOf(),
            activeBitCount = bits,
            updatedAtMs = nowMs,
        )
    }

    /**
     * Parses Raise Dongfeng BCM configuration readback frames (`0x27`, `0x29`, `0x40`)
     * requested via `0x90`, matching `Lcom/tw/car/o;.handleMessage`.
     */
    fun parseDfmReadback(
        arg1: Int,
        payload: ByteArray?,
        previous: DfmVehicleConfig = DfmVehicleConfig(),
        nowMs: Long = System.currentTimeMillis(),
    ): DfmVehicleConfig? {
        if (payload == null || payload.isEmpty()) return null
        fun bit(byteIdx: Int, bitIdx: Int): Boolean? =
            payload.getOrNull(byteIdx)?.let { ((it.toInt() and 0xFF) ushr bitIdx) and 0x01 == 1 }
        fun bit01(byteIdx: Int, bitIdx: Int): Int? =
            payload.getOrNull(byteIdx)?.let { ((it.toInt() and 0xFF) ushr bitIdx) and 0x01 }
        fun bits(byteIdx: Int, startBit: Int, len: Int): Int? =
            payload.getOrNull(byteIdx)?.let {
                val mask = (1 shl len) - 1
                ((it.toInt() and 0xFF) ushr startBit) and mask
            }
        val hex = payload.joinToString(" ") { "%02X".format(it) }

        return when (arg1) {
            CAN_CMD_DFM_CONFIG_27 -> previous.copy(
                steeringSideView = bit(0, 1) ?: previous.steeringSideView,
                psaBlindZoneDetect = bit(0, 0) ?: previous.psaBlindZoneDetect,
                syncedFromEcu = true,
                lastSyncMs = nowMs,
                raw27Hex = hex,
                last27Ms = nowMs,
            )
            CAN_CMD_DFM_CONFIG_29 -> previous.copy(
                followMeHome = bits(0, 6, 2) ?: previous.followMeHome,
                drivingLatch = bit(0, 5) ?: previous.drivingLatch,
                aebEnabled = bit(0, 4) ?: previous.aebEnabled,
                fcwEnabled = bit(0, 3) ?: previous.fcwEnabled,
                steepSlopeDescent = bit(0, 2) ?: previous.steepSlopeDescent,
                blindSpotMonitoring = bit(0, 1) ?: previous.blindSpotMonitoring,
                rainAutoCloseWindow = bit(0, 0) ?: previous.rainAutoCloseWindow,
                autoLockLeavingCar = bit(1, 7) ?: previous.autoLockLeavingCar,
                pmPurification = bit(1, 6) ?: previous.pmPurification,
                voiceControlSunroof = bit(1, 4) ?: previous.voiceControlSunroof,
                sideViewImageAssist = bit01(1, 3) ?: previous.sideViewImageAssist,
                meterBrightness = bits(4, 5, 3) ?: previous.meterBrightness,
                ambientLightEnabled = bit(4, 4) ?: previous.ambientLightEnabled,
                ambientLightColor = bits(4, 0, 4) ?: previous.ambientLightColor,
                ambientLightBrightness = bits(5, 4, 4) ?: previous.ambientLightBrightness,
                electricTailgateEnabled = bit(6, 7) ?: previous.electricTailgateEnabled,
                electricTailgateAutoLock = bit(6, 6) ?: previous.electricTailgateAutoLock,
                electricTailgateKick = bit(6, 5) ?: previous.electricTailgateKick,
                electricTailgateDelay = bits(6, 2, 3) ?: previous.electricTailgateDelay,
                preCollisionLevel = bits(7, 6, 2) ?: previous.preCollisionLevel,
                autoMirrorFolding = bit(7, 5) ?: previous.autoMirrorFolding,
                welcomeLights = bit(7, 3) ?: previous.welcomeLights,
                lkaEnabled = bit(9, 7) ?: previous.lkaEnabled,
                assistMode = bits(9, 6, 1) ?: previous.assistMode,
                tsrEnabled = bit(9, 5) ?: previous.tsrEnabled,
                drivingModeMemory = bit(9, 4) ?: previous.drivingModeMemory,
                syncedFromEcu = true,
                lastSyncMs = nowMs,
                raw29Hex = hex,
                last29Ms = nowMs,
            )
            CAN_CMD_DFM_CONFIG_40 -> previous.copy(
                ceilingLightDelay = bits(0, 6, 2) ?: previous.ceilingLightDelay,
                powerSavingTime = bits(0, 4, 2) ?: previous.powerSavingTime,
                speedLock = bit(1, 7) ?: previous.speedLock,
                autoRelock = bit(1, 6) ?: previous.autoRelock,
                remoteLockFeedback = bit01(1, 5) ?: previous.remoteLockFeedback,
                remoteWindowClose = bit(1, 4) ?: previous.remoteWindowClose,
                externalMirrorsAutoFold = bit(1, 3) ?: previous.externalMirrorsAutoFold,
                syncedFromEcu = true,
                lastSyncMs = nowMs,
                raw40Hex = hex,
                last40Ms = nowMs,
            )
            else -> null
        }
    }

    /**
     * Parses Dongfeng (`bM == 0xFF`) HVAC temperature byte from `Lcom/tw/service/n;.jB(I)` (`[029a00..029cb2]`).
     */
    fun parseDfmTemperature(rawByte: Int): String? {
        val v = rawByte and 0xFF
        return when {
            v == 0x00 -> "LO"
            v == 0x1F || v == 0xFF -> "HI"
            v in 1..29 -> String.format(java.util.Locale.US, "%.1f°C", 18.0f + (v - 1) * 0.5f)
            v in 32..35 -> String.format(java.util.Locale.US, "%.1f°C", 16.0f + (v - 32) * 0.5f)
            else -> null
        }
    }

    /**
     * Parses Raise Dongfeng HVAC / Climate Control frame (`arg1 = 0x21`).
     *
     * Note on `TWService` behavior: `Lcom/tw/service/n;.handleMessage` (`[02c470..02c8c2]`) checks
     * `payload[1] & 0x10` (popup request flag) and hides the native popup whenever bit 4 is `0`,
     * which is why the factory popup only appeared when pressing the glass heater button and ignored
     * physical A/C knob changes. By parsing the full state regardless of bit 4, we capture all knob
     * and button changes.
     */
    fun parseRaiseClimate(
        arg1: Int,
        payload: ByteArray?,
        exteriorTempC: Int? = null,
    ): ClimateState? {
        if (arg1 != CAN_CMD_HVAC || payload == null || payload.size < 4) return null
        val b0 = payload[0].toInt() and 0xFF
        val b1 = payload[1].toInt() and 0xFF
        val b2 = payload[2].toInt() and 0xFF
        val b3 = payload[3].toInt() and 0xFF

        val fanSpeed = b1 and 0x0F
        // The stock app reads a fifth byte only on other makes, so here it means nothing known.
        val frontDefrostMax = (b0 and 0x02) != 0
        val rearHeater = (b0 and 0x01) != 0
        val powerOn = (b0 and 0x80) != 0 || fanSpeed > 0 || frontDefrostMax || rearHeater

        return ClimateState(
            powerOn = powerOn,
            acOn = (b0 and 0x40) != 0,
            innerLoop = (b0 and 0x20) != 0,
            autoMode = (b0 and 0x08) != 0,
            dualMode = (b0 and 0x04) != 0,
            frontDefrostMax = frontDefrostMax,
            rearHeater = rearHeater,
            windUpward = (b1 and 0x80) != 0,
            windParallel = (b1 and 0x40) != 0,
            windDownward = (b1 and 0x20) != 0,
            fanSpeed = fanSpeed,
            leftTempText = parseDfmTemperature(b2),
            rightTempText = parseDfmTemperature(b3),
            popupRequested = (b1 and 0x10) != 0,
            exteriorTempC = exteriorTempC,
        )
    }

    /**
     * Parses Raise Dongfeng Door Status from either `arg1 = 0x24` (`Lcom/tw/service/g;`)
     * or `arg1 = 0x7D` with `sub = 0x0E` (`Lcom/tw/service/n;`) or `sub = 0x05`, which is what a
     * T5 L with the `X5` box sends (captured 2026-12-24, left and right swapped against the others;
     * opening the hood sends nothing).
     */
    fun parseRaiseDoors(arg1: Int, payload: ByteArray?): DoorState? {
        if (payload == null || payload.isEmpty()) return null
        return when (arg1) {
            CAN_CMD_DOORS -> {
                val b0 = payload[0].toInt() and 0xFF
                DoorState(
                    frontLeftOpen = (b0 and 0x80) != 0,
                    frontRightOpen = (b0 and 0x40) != 0,
                    rearLeftOpen = (b0 and 0x20) != 0,
                    rearRightOpen = (b0 and 0x10) != 0,
                    trunkOpen = (b0 and 0x08) != 0,
                    hoodOpen = (b0 and 0x04) != 0,
                )
            }
            CAN_CMD_DFM_VEHICLE_INFO -> {
                if (payload.size < 2) return null
                val b1 = payload[1].toInt() and 0xFF
                if (payload[0].toInt() == DFM_SUB_DOORS_X5) return DoorState(
                    frontLeftOpen = (b1 and 0x40) != 0,
                    frontRightOpen = (b1 and 0x80) != 0,
                    rearLeftOpen = (b1 and 0x10) != 0,
                    rearRightOpen = (b1 and 0x20) != 0,
                    trunkOpen = (b1 and 0x08) != 0,
                )
                if ((payload[0].toInt() and 0xFF) != 0x0E) return null
                DoorState(
                    frontLeftOpen = (b1 and 0x80) != 0,
                    frontRightOpen = (b1 and 0x40) != 0,
                    rearLeftOpen = (b1 and 0x20) != 0,
                    rearRightOpen = (b1 and 0x10) != 0,
                    trunkOpen = (b1 and 0x08) != 0,
                    hoodOpen = false,
                )
            }
            else -> null
        }
    }

    /**
     * Extracts `(dayLevel, nightLevel)` from `0x0102` `arg2`.
     */
    fun extractBacklightLevels(arg2: Int): Pair<Int, Int> {
        val day = arg2 and 0xFF
        val night = (arg2 ushr 8) and 0xFF
        return day to night
    }

    /**
     * Scales a Topway MCU backlight level (`0..10` on Allwinner T3/T3L, or `0..100` / `0..255`)
     * to Android's standard `0..255` range.
     */
    fun scaleTopwayLevelTo255(rawLevel: Int): Int {
        if (rawLevel < 0) return -1
        return when {
            rawLevel <= 10 -> ((rawLevel * 255 + 5) / 10).coerceIn(0, 255)
            rawLevel <= 100 -> ((rawLevel * 255 + 50) / 100).coerceIn(0, 255)
            else -> rawLevel.coerceIn(0, 255)
        }
    }

    /**
     * Computes the active `0..255` screen brightness given current day/night state and raw levels.
     */
    fun resolveActiveBrightness255(isNight: Boolean, dayRaw: Int, nightRaw: Int): Int {
        val raw = if (isNight) nightRaw else dayRaw
        return scaleTopwayLevelTo255(raw)
    }

    @Synchronized
    fun registerListener(context: Context?, listener: Listener) {
        listeners.add(listener)
        if (!isSupported) return
        context?.let { ensureStarted(it.applicationContext) }
        if (headlightNight == null || brightness0To255 < 0) {
            queryCurrentState()
        }
    }

    @Synchronized
    fun unregisterListener(listener: Listener) {
        listeners.remove(listener)
    }

    @Synchronized
    private fun ensureStarted(appContext: Context) {
        if (!broadcastRegistered) {
            runCatching {
                val filter = IntentFilter().apply {
                    addAction(ACTION_OUT_DARK_START)
                    addAction(ACTION_OUT_DARK_STOP)
                    addAction(ACTION_ACC_ON)
                    addAction(ACTION_ACC_OFF)
                }
                ContextCompat.registerReceiver(
                    appContext,
                    darkBroadcastReceiver,
                    filter,
                    ContextCompat.RECEIVER_EXPORTED,
                )
                broadcastRegistered = true
            }.onFailure { e ->
                AppLog.w("TopwayCarState: Failed to register broadcast receiver: ${e.message}")
            }
        }

        if (twUtil != null) return

        try {
            val clazz = Class.forName(TWUTIL_CLASS)
            val instance = clazz.getDeclaredConstructor().newInstance()
            val openMethod = clazz.getMethod("open", ShortArray::class.java)
            val filter = shortArrayOf(
                WHAT_BACKLIGHT.toShort(),
                WHAT_CANBOX_MODEL.toShort(),
                WHAT_CANBOX_END.toShort(),
                WHAT_AUX_201.toShort(),
                WHAT_HEADLIGHT.toShort(),
                WHAT_AUX_20B.toShort(),
                WHAT_AUX_301.toShort(),
                WHAT_CANBUS.toShort(),
                WHAT_AUX_508.toShort(),
                WHAT_AUX_9F1C.toShort(),
            )
            val result = openMethod.invoke(instance, filter) as? Int ?: -1
            twOpenResult = result
            if (result != 0) {
                lastTwError = "TWUtil.open returned $result"
                AppLog.w("TopwayCarState: TWUtil.open(/dev/tw) returned $result")
                return
            }

            val handler = object : Handler(Looper.getMainLooper()) {
                override fun handleMessage(msg: Message) {
                    handleTwMessage(msg.what, msg.arg1, msg.arg2, msg.obj)
                }
            }

            clazz.getMethod("start").invoke(instance)
            clazz.getMethod("addHandler", String::class.java, Handler::class.java)
                .invoke(instance, HANDLER_TAG, handler)

            twUtil = instance
            twHandler = handler
            lastTwError = null
            AppLog.i("TopwayCarState: Listening for Topway MCU & CANbox IDs (0x0102/0x010A/0x010B/0x0204/0x0501) on /dev/tw")

            runCatching {
                clazz.getMethod("write", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                    .invoke(instance, WHAT_CANBOX_MODEL, QUERY_STATE_ARG, 0)
            }
            queryCurrentState()
        } catch (e: Exception) {
            lastTwError = e.message ?: e.javaClass.simpleName
            AppLog.e("TopwayCarState: Failed to open TWUtil on /dev/tw", e)
        }
    }

    @Synchronized
    fun retryStart(context: Context) {
        if (!isSupported) return
        if (twUtil == null) {
            ensureStarted(context.applicationContext)
        }
    }

    private fun invokeTwWrite4(instance: Any, what: Int, arg1: Int, arg2: Int, payload: ByteArray): Boolean {
        val clazz = instance.javaClass
        val method = runCatching {
            clazz.getMethod(
                "write",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Any::class.java,
            )
        }.getOrNull() ?: runCatching {
            clazz.getMethod(
                "write",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                ByteArray::class.java,
            )
        }.getOrNull() ?: clazz.methods.firstOrNull {
            it.name == "write" && it.parameterTypes.size == 4 &&
                it.parameterTypes[3].isAssignableFrom(ByteArray::class.java)
        }
        if (method == null) {
            lastTwError = "TWUtil.write(int,int,int,byte[]) not found"
            return false
        }
        method.invoke(instance, what, arg1, arg2, payload)
        return true
    }

    @Synchronized
    fun queryCurrentState() {
        val instance = twUtil ?: return
        try {
            val clazz = instance.javaClass
            val write2 = runCatching {
                clazz.getMethod("write", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            }.getOrNull()
            if (write2 != null) {
                write2.invoke(instance, WHAT_HEADLIGHT, QUERY_STATE_ARG)
                write2.invoke(instance, WHAT_BACKLIGHT, QUERY_STATE_ARG)
            } else {
                val write3 = clazz.getMethod(
                    "write",
                    Int::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType,
                )
                write3.invoke(instance, WHAT_HEADLIGHT, QUERY_STATE_ARG, 0)
                write3.invoke(instance, WHAT_BACKLIGHT, QUERY_STATE_ARG, 0)
            }
            runCatching {
                for (cmd in intArrayOf(CAN_CMD_DFM_VEHICLE_INFO, CAN_CMD_HVAC, CAN_CMD_DOORS)) {
                    val queryPayload = byteArrayOf(cmd.toByte(), 0x00)
                    invokeTwWrite4(instance, WHAT_CANBUS, CAN_CMD_QUERY, queryPayload.size, queryPayload)
                }
            }
        } catch (e: Exception) {
            lastTwError = e.message ?: e.javaClass.simpleName
            AppLog.w("TopwayCarState: Failed to query initial /dev/tw state: ${e.message}")
        }
    }

    /**
     * Queries Raise Dongfeng BCM configuration blocks (`0x27`, `0x29`, `0x40`), faults (`0x41`),
     * and vehicle body info (`0x7D`) via CANbox `0x90`, matching `Dfjy17RZCActivity.onResume`
     * (`0x10A 0xFF` -> 30ms -> 1-byte `0x27`/`0x29`/`0x40`/`0x41` -> 2-byte `0x7D` -> `0x10B 0xFF`).
     */
    @Synchronized
    fun queryDfmConfig() {
        val instance = twUtil ?: return
        lastCanQueryMs = System.currentTimeMillis()
        try {
            val clazz = instance.javaClass
            val write3 = runCatching {
                clazz.getMethod(
                    "write",
                    Int::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType,
                )
            }.getOrNull()

            write3?.invoke(instance, WHAT_CANBOX_MODEL, QUERY_STATE_ARG, 0)

            val steps = listOf<() -> Unit>(
                { invokeTwWrite4(instance, WHAT_CANBUS, CAN_CMD_QUERY, 1, byteArrayOf(CAN_CMD_DFM_CONFIG_27.toByte())) },
                { invokeTwWrite4(instance, WHAT_CANBUS, CAN_CMD_QUERY, 1, byteArrayOf(CAN_CMD_DFM_CONFIG_29.toByte())) },
                { invokeTwWrite4(instance, WHAT_CANBUS, CAN_CMD_QUERY, 1, byteArrayOf(CAN_CMD_DFM_CONFIG_40.toByte())) },
                { invokeTwWrite4(instance, WHAT_CANBUS, CAN_CMD_QUERY, 1, byteArrayOf(CAN_CMD_DFM_FAULT.toByte())) },
                { invokeTwWrite4(instance, WHAT_CANBUS, CAN_CMD_QUERY, 2, byteArrayOf(CAN_CMD_DFM_VEHICLE_INFO.toByte(), 0x00)) },
                { write3?.invoke(instance, WHAT_CANBOX_END, QUERY_STATE_ARG, 0) },
            )
            steps.forEachIndexed { index, action ->
                mainHandler.postDelayed({ runCatching { action() } }, (index + 1) * 30L)
            }
            AppLog.i("TopwayCarState: Scheduled OEM DFM BCM query sequence (0x10A -> 0x27/0x29/0x40/0x41/0x7D -> 0x10B)")
        } catch (e: Exception) {
            AppLog.w("TopwayCarState: Failed to query DFM BCM config: ${e.message}")
        }
    }

    fun setSnifferEnabled(enabled: Boolean) {
        synchronized(snifferBuffer) {
            snifferEnabled = enabled
            if (!enabled) snifferBuffer.clear()
        }
    }

    fun getSniffedFrames(): List<CanFrameRecord> =
        synchronized(snifferBuffer) { snifferBuffer.toList() }

    fun clearSniffer() {
        synchronized(snifferBuffer) { snifferBuffer.clear() }
    }

    /**
     * Controls Topway MCU analog radio audio ducking (`0x0308`).
     * Setting this to `true` ducks the FM radio tuner so navigation speech and voice assistant
     * instructions are clearly audible, and restores full FM volume when speech finishes.
     */
    fun setFmDucking(enabled: Boolean) {
        if (!isSupported) return
        val instance = twUtil ?: return
        try {
            val clazz = instance.javaClass
            val writeMethod = clazz.getMethod(
                "write",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
            )
            writeMethod.invoke(instance, WHAT_FM_DUCKING, if (enabled) 1 else 0)
            AppLog.i("TopwayCarState: Set FM radio ducking: $enabled (0x0308)")
        } catch (e: Exception) {
            AppLog.w("TopwayCarState: Failed to write FM ducking: ${e.message}")
        }
    }

    /**
     * Sets the Topway MCU master hardware volume (`0x0203`, arg1=1, arg2=level 0..40).
     */
    fun setMcuVolume(volumeLevel: Int) {
        if (!isSupported) return
        val instance = twUtil ?: return
        try {
            val clamped = volumeLevel.coerceIn(0, 40)
            val clazz = instance.javaClass
            val writeMethod = clazz.getMethod(
                "write",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
            )
            writeMethod.invoke(instance, WHAT_MCU_VOLUME, 1, clamped)
            AppLog.i("TopwayCarState: Set MCU volume: $clamped (0x0203)")
        } catch (e: Exception) {
            AppLog.w("TopwayCarState: Failed to write MCU volume: ${e.message}")
        }
    }

    /** Writes a BCM setting. False when this CANbox has no known command for it, or the write failed. */
    fun writeDfmFeature(featureKey: String, value: Int): Boolean {
        val instance = twUtil ?: return false
        val command = resolveDfmWriteCommand(featureKey, value)
        if (command == null) {
            AppLog.w("TopwayCarState: No known write for $featureKey on $dfmProtocolVariant, nothing sent")
            return false
        }
        return try {
            val payload = command.payload
            invokeTwWrite4(instance, WHAT_CANBUS, command.cmd, payload.size, payload).also { sent ->
                if (sent) AppLog.i("TopwayCarState: Wrote $featureKey=$value ($command)")
            }
        } catch (e: Exception) {
            lastTwError = e.message ?: e.javaClass.simpleName
            AppLog.w("TopwayCarState: Failed to write DFM setting: ${e.message}")
            false
        }
    }

    /**
     * Triggers TPMS calibration/reset (`ah(0x89, 0x0C, 0)` in `com.tw.car.p`).
     */
    fun resetTpms(): Boolean = writeDfmFeature("tpms_reset", 0)

    /**
     * Synchronizes phone/system clock to the vehicle instrument cluster clock via Topway MCU `0x0107`.
     */
    fun syncPhoneTimeToVehicle(context: Context) {
        if (!isSupported) return
        val instance = twUtil ?: return
        try {
            val cal = java.util.Calendar.getInstance()
            val hour = cal.get(java.util.Calendar.HOUR_OF_DAY)
            val minute = cal.get(java.util.Calendar.MINUTE)
            val second = cal.get(java.util.Calendar.SECOND)
            val is24h = android.text.format.DateFormat.is24HourFormat(context)
            val year = (cal.get(java.util.Calendar.YEAR) - 2000).coerceAtLeast(0)
            val month = cal.get(java.util.Calendar.MONTH) + 1
            val day = cal.get(java.util.Calendar.DAY_OF_MONTH)

            val arg1 = (if (is24h) 0 else 1) or (hour shl 8) or (minute shl 16) or (second shl 24)
            val arg2 = year or (month shl 8) or (day shl 16)

            val clazz = instance.javaClass
            val writeMethod = clazz.getMethod(
                "write",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
            )
            writeMethod.invoke(instance, WHAT_CLOCK_SYNC, arg1, arg2)
            AppLog.i(
                "TopwayCarState: Synchronized time to cluster: %02d:%02d:%02d (24h=%b)".format(
                    hour, minute, second, is24h,
                )
            )
        } catch (e: Exception) {
            AppLog.w("TopwayCarState: Failed to sync time to vehicle: ${e.message}")
        }
    }

    /**
     * Computes GALA (Speed-sensitive Auto Volume Adjustment) volume step offset.
     * Sensitivity: 0=Off, 1=Low, 2=Medium, 3=High.
     */
    fun computeGalaOffset(speedKmh: Float, sensitivity: Int, previousOffset: Int = 0): Int {
        if (sensitivity <= 0 || speedKmh < 30.0f) return 0
        return when (sensitivity) {
            1 -> {
                when {
                    speedKmh >= 115.0f -> 2
                    previousOffset >= 2 && speedKmh >= 110.0f -> 2
                    speedKmh >= 85.0f -> 1
                    previousOffset >= 1 && speedKmh >= 80.0f -> 1
                    else -> 0
                }
            }
            2 -> {
                when {
                    speedKmh >= 115.0f -> 3
                    previousOffset >= 3 && speedKmh >= 110.0f -> 3
                    speedKmh >= 95.0f -> 2
                    previousOffset >= 2 && speedKmh >= 90.0f -> 2
                    speedKmh >= 70.0f -> 1
                    previousOffset >= 1 && speedKmh >= 65.0f -> 1
                    else -> 0
                }
            }
            3 -> {
                when {
                    speedKmh >= 120.0f -> 4
                    previousOffset >= 4 && speedKmh >= 115.0f -> 4
                    speedKmh >= 100.0f -> 3
                    previousOffset >= 3 && speedKmh >= 95.0f -> 3
                    speedKmh >= 80.0f -> 2
                    previousOffset >= 2 && speedKmh >= 75.0f -> 2
                    speedKmh >= 60.0f -> 1
                    previousOffset >= 1 && speedKmh >= 55.0f -> 1
                    else -> 0
                }
            }
            else -> 0
        }
    }

    private val darkBroadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                ACTION_OUT_DARK_START -> {
                    AppLog.i("TopwayCarState: Received broadcast OUT_DARK_START -> night=true")
                    updateState(newNight = true, newDayRaw = null, newNightRaw = null)
                }
                ACTION_OUT_DARK_STOP -> {
                    AppLog.i("TopwayCarState: Received broadcast OUT_DARK_STOP -> night=false")
                    updateState(newNight = false, newDayRaw = null, newNightRaw = null)
                }
                ACTION_ACC_ON -> {
                    AppLog.i("TopwayCarState: Received broadcast xy.android.acc.on -> accOn=true")
                    updateTelemetryAndAcc(telemetryState.copy(accOn = true), forceAccDispatch = true)
                }
                ACTION_ACC_OFF -> {
                    AppLog.i("TopwayCarState: Received broadcast xy.android.acc.off -> accOn=false")
                    // The bus goes quiet now, so the last speed and rpm would otherwise stand.
                    updateTelemetryAndAcc(telemetryState.copy(accOn = false, speedKmh = 0f, rpm = 0), forceAccDispatch = false)
                }
            }
        }
    }

    internal fun handleTwMessage(
        what: Int,
        arg1: Int,
        arg2: Int,
        obj: Any? = null,
        nowMs: Long = System.currentTimeMillis(),
        uptimeMs: Long = monotonicMs(),
    ) {
        when (what) {
            WHAT_CANBOX_MODEL -> {
                val model = (obj as? String)?.trim()
                if (!model.isNullOrEmpty()) {
                    canboxModelString = model
                    dfmProtocolVariant = detectProtocolVariant(model)
                    AppLog.i("TopwayCarState: /dev/tw 0x010A model='$model' -> variant=$dfmProtocolVariant")
                }
            }
            WHAT_HEADLIGHT -> {
                val parsedNight = parseHeadlightNight(what, arg1)
                if (parsedNight != null) {
                    AppLog.i("TopwayCarState: /dev/tw 0x0204 headlight arg1=$arg1 arg2=$arg2 -> isNight=$parsedNight")
                    updateState(newNight = parsedNight, newDayRaw = null, newNightRaw = null, nowMs = nowMs)
                }
            }
            WHAT_BACKLIGHT -> {
                val parsedNight = parseHeadlightNight(what, arg1)
                val (dayRaw, nightRaw) = extractBacklightLevels(arg2)
                AppLog.i(
                    "TopwayCarState: /dev/tw 0x0102 backlight arg1=$arg1 dayRaw=$dayRaw nightRaw=$nightRaw -> isNight=$parsedNight"
                )
                updateState(newNight = parsedNight, newDayRaw = dayRaw, newNightRaw = nightRaw, nowMs = nowMs)
            }
            WHAT_CANBUS -> {
                val payload = when (obj) {
                    is ByteArray -> obj
                    is IntArray -> ByteArray(obj.size) { obj[it].toByte() }
                    is ShortArray -> ByteArray(obj.size) { obj[it].toByte() }
                    else -> null
                }
                totalCanFramesReceived += 1
                lastCanFrameMs = nowMs
                lastCanArg1 = arg1
                if (payload != null) {
                    frameTap?.invoke(uptimeMs, arg1, payload)
                    val hex = payload.joinToString(" ") { "%02X".format(it) }
                    lastCanPayloadHex = hex
                    if (snifferEnabled) {
                        val rec = CanFrameRecord(nowMs, what, arg1, arg2, hex)
                        synchronized(snifferBuffer) {
                            if (snifferBuffer.size >= MAX_SNIFFER_FRAMES) snifferBuffer.removeFirst()
                            snifferBuffer.addLast(rec)
                        }
                        dispatchOnMain {
                            for (listener in listeners) {
                                listener.onCanFrameSniffed(rec)
                            }
                        }
                    }
                }

                val manualChanged = updateDfmLightStalkState(arg1, payload, nowMs)
                if (arg1 == CAN_CMD_DFM_VEHICLE_INFO && payload?.firstOrNull()?.toInt() == DFM_SUB_LIGHTS) {
                    lightsFrameSeen = true
                }
                // Two frames carry the lights. The status one only counts until the lights one shows up,
                // or a box that fills just one of them would flip night mode on every round.
                val parsedNight = parseDfmCanbusHeadlightNight(arg1, payload)
                    ?.takeIf { !lightsFrameSeen || payload?.firstOrNull()?.toInt() == DFM_SUB_LIGHTS }
                if (parsedNight != null || manualChanged) {
                    if (parsedNight != headlightNight || manualChanged) {
                        AppLog.i(
                            "TopwayCarState: /dev/tw 0x0501 CANbus 0x7D -> isNight=$parsedNight manual=$isManualHeadlightOn"
                        )
                    }
                    updateState(
                        newNight = parsedNight,
                        newDayRaw = null,
                        newNightRaw = null,
                        forceHeadlightDispatch = manualChanged,
                        nowMs = nowMs,
                    )
                }

                val parsedTelemetry = parseDfmTelemetry(arg1, payload, telemetryState)?.let { withoutUnreported(it) }
                if (parsedTelemetry != null) {
                    // Parsed on its own, so a frame that says "no value" does not renew the old one.
                    parseDfmTelemetry(arg1, payload)?.let { freshness.seen(it, uptimeMs) }
                    scheduleExpiry()
                    updateTelemetryAndAcc(parsedTelemetry, forceAccDispatch = false, nowMs = nowMs)
                }

                val parsedDoors = parseRaiseDoors(arg1, payload)
                if (parsedDoors != null) {
                    updateDoors(parsedDoors)
                }

                val parsedClimate = parseRaiseClimate(arg1, payload, telemetryState.exteriorTempC)
                if (parsedClimate != null) {
                    updateClimate(parsedClimate)
                }

                val parsedFaults = parseDfmFaults(arg1, payload, nowMs)
                if (parsedFaults != null) {
                    updateFaults(parsedFaults)
                }

                val parsedConfig = parseDfmReadback(arg1, payload, dfmConfig, nowMs)
                if (parsedConfig != null) {
                    updateDfmConfig(parsedConfig)
                }
            }
        }
    }

    /**
     * Tracks the DFM T5L light stalk rotary state (`Auto -> Off -> posición -> bajas`) from
     * CANbus `0x7D` `sub = 0x01`:
     * - In `Auto`, the BCM turns on `posición` (`0x80`) and `bajas` (`0x40`) simultaneously (`0xC0`).
     * - When rotated manually (`Auto -> Off -> posición -> bajas`), the stalk either passes through
     *   `posición` alone (`widthOn && !lowBeamOn`, `0x80`) before reaching `bajas` (`0xC0`), or
     *   briefly drops through `Off` (`0x00`) and back on within [STALK_QUICK_OFF_ON_WINDOW_MS].
     *
     * Returns `true` if [isManualHeadlightOn] changed.
     */
    private fun updateDfmLightStalkState(arg1: Int, payload: ByteArray?, nowMs: Long): Boolean {
        if (arg1 != CAN_CMD_DFM_VEHICLE_INFO || payload == null || payload.size < 2) return false
        if ((payload[0].toInt() and 0xFF) != DFM_SUB_LIGHTS) return false

        val b1 = payload[1].toInt() and 0xFF
        val widthOn = (b1 and 0x80) != 0
        val lowBeamOn = (b1 and 0x40) != 0

        synchronized(this) {
            val prevManual = isManualHeadlightOn
            when {
                !widthOn && !lowBeamOn -> {
                    if (lastStalkLightsOn) {
                        lastLightsOffTimestampMs = nowMs
                    }
                    lastStalkLightsOn = false
                    isManualHeadlightOn = false
                    highwayContinuousLightStartMs = 0L
                }
                widthOn && !lowBeamOn -> {
                    // Position lights ("posición") alone are never turned on by AUTO mode.
                    isManualHeadlightOn = true
                    lastStalkLightsOn = true
                }
                else -> {
                    // Low beam is ON (0xC0 or 0x40).
                    // If we already passed through "posición" (isManualHeadlightOn == true), keep it true.
                    // Also if lights were ON in AUTO and the driver rotated Auto -> Off -> posición -> bajas
                    // fast enough to only sample 0x00 then 0xC0 within 2.5s, mark as manual.
                    if (!isManualHeadlightOn &&
                        lastLightsOffTimestampMs > 0L &&
                        (nowMs - lastLightsOffTimestampMs) in 1L..STALK_QUICK_OFF_ON_WINDOW_MS
                    ) {
                        isManualHeadlightOn = true
                    }
                    lastStalkLightsOn = true
                }
            }
            return isManualHeadlightOn != prevManual
        }
    }

    private fun updateTelemetryAndAcc(
        newTelemetry: VehicleTelemetryState,
        forceAccDispatch: Boolean,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        var telemetryChanged = false
        var accChanged = false
        var manualHighwayTriggered = false
        val currentAcc: Boolean
        val currentNight: Boolean

        synchronized(this) {
            val prev = telemetryState
            if (newTelemetry != prev) {
                telemetryState = newTelemetry
                telemetryChanged = true
            }
            if (newTelemetry.accOn != null && (newTelemetry.accOn != prev.accOn || forceAccDispatch)) {
                accChanged = true
            }
            currentAcc = newTelemetry.accOn ?: false

            // Layer 2: Daytime highway filter — if lights are ON and we are driving at highway/road
            // speed (>= 50 km/h) continuously for >= 3 minutes (longer than any tunnel), classify
            // the current headlight session as manual highway lights.
            val speed = telemetryState.speedKmh ?: 0f
            if (headlightNight == true && !isManualHeadlightOn) {
                if (speed >= HIGHWAY_SPEED_THRESHOLD_KMH) {
                    if (highwayContinuousLightStartMs == 0L) {
                        highwayContinuousLightStartMs = nowMs
                    } else if (nowMs - highwayContinuousLightStartMs >= DAYTIME_TUNNEL_MAX_DURATION_MS) {
                        isManualHeadlightOn = true
                        manualHighwayTriggered = true
                        AppLog.i(
                            "TopwayCarState: Lights ON continuously for >=3 min at ${speed} km/h -> manual highway lights"
                        )
                    }
                } else if (speed < 30.0f) {
                    // Underground parking / city stop-and-go: reset highway timer
                    highwayContinuousLightStartMs = 0L
                }
            } else if (headlightNight != true) {
                highwayContinuousLightStartMs = 0L
            }
            currentNight = headlightNight ?: false
        }

        if (telemetryChanged || accChanged || manualHighwayTriggered) {
            dispatchOnMain {
                for (listener in listeners) {
                    if (telemetryChanged) {
                        listener.onTelemetryChanged(newTelemetry)
                    }
                    if (accChanged) {
                        listener.onAccChanged(currentAcc)
                    }
                    if (manualHighwayTriggered) {
                        listener.onHeadlightChanged(currentNight)
                    }
                }
            }
        }
    }

    private fun updateDoors(newDoors: DoorState) {
        var changed = false
        synchronized(this) {
            if (newDoors != doorState) {
                doorState = newDoors
                changed = true
            }
        }
        if (changed) {
            AppLog.i("TopwayCarState: Door state changed -> $newDoors")
            dispatchOnMain {
                for (listener in listeners) {
                    listener.onDoorsChanged(newDoors)
                }
            }
        }
    }

    private fun updateClimate(newClimate: ClimateState) {
        var shouldNotify = false
        synchronized(this) {
            val prev = climateState
            climateState = newClimate
            if (prev == null) {
                // On initial startup query, only show OSD if the CANbox explicitly set the popup bit.
                shouldNotify = newClimate.popupRequested
            } else if (!newClimate.hasSameHvacSettings(prev) || (newClimate.popupRequested && !prev.popupRequested)) {
                shouldNotify = true
            }
        }
        if (shouldNotify) {
            AppLog.i("TopwayCarState: Climate state changed -> $newClimate")
            dispatchOnMain {
                for (listener in listeners) {
                    listener.onClimateChanged(newClimate)
                }
            }
        }
    }

    private fun updateFaults(newFaults: VehicleFaultState) {
        var changed = false
        synchronized(this) {
            if (newFaults != faultState) {
                faultState = newFaults
                changed = true
            }
        }
        if (changed) {
            dispatchOnMain {
                for (listener in listeners) {
                    listener.onFaultsChanged(newFaults)
                }
            }
        }
    }

    private fun updateDfmConfig(newConfig: DfmVehicleConfig) {
        var changed = false
        synchronized(this) {
            if (newConfig != dfmConfig) {
                dfmConfig = newConfig
                changed = true
            }
        }
        if (changed) {
            dispatchOnMain {
                for (listener in listeners) {
                    listener.onDfmConfigChanged(newConfig)
                }
            }
        }
    }

    internal fun resetForTests() {
        freshness.reset()
        frameTap = null
        synchronized(this) {
            headlightNight = null
            isManualHeadlightOn = false
            lastStalkLightsOn = false
            lightsFrameSeen = false
            lastLightsOffTimestampMs = 0L
            highwayContinuousLightStartMs = 0L
            dayRawLevel = -1
            nightRawLevel = -1
            brightness0To255 = -1
            telemetryState = VehicleTelemetryState()
            doorState = DoorState()
            climateState = null
            faultState = VehicleFaultState()
            dfmConfig = DfmVehicleConfig()
            canboxModelString = null
            dfmProtocolVariant = DfmProtocolVariant.DFJY17
            lastCanQueryMs = 0L
            snifferEnabled = false
        }
        synchronized(snifferBuffer) { snifferBuffer.clear() }
    }

    private fun updateState(
        newNight: Boolean?,
        newDayRaw: Int?,
        newNightRaw: Int?,
        forceHeadlightDispatch: Boolean = false,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        var nightChanged = forceHeadlightDispatch
        var brightnessChanged = false
        val currentNight: Boolean
        val currentBrightness: Int

        synchronized(this) {
            if (newNight != null && newNight != headlightNight) {
                if (!newNight) {
                    isManualHeadlightOn = false
                    highwayContinuousLightStartMs = 0L
                } else if ((telemetryState.speedKmh ?: 0f) >= HIGHWAY_SPEED_THRESHOLD_KMH && highwayContinuousLightStartMs == 0L) {
                    highwayContinuousLightStartMs = nowMs
                }
                headlightNight = newNight
                nightChanged = true
            }
            if (newDayRaw != null) {
                dayRawLevel = newDayRaw
            }
            if (newNightRaw != null) {
                nightRawLevel = newNightRaw
            }

            currentNight = headlightNight ?: false
            if (dayRawLevel >= 0 && nightRawLevel >= 0) {
                val resolved = resolveActiveBrightness255(currentNight, dayRawLevel, nightRawLevel)
                if (resolved != brightness0To255) {
                    brightness0To255 = resolved
                    brightnessChanged = true
                }
            }
            currentBrightness = brightness0To255
        }

        if (nightChanged || brightnessChanged) {
            dispatchOnMain {
                for (listener in listeners) {
                    if (nightChanged) {
                        listener.onHeadlightChanged(currentNight)
                    }
                    if (brightnessChanged && currentBrightness >= 0) {
                        listener.onBrightnessChanged(currentBrightness)
                    }
                }
            }
        }
    }

    private fun dispatchOnMain(block: () -> Unit) {
        if (listeners.isEmpty()) return
        val isMain = runCatching { Looper.myLooper() == Looper.getMainLooper() }.getOrDefault(true)
        if (isMain) {
            block()
        } else {
            mainHandler.post(block)
        }
    }
}

