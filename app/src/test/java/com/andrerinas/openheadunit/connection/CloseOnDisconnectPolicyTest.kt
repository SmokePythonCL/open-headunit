package com.andrerinas.openheadunit.connection

import com.andrerinas.openheadunit.connection.CloseOnDisconnectPolicy.Action
import com.andrerinas.openheadunit.connection.CloseOnDisconnectPolicy.AfterWait
import org.junit.Assert.assertEquals
import org.junit.Test

class CloseOnDisconnectPolicyTest {
    private fun decide(
        enabled: Boolean = true, hadSession: Boolean = true, isUserExit: Boolean = false,
        isClean: Boolean = false, appInUse: Boolean = false,
    ) = CloseOnDisconnectPolicy.decide(enabled, hadSession, isUserExit, isClean, appInUse)

    @Test fun `a session somebody ended closes the app`() {
        assertEquals(Action.CLOSE, decide(isUserExit = true))
        assertEquals(Action.CLOSE, decide(isClean = true))
    }

    @Test fun `a dropped link waits first`() {
        assertEquals(Action.WAIT_FOR_LINK, decide())
    }

    @Test fun `an attempt that never became a session closes nothing`() {
        assertEquals(Action.KEEP_OPEN, decide(hadSession = false))
        assertEquals(Action.KEEP_OPEN, decide(hadSession = false, isUserExit = true))
    }

    @Test fun `off or in use keeps the app open`() {
        assertEquals(Action.KEEP_OPEN, decide(enabled = false, isUserExit = true))
        assertEquals(Action.KEEP_OPEN, decide(appInUse = true, isUserExit = true))
        assertEquals(Action.KEEP_OPEN, decide(appInUse = true))
    }

    @Test fun `the wait ends by what the link did`() {
        assertEquals(AfterWait.LINK_IS_BACK, CloseOnDisconnectPolicy.afterWait(sessionLive = true, connecting = true))
        assertEquals(AfterWait.STILL_TRYING, CloseOnDisconnectPolicy.afterWait(sessionLive = false, connecting = true))
        assertEquals(AfterWait.CLOSE, CloseOnDisconnectPolicy.afterWait(sessionLive = false, connecting = false))
    }
}
