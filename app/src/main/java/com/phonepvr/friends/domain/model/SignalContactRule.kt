package com.phonepvr.friends.domain.model

/**
 * Whether a detected Signal interaction counts as "staying in touch" with a
 * bond, and how detected interactions are coalesced — the Signal analogue of
 * [CallContactRule] for call-log entries.
 *
 * Signal reposts a conversation's notification for every incoming message,
 * so one timeline row per message would inflate counts and drown the history.
 * Instead, an automatic entry is written at most once per
 * [BURST_WINDOW_MILLIS] per person: messages inside the window are the same
 * conversation episode as the last logged Signal contact.
 */
object SignalContactRule {

    const val BURST_WINDOW_MILLIS: Long = 3L * 60L * 60L * 1000L

    /**
     * True when [occurredAt] falls inside the burst window opened by
     * [lastSignalContactAt] (the latest logged Signal contact, from any
     * source). An event timestamped *before* the last logged contact is also
     * inside the burst: it is a delayed or replayed delivery of that same
     * episode, not a new one.
     */
    fun isWithinBurst(lastSignalContactAt: Long?, occurredAt: Long): Boolean =
        lastSignalContactAt != null &&
            occurredAt - lastSignalContactAt < BURST_WINDOW_MILLIS

    /**
     * Whether an interaction of [kind] moves the cadence clock.
     *
     * Messages always count — receiving one is exactly the staying-in-touch
     * this feature tracks. Calls follow [CallContactRule]: the notification
     * listener only sees a call while it rings, so duration is unknown and a
     * ringing (or missed) Signal call does not count; a path that later
     * supplies a real duration gets the same 3-second conversation bar as
     * phone calls.
     */
    fun countsAsContact(kind: SignalKind, direction: CallType?, durationSeconds: Long? = null): Boolean =
        when (kind) {
            SignalKind.MESSAGE -> true
            SignalKind.CALL -> CallContactRule.countsAsContact(direction, durationSeconds)
        }
}
