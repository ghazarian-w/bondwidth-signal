package com.phonepvr.friends.data.signal

/**
 * Plain-data snapshot of a posted notification, extracted from Android's
 * notification extras by [SignalNotificationExtractor]. Keeping this shape
 * Android-free lets [SignalNotificationParser] stay pure Kotlin and run in
 * plain JVM tests.
 *
 * [SignalMessageRef.text] exists only so the parser can recognise Signal's
 * own missed-call system messages. It is never stored: Bondwidth records
 * who contacted the user and when, never what they said.
 */
data class SignalNotificationData(
    val packageName: String,
    /** StatusBarNotification.key — stable across reposts of the same notification. */
    val notificationKey: String,
    val postTimeMillis: Long,
    /** Notification.category (e.g. "message", "call"), or null when unset. */
    val category: String?,
    val isGroupSummary: Boolean,
    val isOngoing: Boolean,
    /** MessagingStyle group conversation (a group chat, not a person). */
    val isGroupConversation: Boolean,
    /** Conversation title, falling back to the notification title. */
    val title: String?,
    /** People the notification relates to (1:1 chats have exactly one). */
    val people: List<SignalPersonRef>,
    val messages: List<SignalMessageRef>,
)

data class SignalPersonRef(
    /** Contact lookup/content URI when the posting app supplies one, else null. */
    val uri: String?,
    val name: String?,
)

data class SignalMessageRef(
    val timestampMillis: Long,
    val text: String?,
    val senderName: String?,
    /** Contact URI of the sender when supplied; null in name-only privacy mode. */
    val senderUri: String?,
    /** True for messages sent by the user (e.g. a quick-reply echo). */
    val isFromUser: Boolean,
)
