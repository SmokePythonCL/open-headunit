package com.andrerinas.openheadunit.connection

/**
 * What "Close app on disconnect" does with the end of a connection.
 *
 * Closing takes the whole process down, so it also ends whatever was bringing the link back. An
 * attempt that never became a session therefore closes nothing: a phone left in accessory mode by
 * the previous close fails its first handshake, and closing there killed the recovery on every try.
 */
internal object CloseOnDisconnectPolicy {
    enum class Action { KEEP_OPEN, CLOSE, WAIT_FOR_LINK }

    /** At [WAIT_MS] and every [RECHECK_MS] after it. */
    enum class AfterWait { LINK_IS_BACK, STILL_TRYING, CLOSE }

    /** Covers the USB path: 3 s before the rescan, up to 10 s for the accessory switch, then the handshake. */
    const val WAIT_MS = 20_000L
    const val RECHECK_MS = 5_000L

    fun decide(enabled: Boolean, hadSession: Boolean, isUserExit: Boolean, isClean: Boolean, appInUse: Boolean): Action = when {
        !enabled || !hadSession || appInUse -> Action.KEEP_OPEN
        // Somebody ended it, here or on the phone. Anything else is a link that dropped.
        isUserExit || isClean -> Action.CLOSE
        else -> Action.WAIT_FOR_LINK
    }

    fun afterWait(sessionLive: Boolean, connecting: Boolean): AfterWait = when {
        sessionLive -> AfterWait.LINK_IS_BACK
        connecting -> AfterWait.STILL_TRYING
        else -> AfterWait.CLOSE
    }
}
