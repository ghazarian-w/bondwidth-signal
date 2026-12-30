package com.phonepvr.friends.data.signal

import com.phonepvr.friends.domain.model.CallType
import com.phonepvr.friends.domain.model.SignalKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SignalNotificationParserTest {

    private val signalPkg = "org.thoughtcrime.securesms"
    private val lookupUri = "content://com.android.contacts/contacts/lookup/0r1-abc/42"
    private val t0 = 1_700_000_000_000L

    private fun incoming(
        text: String? = "See you Saturday",
        at: Long = t0,
        senderName: String? = "Mom",
        senderUri: String? = lookupUri,
    ) = SignalMessageRef(
        timestampMillis = at,
        text = text,
        senderName = senderName,
        senderUri = senderUri,
        isFromUser = false,
    )

    private fun data(
        packageName: String = signalPkg,
        // Notification.CATEGORY_MESSAGE's actual value is "msg", not "message".
        category: String? = "msg",
        isGroupSummary: Boolean = false,
        isOngoing: Boolean = false,
        isGroupConversation: Boolean = false,
        title: String? = "Mom",
        people: List<SignalPersonRef> = listOf(SignalPersonRef(lookupUri, "Mom")),
        messages: List<SignalMessageRef> = listOf(incoming()),
        postTimeMillis: Long = t0,
        notificationKey: String = "0|org.thoughtcrime.securesms|7|null",
    ) = SignalNotificationData(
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
    fun plainIncomingMessage_parsesToSignalMessageWithContactLookup() {
        val parsed = SignalNotificationParser.parse(data())
        assertEquals(SignalKind.MESSAGE, parsed?.kind)
        assertEquals(t0, parsed?.occurredAtMillis)
        assertEquals("0r1-abc", parsed?.contactLookupKey)
        assertEquals(42L, parsed?.contactId)
        assertEquals(null, parsed?.callDirection)
        assertEquals("signal:0|org.thoughtcrime.securesms|7|null:$t0", parsed?.dedupeKey)
    }

    @Test
    fun latestMessageWins_andItsTimestampIsTheContactTime() {
        val parsed = SignalNotificationParser.parse(
            data(
                messages = listOf(
                    incoming(text = "hi", at = t0),
                    incoming(text = "you there?", at = t0 + 60_000),
                ),
                postTimeMillis = t0 + 120_000,
            ),
        )
        assertEquals(t0 + 60_000, parsed?.occurredAtMillis)
    }

    @Test
    fun messagesFromOtherApps_areIgnored() {
        assertNull(SignalNotificationParser.parse(data(packageName = "com.whatsapp")))
        assertNull(SignalNotificationParser.parse(data(packageName = "org.telegram.messenger")))
    }

    @Test
    fun mollyNotifications_areAcceptedAsSignal() {
        val parsed = SignalNotificationParser.parse(data(packageName = "im.molly.app"))
        assertEquals(SignalKind.MESSAGE, parsed?.kind)
    }

    @Test
    fun groupSummariesAndOngoingServiceNotifications_areIgnored() {
        assertNull(SignalNotificationParser.parse(data(isGroupSummary = true)))
        assertNull(SignalNotificationParser.parse(data(isOngoing = true)))
    }

    @Test
    fun groupConversations_areIgnored() {
        assertNull(SignalNotificationParser.parse(data(isGroupConversation = true)))
        assertNull(
            SignalNotificationParser.parse(
                data(
                    people = listOf(
                        SignalPersonRef(lookupUri, "Mom"),
                        SignalPersonRef("content://com.android.contacts/contacts/lookup/0x2/7", "Dad"),
                    ),
                ),
            ),
        )
    }

    @Test
    fun echoesOfTheUsersOwnMessages_areIgnored() {
        val ownEcho = SignalMessageRef(
            timestampMillis = t0,
            text = "on my way",
            senderName = "Me",
            senderUri = null,
            isFromUser = true,
        )
        assertNull(SignalNotificationParser.parse(data(messages = listOf(incoming(at = t0 - 1000), ownEcho))))
    }

    @Test
    fun nonMessageCategories_areIgnored() {
        assertNull(SignalNotificationParser.parse(data(category = "reminder")))
        assertNull(SignalNotificationParser.parse(data(category = "status")))
    }

    @Test
    fun unattributableNotifications_areIgnored() {
        assertNull(
            SignalNotificationParser.parse(
                data(
                    title = null,
                    people = emptyList(),
                    messages = listOf(incoming(senderName = null, senderUri = null)),
                ),
            ),
        )
    }

    @Test
    fun nameOnlyPrivacyMode_stillAttributesByTitle() {
        // Signal's "Name only" mode hides message text but still posts the
        // conversation title and the sender Person.
        val parsed = SignalNotificationParser.parse(
            data(
                title = "Mom",
                people = listOf(SignalPersonRef(null, "Mom")),
                messages = listOf(incoming(text = null, senderName = "Mom", senderUri = null)),
            ),
        )
        assertEquals(SignalKind.MESSAGE, parsed?.kind)
        assertEquals(null, parsed?.contactLookupKey)
        assertEquals("Mom", parsed?.displayName)
    }

    @Test
    fun contactIdsWithoutLookupKeys_areParsed() {
        val parsed = SignalNotificationParser.parse(
            data(
                people = listOf(SignalPersonRef("content://com.android.contacts/contacts/43", "Mom")),
                messages = listOf(incoming(senderUri = "content://com.android.contacts/contacts/43")),
            ),
        )
        assertEquals(null, parsed?.contactLookupKey)
        assertEquals(43L, parsed?.contactId)
    }

    @Test
    fun ringingCallNotifications_parseAsIncomingCalls() {
        val parsed = SignalNotificationParser.parse(
            data(
                category = "call",
                messages = emptyList(),
                postTimeMillis = t0 + 5_000,
            ),
        )
        assertEquals(SignalKind.CALL, parsed?.kind)
        assertEquals(CallType.INCOMING, parsed?.callDirection)
        assertEquals(t0 + 5_000, parsed?.occurredAtMillis)
        assertTrue(parsed?.dedupeKey?.startsWith("signal-call:") == true)
    }

    @Test
    fun missedCallSystemMessages_parseAsMissedCallsNotMessages() {
        val parsed = SignalNotificationParser.parse(
            data(messages = listOf(incoming(text = "Missed voice call"))),
        )
        assertEquals(SignalKind.CALL, parsed?.kind)
        assertEquals(CallType.MISSED, parsed?.callDirection)
    }

    @Test
    fun aRealMessageThatMerelyMentionsAMissedCall_staysAMessage() {
        // Only Signal's own system phrasing counts — a friend texting the
        // words is still a message from that friend.
        val parsed = SignalNotificationParser.parse(
            data(messages = listOf(incoming(text = "Sorry I missed your call yesterday!"))),
        )
        assertEquals(SignalKind.MESSAGE, parsed?.kind)
    }
}
