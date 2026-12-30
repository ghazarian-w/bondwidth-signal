package com.phonepvr.friends.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SignalContactRuleTest {

    private val hour = 60L * 60 * 1000

    @Test
    fun burstWindowIsThreeHours() {
        assertEquals(3 * hour, SignalContactRule.BURST_WINDOW_MILLIS)
    }

    @Test
    fun noPreviousSignalContact_isNeverWithinBurst() {
        assertFalse(SignalContactRule.isWithinBurst(null, 1_000L))
    }

    @Test
    fun eventsInsideTheWindow_areWithinBurst() {
        assertTrue(SignalContactRule.isWithinBurst(0L, 0L))
        assertTrue(SignalContactRule.isWithinBurst(0L, 1L))
        assertTrue(SignalContactRule.isWithinBurst(0L, 3 * hour - 1))
    }

    @Test
    fun anEventExactlyAtTheWindowEdge_isNotWithinBurst() {
        assertFalse(SignalContactRule.isWithinBurst(0L, 3 * hour))
        assertFalse(SignalContactRule.isWithinBurst(0L, 3 * hour + 1))
        assertFalse(SignalContactRule.isWithinBurst(0L, 24 * hour))
    }

    @Test
    fun anOutOfOrderEventBeforeTheLastContact_isWithinBurst() {
        // A delayed/replayed notification timestamped before the last logged
        // Signal contact belongs to the same episode (or an older one), so it
        // must not log a second entry behind the first one's back.
        assertTrue(SignalContactRule.isWithinBurst(10 * hour, 9 * hour))
        assertTrue(SignalContactRule.isWithinBurst(10 * hour, 0L))
    }

    @Test
    fun incomingMessages_countAsContact() {
        assertTrue(SignalContactRule.countsAsContact(SignalKind.MESSAGE, null))
        assertTrue(SignalContactRule.countsAsContact(SignalKind.MESSAGE, CallType.MISSED))
    }

    @Test
    fun signalCalls_followTheCallContactRule() {
        // The listener sees a Signal call only while it rings, so duration is
        // always unknown there: like a pre-history call-log entry, it cannot
        // prove a conversation happened and must not move the cadence clock.
        assertFalse(SignalContactRule.countsAsContact(SignalKind.CALL, CallType.INCOMING))
        assertFalse(SignalContactRule.countsAsContact(SignalKind.CALL, CallType.MISSED))
        assertFalse(SignalContactRule.countsAsContact(SignalKind.CALL, null))
        // If a future path supplies a duration, a real conversation counts.
        assertTrue(SignalContactRule.countsAsContact(SignalKind.CALL, CallType.INCOMING, 30L))
        assertFalse(SignalContactRule.countsAsContact(SignalKind.CALL, CallType.INCOMING, 2L))
    }
}
