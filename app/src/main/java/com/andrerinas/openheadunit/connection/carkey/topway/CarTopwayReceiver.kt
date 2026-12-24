package com.andrerinas.openheadunit.connection.carkey.topway

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import android.view.KeyEvent
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.carplay.CarPlayService
import com.andrerinas.openheadunit.connection.carkey.CarKeyReceiver
import com.andrerinas.openheadunit.input.TopwayKey
import com.andrerinas.openheadunit.input.TopwayPressTracker
import com.andrerinas.openheadunit.phonecall.topway.TopwayCallKeys
import com.andrerinas.openheadunit.utils.AppLog
import java.io.File

/**
 * Wheel and panel keys on Topway / XYAUTO units, from `android.tw.john.TWUtil` on `/dev/tw`.
 * Registered only where both exist. A listener takes nothing from the firmware, and a local CarPlay
 * session needs the wheel without an Android Auto one, so it is not session-scoped.
 *
 * Next, Prev, Mode and Mute carry a second action on a long press; see [TopwayPressTracker].
 */
class CarTopwayReceiver : CarKeyReceiver {

    private var twUtil: Any? = null
    private var handler: Handler? = null
    private var lastCode = TopwayKey.NO_KEY
    private var lastAtMs = 0L
    private val holds = TopwayPressTracker()
    private var callKeys: TopwayCallKeys? = null

    override val isSupported: Boolean by lazy {
        try {
            Class.forName(TWUTIL_CLASS)
            File(DEVICE).exists()
        } catch (e: Throwable) {
            false
        }
    }

    override val isSUNeeded = false

    override fun register(context: Context) {
        if (twUtil != null) return
        val app = context.applicationContext
        App.provide(app).settings.migrateTopwayBindings()
        var opened: Any? = null
        try {
            val clazz = Class.forName(TWUTIL_CLASS)
            val instance = clazz.getDeclaredConstructor().newInstance()
            val filter = shortArrayOf(TopwayKey.WHAT_KEY_EVENT.toShort(), TopwayKey.WHAT_SYNTH_KEY_EVENT.toShort())
            val result = clazz.getMethod("open", ShortArray::class.java).invoke(instance, filter) as? Int ?: -1
            if (result != 0) {
                AppLog.w("CarTopwayReceiver: TWUtil.open($DEVICE) returned $result")
                return
            }
            opened = instance
            val keys = object : Handler(Looper.getMainLooper()) {
                override fun handleMessage(msg: Message) = onMessage(app, msg)
            }
            clazz.getMethod("start").invoke(instance)
            clazz.getMethod("addHandler", String::class.java, Handler::class.java).invoke(instance, HANDLER_TAG, keys)
            twUtil = instance
            handler = keys
            callKeys = TopwayCallKeys(app, keys).also { it.start() }
            AppLog.i("CarTopwayReceiver: Listening for Topway keys on $DEVICE")
        } catch (e: Throwable) {
            AppLog.e("CarTopwayReceiver: TWUtil key listener failed", e)
            // An open device left behind would add one more on every later session.
            opened?.let { release(it) }
        }
    }

    override fun unregister() {
        val instance = twUtil ?: return
        twUtil = null
        callKeys?.stop()
        callKeys = null
        handler?.removeCallbacksAndMessages(null)
        handler = null
        holds.reset()
        release(instance)
        AppLog.i("CarTopwayReceiver: Stopped listening for Topway keys")
    }

    private fun release(instance: Any) {
        val clazz = instance.javaClass
        for (call in listOf("removeHandler", "stop", "close")) {
            try {
                if (call == "removeHandler") {
                    clazz.getMethod(call, String::class.java).invoke(instance, HANDLER_TAG)
                } else {
                    clazz.getMethod(call).invoke(instance)
                }
            } catch (e: Throwable) {
                AppLog.w("CarTopwayReceiver: TWUtil.$call failed: $e")
            }
        }
    }

    private fun onMessage(context: Context, msg: Message) {
        val code = TopwayKey.extractKeyCode(msg.what, msg.arg1, msg.arg2)
        if (code == TopwayKey.NO_KEY) return
        val now = SystemClock.elapsedRealtime()
        if (code in TopwayPressTracker.DUAL_ACTION_KEYS) {
            holds.onMessage(code, now).forEach { onPress(context, it) }
            scheduleHoldCheck(context)
            return
        }
        val repeat = TopwayKey.isRepeat(lastCode, lastAtMs, code, now)
        lastAtMs = TopwayKey.windowStartMs(lastCode, lastAtMs, code, now)
        lastCode = code
        if (repeat) return
        click(context, code, "what=0x%04X arg1=%d".format(msg.what, msg.arg1),
            synthetic = msg.what == TopwayKey.WHAT_SYNTH_KEY_EVENT)
    }

    private fun scheduleHoldCheck(context: Context) {
        val keys = handler ?: return
        keys.removeCallbacksAndMessages(holds)
        val at = holds.nextCheckAtMs() ?: return
        val check = Runnable {
            holds.onTimer(SystemClock.elapsedRealtime())?.let { onPress(context, it) }
            scheduleHoldCheck(context)
        }
        val delay = (at - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
        keys.postAtTime(check, holds, SystemClock.uptimeMillis() + delay)
    }

    private fun onPress(context: Context, press: TopwayPressTracker.Press) {
        if (press.isLong) longClick(context, press.code) else click(context, press.code, "short press")
    }

    private fun longClick(context: Context, code: Int) {
        val virtual = TopwayKey.toKeyCode(code)
        AppLog.i("CarTopwayReceiver: Long press %s 0x%02X".format(TopwayKey.nameOf(code), code))
        showRawKey(context, "Topway.TWUtil", virtual,
            "topway_code" to "0x%02X (%s)".format(code, TopwayKey.nameOf(code)), "press_type" to "long")
        val send = TopwayPressTracker.longPressCode(code)
        when {
            send == KeyEvent.KEYCODE_VOICE_ASSIST && CarPlayService.isActive ->
                CarPlayService.sendSteeringWheelKey(send)
            send == KeyEvent.KEYCODE_VOICE_ASSIST -> toggleVoiceAssistant(context)
            else -> handleClick(context, virtual, send, ROUTE)
        }
    }

    private fun click(context: Context, code: Int, detail: String, synthetic: Boolean = false) {
        val virtual = TopwayKey.toKeyCode(code)
        val send = TopwayKey.sendCode(code, App.provide(context).settings.keyBindings)
        val name = TopwayKey.nameOf(code) ?: "unnamed"
        AppLog.i("CarTopwayReceiver: Key %s 0x%02X (%s) -> keycode %d, sends %d"
            .format(name, code, detail, virtual, send))
        showRawKey(context, "Topway.TWUtil", virtual,
            "topway_code" to "0x%02X (%s)".format(code, name), "press" to detail)
        val carPlayKey = TopwayKey.carPlayCode(send)
        if (carPlayKey != null && CarPlayService.isActive) {
            CarPlayService.sendSteeringWheelKey(carPlayKey)
            return
        }
        if (callKeys?.onPress(code, synthetic, ROUTE) == true) return
        // No press identity: the firmware may also inject this key as a key event, and the copy must merge.
        handleClick(context, virtual, send, ROUTE)
    }

    private companion object {
        const val TWUTIL_CLASS = "android.tw.john.TWUtil"
        const val DEVICE = "/dev/tw"
        const val HANDLER_TAG = "OpenHeadunitKeyRx"
        const val ROUTE = "carkey-topway"
    }
}
