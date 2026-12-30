package com.phonepvr.friends.data.signal

import com.phonepvr.friends.domain.model.CallType
import com.phonepvr.friends.domain.model.SignalKind

/**
 * A Signal notification reduced to the one fact Bondwidth wants: a tracked
 * person was in contact, at [occurredAtMillis], via a message or a call.
 * Identifiers are whichever the notification carried (contact lookup key,
 * contact id, display name) for the repository to resolve against bonds.
 */
data class ParsedSignalNotification(
    val kind: SignalKind,
    val occurredAtMillis: Long,
    val contactLookupKey: String?,
    val contactId: Long?,
    val displayName: String?,
    /** Set for [SignalKind.CALL]; null for messages. */
    val callDirection: CallType?,
    /**
     * Stable across redeliveries of the same notification post, distinct for
     * the next message in the same conversation. Stored in the timeline's
     * unique dedupe column (see TimelineEntryEntity).
     */
    val dedupeKey: String,
)

/**
 * Decides which posted notifications represent contact with a bond.
 *
 * Signal has no public API and keeps its database encrypted inside its own
 * sandbox, so the only sanctioned signal a third-party app gets is the
 * notification Signal itself posts for incoming activity. This parser reads
 * just enough of that notification to attribute it: package, category,
 * conversation shape (1:1 vs group), the other person's contact URI/name,
 * and message timestamps. Message *text* is consulted only to recognise
 * Signal's missed-call system messages — and never stored.
 *
 * Deliberately ignored: group chats (a group is not a bond), the user's own
 * sends echoed back after a quick-reply (Signal posts no notification for
 * them, but reposts the thread, newest message last), summary/service
 * notifications, and anything that cannot be attributed to a named person.
 */
object SignalNotificationParser {

    /** Signal, plus Molly (the Signal fork) whose notifications are shaped the same. */
    val SUPPORTED_PACKAGES: Set<String> = setOf(
        "org.thoughtcrime.securesms",
        "im.molly.app",
    )

    // android.app.Notification.CATEGORY_MESSAGE / CATEGORY_CALL values, kept
    // as literals so this file stays Android-free. Note CATEGORY_MESSAGE is
    // "msg", not "message" — the extractor integration test caught that.
    private const val CATEGORY_MESSAGE = "msg"
    private const val CATEGORY_CALL = "call"

    /**
     * Signal's own missed-call system phrasing, in English. Signal localises
     * these strings, so other locales fall through to MESSAGE — a missed call
     * counted as a message is a smaller error than a friend's text about a
     * missed call being filed as a call, hence the exact-match list.
     */
    private val MISSED_CALL_TEXTS: Set<String> = setOf(
        "missed call",
        "missed voice call",
        "missed video call",
    )

    fun parse(data: SignalNotificationData): ParsedSignalNotification? {
        if (data.packageName !in SUPPORTED_PACKAGES) return null
        if (data.isGroupSummary || data.isOngoing) return null
        if (data.isGroupConversation || data.people.size > 1) return null

        val latest = data.messages.maxByOrNull { it.timestampMillis }
        if (latest?.isFromUser == true) return null

        val isCallCategory = data.category == CATEGORY_CALL
        if (!isCallCategory && data.category != null && data.category != CATEGORY_MESSAGE) {
            return null
        }

        val contact = extractContact(data, latest) ?: return null

        val missedCall = !isCallCategory && latest?.text.isMissedCallSystemText()
        val kind = if (isCallCategory || missedCall) SignalKind.CALL else SignalKind.MESSAGE
        val occurredAt = when {
            kind == SignalKind.CALL && !missedCall -> data.postTimeMillis
            latest != null && latest.timestampMillis > 0L -> latest.timestampMillis
            else -> data.postTimeMillis
        }
        if (occurredAt <= 0L) return null

        val direction = when {
            kind != SignalKind.CALL -> null
            missedCall -> CallType.MISSED
            else -> CallType.INCOMING
        }
        val keyPrefix = if (kind == SignalKind.CALL) "signal-call" else "signal"
        return ParsedSignalNotification(
            kind = kind,
            occurredAtMillis = occurredAt,
            contactLookupKey = contact.lookupKey,
            contactId = contact.contactId,
            displayName = contact.displayName,
            callDirection = direction,
            dedupeKey = "$keyPrefix:${data.notificationKey}:$occurredAt",
        )
    }

    private data class Contact(
        val lookupKey: String?,
        val contactId: Long?,
        val displayName: String?,
    )

    /**
     * The other participant, identified however the notification allows:
     * contact URI first (lookup key is stable across renames), then the
     * latest sender, then the conversation title. Returns null when nothing
     * attributable is present (e.g. Signal's "No name or message" mode).
     */
    private fun extractContact(data: SignalNotificationData, latest: SignalMessageRef?): Contact? {
        val uri = data.people.firstNotNullOfOrNull { it.uri } ?: latest?.senderUri
        val (lookupKey, contactId) = parseContactUri(uri)
        val displayName = listOfNotNull(
            latest?.takeIf { !it.isFromUser }?.senderName,
            data.people.firstOrNull()?.name,
            data.title,
        ).firstOrNull { it.isNotBlank() }
        if (lookupKey == null && contactId == null && displayName == null) return null
        return Contact(lookupKey, contactId, displayName)
    }

    /**
     * Pulls (lookupKey, contactId) out of a contacts URI:
     * `content://com.android.contacts/contacts/lookup/<lookupKey>/<id>`, or a
     * plain `.../contacts/<id>` when no lookup segment is present.
     */
    private fun parseContactUri(uri: String?): Pair<String?, Long?> {
        if (uri.isNullOrBlank()) return null to null
        val segments = uri.split('/').filter { it.isNotEmpty() }
        val lookupIndex = segments.indexOf("lookup")
        if (lookupIndex >= 0) {
            return segments.getOrNull(lookupIndex + 1) to
                segments.getOrNull(lookupIndex + 2)?.toLongOrNull()
        }
        return null to segments.lastOrNull()?.toLongOrNull()
    }

    private fun String?.isMissedCallSystemText(): Boolean {
        if (this == null) return false
        val normalized = trim().trimEnd('.', '!').lowercase()
        return normalized in MISSED_CALL_TEXTS
    }
}
