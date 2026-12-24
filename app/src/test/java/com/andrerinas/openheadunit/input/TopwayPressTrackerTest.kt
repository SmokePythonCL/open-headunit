package com.andrerinas.openheadunit.input

import com.andrerinas.openheadunit.input.TopwayPressTracker.Press
import org.junit.Assert.assertEquals
import org.junit.Test

class TopwayPressTrackerTest {

    /** Plays messages (at, code) and runs the timer whenever the tracker asked for it, as the receiver does. */
    private fun play(vararg messages: Pair<Long, Int>): List<Press> {
        val tracker = TopwayPressTracker()
        val out = mutableListOf<Press>()
        for ((at, code) in messages) {
            generateSequence { tracker.nextCheckAtMs()?.takeIf { it <= at } }
                .forEach { due -> tracker.onTimer(due)?.let { out += it } }
            out += tracker.onMessage(code, at)
        }
        generateSequence { tracker.nextCheckAtMs() }.forEach { due -> tracker.onTimer(due)?.let { out += it } }
        return out
    }

    @Test
    fun `one message is a short press`() {
        assertEquals(listOf(Press(0x05, false)), play(1_000L to 0x05))
    }

    @Test
    fun `the doubled message of a quick press is one short press`() {
        assertEquals(listOf(Press(0x05, false)), play(1_000L to 0x05, 1_033L to 0x05))
    }

    @Test
    fun `a held button is one long press, however long it is held`() {
        val held = (0..15).map { 1_000L + it * 200L to 0x07 }.toTypedArray()
        assertEquals(listOf(Press(0x07, true)), play(*held))
    }

    @Test
    fun `two separate presses are two short presses`() {
        assertEquals(listOf(Press(0x05, false), Press(0x05, false)), play(1_000L to 0x05, 1_500L to 0x05))
    }

    @Test
    fun `another button ends the press before it`() {
        assertEquals(listOf(Press(0x05, false), Press(0x06, false)), play(1_000L to 0x05, 1_100L to 0x06))
    }

    @Test
    fun `a late timer does not turn a released button into a long press`() {
        val tracker = TopwayPressTracker()
        tracker.onMessage(0x07, 1_000L)
        assertEquals(Press(0x07, false), tracker.onTimer(1_700L))
    }
}
