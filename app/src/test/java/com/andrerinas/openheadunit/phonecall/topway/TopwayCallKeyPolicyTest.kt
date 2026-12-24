package com.andrerinas.openheadunit.phonecall.topway

import android.view.KeyEvent
import com.andrerinas.openheadunit.input.InputAction
import com.andrerinas.openheadunit.input.KeyCode
import com.andrerinas.openheadunit.phonecall.topway.TopwayCallKeyPolicy.Call
import com.andrerinas.openheadunit.phonecall.topway.TopwayCallKeyPolicy.Route
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TopwayCallKeyPolicyTest {

    private fun route(
        code: Int, call: Call = Call.IDLE, synthetic: Boolean = false,
        binding: InputAction? = null, live: Boolean = true,
    ) = TopwayCallKeyPolicy.route(code, synthetic, call, binding, live)

    private fun raises(route: Route, binding: InputAction? = null, live: Boolean = true, inFront: Boolean = true, code: Int = 0x18) =
        TopwayCallKeyPolicy.raises(code, route, binding, live, inFront)

    @Test
    fun `with no call the phone keys go to Android Auto`() {
        assertEquals(Route.PROJECTION, route(0x18))
        assertEquals(Route.PROJECTION, route(0x2F))
        assertEquals(listOf(KeyEvent.KEYCODE_CALL, KeyCode.KEY_TEL), TopwayCallKeyPolicy.PROJECTION_KEYS)
    }

    @Test
    fun `a call the unit knows about is answered and ended by the unit alone`() {
        assertEquals(Route.VENDOR, route(0x18, Call.RINGING))
        assertEquals(Route.VENDOR, route(0x18, Call.ACTIVE))
        assertEquals(Route.VENDOR, route(0x19, Call.RINGING))
    }

    @Test
    fun `the screen key answers a ring, and does nothing during a call`() {
        assertEquals(Route.VENDOR_ACCEPT, route(0x2F, Call.RINGING))
        assertEquals(Route.VENDOR, route(0x2F, Call.ACTIVE, synthetic = true))
        assertEquals(Route.VENDOR, route(0x2F, Call.RINGING, synthetic = true))
    }

    @Test
    fun `without a session, and on other keys, nothing changes`() {
        assertEquals(Route.PLAIN, route(0x18, live = false))
        assertEquals(Route.PLAIN, route(0x18, Call.RINGING, live = false))
        assertEquals(Route.PLAIN, route(0x05))
        assertEquals(Route.PLAIN, route(0x19))
        assertFalse(raises(Route.PLAIN, live = false))
        assertFalse(raises(Route.PLAIN, code = 0x05))
    }

    @Test
    fun `the user's binding wins, unless it asks for the same thing`() {
        assertEquals(Route.PLAIN, route(0x18, binding = InputAction.Ignore))
        assertEquals(Route.PLAIN, route(0x18, binding = InputAction.AaKey(KeyEvent.KEYCODE_HOME)))
        assertEquals(Route.PROJECTION, route(0x18, binding = InputAction.AaKey(KeyCode.KEY_TEL)))
        assertEquals(Route.VENDOR, route(0x18, Call.RINGING, binding = InputAction.AaKey(KeyEvent.KEYCODE_CALL)))
        assertEquals(Route.PROJECTION, route(0x18, binding = InputAction.None))
    }

    @Test
    fun `the projection comes back over the unit's phone screen`() {
        assertTrue(raises(Route.PROJECTION, inFront = false))
        assertTrue(raises(Route.VENDOR))
        assertTrue(raises(Route.PLAIN, binding = InputAction.AaKey(KeyEvent.KEYCODE_HOME)))
        // Answered from another app: that app was in front, not the projection.
        assertFalse(raises(Route.VENDOR, inFront = false))
        assertFalse(raises(Route.PLAIN, binding = InputAction.Ignore))
    }

    @Test
    fun `every reported call ends idle`() {
        assertEquals(Call.RINGING, TopwayCallKeyPolicy.CALL_ACTIONS["action.bt.AIOS_INCOMING_RINGING"])
        assertEquals(Call.ACTIVE, TopwayCallKeyPolicy.CALL_ACTIONS["action.bt.AIOS_OUTGOING_RINGING"])
        assertEquals(2, TopwayCallKeyPolicy.CALL_ACTIONS.count { it.value == Call.IDLE })
    }
}
