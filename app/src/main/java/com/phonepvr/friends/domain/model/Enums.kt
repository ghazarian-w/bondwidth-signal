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

    /**
     * Contact made through Discord — a direct-message chat. Deliberately
     * separate from [MESSAGE] for the same reason as [SIGNAL]: for some
     * people Discord is where staying in touch happens, and the history
     * should say so honestly. (Server/channel chatter is not recorded;
     * only direct messages between the user and one other person.)
     */
    DISCORD,
    OTHER,
}

enum class EntrySource {
    MANUAL,
    CALL_LOG,

    /** Detected from a Signal notification by the notification listener. */
    SIGNAL_NOTIFICATION,

    /** Detected from a Discord direct-message notification by the listener. */
    DISCORD_NOTIFICATION,

    /**
     * Detected from the device SMS inbox by the SMS sync objects
     * (type stays [InteractionType.MESSAGE]; the source records provenance).
     */
    SMS_NOTIFICATION,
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
