package com.andrerinas.openheadunit.app

import android.content.ComponentName
import android.content.Intent
import android.os.Build

/**
 * Starts a service that promotes itself, without the deadline Android 8 to 11 attach to
 * startForegroundService where a plain start is allowed.
 *
 * Those versions kill the app when the service has not called startForeground() within 5 s, and it
 * cannot while the main thread draws the home screen: on a cold T3L that alone takes about 8 s.
 */
internal object ForegroundServiceStart {

    /** From Android 12 the system decides differently what a background start may do, so it is left alone. */
    fun triesPlainStart(sdk: Int): Boolean =
        sdk >= Build.VERSION_CODES.O && sdk < Build.VERSION_CODES.S

    fun start(
        intent: Intent,
        sdk: Int = Build.VERSION.SDK_INT,
        plain: (Intent) -> ComponentName?,
        foreground: (Intent) -> ComponentName?,
    ): ComponentName? {
        if (!triesPlainStart(sdk)) return foreground(intent)
        return try {
            plain(intent)
        } catch (e: IllegalStateException) {
            // The app is idle in the background, where only the foreground start is accepted.
            foreground(intent)
        }
    }
}
