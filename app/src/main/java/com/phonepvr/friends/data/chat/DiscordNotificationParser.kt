package com.phonepvr.friends.data.chat

/**
 * A Discord direct message reduced to the one fact Bondwidth wants: a tracked
 * person wrote to the user, at [occurredAtMillis]. Discord notifications carry
 * no contact URI (Discord handles are not address-book contacts), so the
 * [displayName] is all the repository gets — it resolves the bond by display
 * name or by a recorded chat alias (see BondNameMatcher).
 */
data class ParsedDiscordNotification(
    val occurredAtMillis: Long,
    val displayName: String,
    /**
     * Stable across redeliveries of the same notification post, distinct for
     * the next message in the same conversation. Stored in the timeline's
     * unique dedupe column (see TimelineEntryEntity).
     */
    val dedupeKey: String,
)

/**
 * Decides which posted Discord notifications represent contact with a bond.
 *
 * Discord has no public API for this either; like Signal, it posts a
 * MessagingStyle notification for each incoming direct message, and that
 * notification's metadata (sender name, conversation shape, timestamps) is
 * the only sanctioned signal a third-party app gets. Message text is never
 * read here beyond what the extractor already lifted out, and never stored.
 *
 * Deliberately ignored: group DMs and server channels (a channel is not a
 * bond — channel conversations are titled with the channel name, e.g.
 * "#general", which is also the guard against a server mention slipping
 * through), Discord's summary notifications, friend-request/reaction
 * notifications (those carry no MessagingStyle messages, so they fail the
 * messages check), and the user's own sends echoed back when Discord reposts
 * the thread. Unlike Signal, no notification *category* filter is applied:
 * Discord does not reliably set one, so the MessagingStyle shape itself is
 * the gate.
 */
object DiscordNotificationParser {

    const val PACKAGE = "com.discord"

    fun parse(data: ChatNotificationData): ParsedDiscordNotification? {
        if (data.packageName != PACKAGE) return null
        if (data.isGroupSummary || data.isOngoing) return null
        if (data.isGroupConversation || data.people.size > 1) return null

        val latest = data.messages.maxByOrNull { it.timestampMillis } ?: return null
        if (latest.isFromUser) return null

        // A server channel titles its conversation with the channel name.
        // Rejecting those keeps a message someone sent in a public channel
        // from counting as direct contact with them.
        val title = data.title?.trim().orEmpty()
        if (title.startsWith("#")) return null

        val displayName = listOfNotNull(
            latest.senderName,
            data.people.firstOrNull()?.name,
            title.takeIf { it.isNotBlank() },
        ).firstOrNull { it.isNotBlank() }?.trim() ?: return null

        val occurredAt = if (latest.timestampMillis > 0L) {
            latest.timestampMillis
        } else {
            data.postTimeMillis
        }
        if (occurredAt <= 0L) return null

        return ParsedDiscordNotification(
            occurredAtMillis = occurredAt,
            displayName = displayName,
            dedupeKey = "discord:${data.notificationKey}:$occurredAt",
        )
    }
}
