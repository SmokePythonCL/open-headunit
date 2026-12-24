package com.andrerinas.openheadunit.phonecall.topway

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.aap.AapProjectionActivity
import com.andrerinas.openheadunit.aap.AapService
import com.andrerinas.openheadunit.connection.CommManager
import com.andrerinas.openheadunit.input.TopwayKey
import com.andrerinas.openheadunit.phonecall.topway.TopwayCallKeyPolicy.Call
import com.andrerinas.openheadunit.phonecall.topway.TopwayCallKeyPolicy.Route
import com.andrerinas.openheadunit.utils.AppLog

/** Runs [TopwayCallKeyPolicy] for the Topway key receiver, which owns the key thread. */
class TopwayCallKeys(private val context: Context, private val handler: Handler) {

    private var call = Call.IDLE

    private val callReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val next = TopwayCallKeyPolicy.CALL_ACTIONS[intent.action] ?: return
            if (next != call) AppLog.i("TopwayCallKeys: com.tw.bt call $call -> $next")
            call = next
        }
    }

    fun start() {
        val filter = IntentFilter().apply { TopwayCallKeyPolicy.CALL_ACTIONS.keys.forEach(::addAction) }
        ContextCompat.registerReceiver(context, callReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
    }

    fun stop() {
        handler.removeCallbacksAndMessages(this)
        runCatching { context.unregisterReceiver(callReceiver) }
    }

    /** True when the press was dealt with here, false when it goes on like any other key. */
    fun onPress(code: Int, synthetic: Boolean, source: String): Boolean {
        val app = App.provide(context)
        if (app.carKeysManager.isLearning) return false
        val live = isSessionLive()
        val binding = app.settings.keyBindings[TopwayKey.toKeyCode(code)]
        val route = TopwayCallKeyPolicy.route(code, synthetic, call, binding, live)
        if (TopwayCallKeyPolicy.raises(code, route, binding, live, AapProjectionActivity.isForeground)) scheduleRaise()
        if (route == Route.PLAIN) return false
        AppLog.i("TopwayCallKeys: key 0x%02X, com.tw.bt call %s -> %s".format(code, call, route))
        when (route) {
            Route.PROJECTION -> TopwayCallKeyPolicy.PROJECTION_KEYS.forEach { key ->
                app.commManager.sendLogicalKey(key, true, source = source)
                app.commManager.sendLogicalKey(key, false, source = source)
            }
            Route.VENDOR_ACCEPT -> context.sendBroadcast(
                Intent(TopwayCallKeyPolicy.ACTION_ACCEPT).setPackage(TopwayCallKeyPolicy.VENDOR_PACKAGE))
            else -> Unit
        }
        return true
    }

    private fun isSessionLive(): Boolean =
        App.provide(context).commManager.connectionState.value is CommManager.ConnectionState.TransportStarted

    private fun scheduleRaise() {
        handler.removeCallbacksAndMessages(this)
        val now = SystemClock.uptimeMillis()
        TopwayCallKeyPolicy.RAISE_CHECKS_MS.forEach { handler.postAtTime(::raiseIfCovered, this, now + it) }
    }

    private fun raiseIfCovered() {
        if (AapProjectionActivity.isForeground || !isSessionLive()) return
        AppLog.i("TopwayCallKeys: the unit's phone screen is over the projection, raising it")
        context.sendBroadcast(Intent(AapService.ACTION_RAISE_PROJECTION).setPackage(context.packageName))
    }
}
