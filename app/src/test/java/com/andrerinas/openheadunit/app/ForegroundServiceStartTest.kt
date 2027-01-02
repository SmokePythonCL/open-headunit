package com.andrerinas.openheadunit.app

import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Test

class ForegroundServiceStartTest {
    private val calls = mutableListOf<String>()

    private fun start(sdk: Int, refusePlain: Boolean = false) {
        ForegroundServiceStart.start(
            Intent(),
            sdk,
            plain = {
                calls += "plain"
                if (refusePlain) throw IllegalStateException("app is in background")
                null
            },
            foreground = { calls += "foreground"; null },
        )
    }

    @Test fun `Android 8 to 11 start without the deadline`() {
        listOf(26, 27, 28, 29, 30).forEach { start(it) }
        assertEquals(List(5) { "plain" }, calls)
    }

    @Test fun `a refused plain start falls back to the foreground one`() {
        start(27, refusePlain = true)
        assertEquals(listOf("plain", "foreground"), calls)
    }

    @Test fun `other versions keep the foreground start`() {
        listOf(25, 31, 36).forEach { start(it) }
        assertEquals(List(3) { "foreground" }, calls)
    }
}
