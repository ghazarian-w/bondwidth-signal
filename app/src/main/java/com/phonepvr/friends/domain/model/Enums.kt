package com.phonepvr.friends.domain.model

enum class EventType {
    BIRTHDAY,
    WEDDING_ANNIVERSARY,
    CUSTOM,
}

enum class InteractionType {
    CALL,
    MEET,
    MESSAGE,

    /**
     * Contact made through Signal — a chat or a voice/video call. Deliberately
     * separate from [MESSAGE]/[CALL] so people whose staying-in-touch happens
     * over Signal get their own honest history instead of looking inactive.
     */
    SIGNAL,
    OTHER,
}

enum class EntrySource {
    MANUAL,
    CALL_LOG,

    /** Detected from a Signal notification by the notification listener. */
    SIGNAL_NOTIFICATION,
}

/** What kind of Signal activity a notification represents. */
enum class SignalKind {
    MESSAGE,
    CALL,
}

enum class CallType {
    INCOMING,
    OUTGOING,
    MISSED,
    REJECTED,

    /**
     * Turned away by the block list or call screening without ringing. Only Recents
     * reads these (CallLogReader.recentCalls(includeBlocked = true)); they never
     * reach a bond's history, stats or backups.
     */
    BLOCKED,
}

enum class ConfirmationStatus {
    PENDING,
    CONFIRMED,
    DISMISSED,
}
