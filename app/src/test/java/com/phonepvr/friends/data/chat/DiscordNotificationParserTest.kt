package com.phonepvr.friends.data.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DiscordNotificationParserTest {

    private val t0 = 1_700_000_000_000L

    private fun incoming(
        at: Long = t0,
        senderName: String? = "alice.42",
        isFromUser: Boolean = false,
    ) = ChatMessageRef(
        timestampMillis = at,
        text = "you up?",
        senderName = senderName,
        senderUri = null,
        isFromUser = isFromUser,
    )

    private fun data(
        packageName: String = DiscordNotificationParser.PACKAGE,
        category: String? = null,
        isGroupSummary: Boolean = false,
        isOngoing: Boolean = false,
        isGroupConversation: Boolean = false,
        title: String? = "alice.42",
        people: List<ChatPersonRef> = listOf(ChatPersonRef(uri = null, name = "alice.42")),
        messages: List<ChatMessageRef> = listOf(incoming()),
        postTimeMillis: Long = t0,
        notificationKey: String = "0|com.discord|7|null|1001",
    ) = ChatNotificationData(
        packageName = packageName,
        notificationKey = notificationKey,
        postTimeMillis = postTimeMillis,
        category = category,
        isGroupSummary = isGroupSummary,
        isOngoing = isOngoing,
        isGroupConversation = isGroupConversation,
        title = title,
        people = people,
        messages = messages,
    )

    @Test
    fun plainDirectMessage_parsesSenderNameAndTimestamp() {
        val parsed = DiscordNotificationParser.parse(data())
        assertEquals("alice.42", parsed?.displayName)
        assertEquals(t0, parsed?.occurredAtMillis)
        assertEquals("discord:0|com.discord|7|null|1001:$t0", parsed?.dedupeKey)
    }

    @Test
    fun notificationsFromOtherApps_areIgnored() {
        assertNull(DiscordNotificationParser.parse(data(packageName = "org.thoughtcrime.securesms")))
        assertNull(DiscordNotificationParser.parse(data(packageName = "com.whatsapp")))
    }

    @Test
    fun groupConversations_areIgnored() {
        assertNull(DiscordNotificationParser.parse(data(isGroupConversation = true)))
        assertNull(
            DiscordNotificationParser.parse(
                data(
                    people = listOf(
                        ChatPersonRef(uri = null, name = "alice.42"),
                        ChatPersonRef(uri = null, name = "bob"),
                    ),
                ),
            ),
        )
    }

    @Test
    fun serverChannelNotifications_areIgnored() {
        // Channel conversations are titled with the channel name.
        assertNull(DiscordNotificationParser.parse(data(title = "#general")))
    }

    @Test
    fun groupSummariesAndOngoing_areIgnored() {
        assertNull(DiscordNotificationParser.parse(data(isGroupSummary = true)))
        assertNull(DiscordNotificationParser.parse(data(isOngoing = true)))
    }

    @Test
    fun notificationsWithoutMessages_areIgnored() {
        // Friend requests, reactions and similar carry no MessagingStyle thread.
        assertNull(DiscordNotificationParser.parse(data(messages = emptyList())))
    }

    @Test
    fun ownEchoLatestMessage_isIgnored() {
        val own = incoming(at = t0 + 60_000, isFromUser = true, senderName = "me")
        assertNull(
            DiscordNotificationParser.parse(
                data(messages = listOf(incoming(), own)),
            ),
        )
    }

    @Test
    fun latestMessageWins() {
        val parsed = DiscordNotificationParser.parse(
            data(
                messages = listOf(
                    incoming(at = t0),
                    incoming(at = t0 + 60_000, senderName = "alice.42"),
                ),
                postTimeMillis = t0 + 120_000,
            ),
        )
        assertEquals(t0 + 60_000, parsed?.occurredAtMillis)
    }

    @Test
    fun fallsBackToPostTimeWhenMessageTimestampMissing() {
        val parsed = DiscordNotificationParser.parse(
            data(
                messages = listOf(incoming(at = 0L)),
                postTimeMillis = t0 + 5_000,
            ),
        )
        assertEquals(t0 + 5_000, parsed?.occurredAtMillis)
    }

    @Test
    fun fallsBackToPeopleThenTitleForDisplayName() {
        val noSender = DiscordNotificationParser.parse(
            data(messages = listOf(incoming(senderName = null))),
        )
        assertEquals("alice.42", noSender?.displayName)

        val titleOnly = DiscordNotificationParser.parse(
            data(
                messages = listOf(incoming(senderName = null)),
                people = emptyList(),
                title = "alice.42",
            ),
        )
        assertEquals("alice.42", titleOnly?.displayName)
    }

    @Test
    fun unattributableNotifications_areIgnored() {
        assertNull(
            DiscordNotificationParser.parse(
                data(
                    messages = listOf(incoming(senderName = null)),
                    people = emptyList(),
                    title = null,
                ),
            ),
        )
    }
}
