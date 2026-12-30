package com.phonepvr.friends.data.signal

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.content.Intent
import android.net.Uri
import android.os.Process
import android.service.notification.StatusBarNotification
import com.phonepvr.friends.domain.model.SignalKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The extractor is the thin Android-shaped edge of the parser: it turns a
 * posted Signal notification's extras (MessagingStyle people + messages)
 * into the plain data the parser consumes. Message text is carried through
 * only so the parser can recognise Signal's missed-call system messages;
 * it is never persisted.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SignalNotificationExtractorTest {

    private val t0 = 1_700_000_000_000L
    private val lookupUri: Uri =
        Uri.parse("content://com.android.contacts/contacts/lookup/0r1-abc/42")

    private fun sbn(notification: Notification, postTime: Long = t0): StatusBarNotification =
        StatusBarNotification(
            "org.thoughtcrime.securesms",
            "org.thoughtcrime.securesms",
            7,
            "mom-thread",
            0,
            0,
            NotificationManager.IMPORTANCE_HIGH,
            notification,
            Process.myUserHandle(),
            postTime,
        )

    private fun messagingNotification(
        messages: List<Pair<String, Person>>,
    ): Notification {
        val context = RuntimeEnvironment.getApplication()
        val user = Person.Builder().setName("Me").build()
        val other = Person.Builder().setName("Mom").setUri(lookupUri.toString()).build()
        val style = Notification.MessagingStyle(user)
            .setConversationTitle("Mom")
        messages.forEach { (text, sender) ->
            style.addMessage(text, t0, if (sender.name == "Me") user else other)
        }
        val intent = PendingIntent.getActivity(
            context, 0, Intent(Intent.ACTION_VIEW), PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = Notification.Builder(context, "signal-messages")
            .setContentTitle("Mom")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentIntent(intent)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setStyle(style)
            .build()
        // The framework MessagingStyle does not populate EXTRA_PEOPLE_LIST;
        // NotificationCompat does (and Signal builds with NotificationCompat).
        // Add it by hand — user included, as compat posts it — so the
        // extractor's people-list path (and its user filtering) is exercised.
        notification.extras.putParcelableArrayList(
            Notification.EXTRA_PEOPLE_LIST,
            arrayListOf(user, other),
        )
        return notification
    }

    @Test
    fun extractsPeopleMessagesAndTitle() {
        val mom = Person.Builder().setName("Mom").setUri(lookupUri.toString()).build()
        val notification = messagingNotification(listOf("See you Saturday" to mom))

        val data = SignalNotificationExtractor.extract(sbn(notification))

        assertEquals("org.thoughtcrime.securesms", data.packageName)
        assertEquals(Notification.CATEGORY_MESSAGE, data.category)
        assertEquals("Mom", data.title)
        assertEquals(1, data.people.size)
        assertEquals(lookupUri.toString(), data.people.single().uri)
        assertEquals(1, data.messages.size)
        assertEquals("See you Saturday", data.messages.single().text)
        assertEquals(false, data.messages.single().isFromUser)
        // Note: no raw timestamp assertion — framework MessagingStyle bundles
        // don't surface a readable "timestamp" under Robolectric (reads 0),
        // so the parser's post-time fallback is what sets occurredAt below.

        // And the plain-data result parses end to end. Messages embed the
        // extracted data so a failure shows exactly what the extractor saw.
        val parsed = SignalNotificationParser.parse(data)
        assertEquals("kind (data=$data)", SignalKind.MESSAGE, parsed?.kind)
        assertEquals("lookupKey (data=$data)", "0r1-abc", parsed?.contactLookupKey)
        assertEquals("occurredAt (data=$data)", t0, parsed?.occurredAtMillis)
        assertTrue(parsed != null)
    }

    @Test
    fun ownMessagesAreFlaggedAsFromTheUser() {
        val me = Person.Builder().setName("Me").build()
        val mom = Person.Builder().setName("Mom").setUri(lookupUri.toString()).build()
        val notification = messagingNotification(listOf("hi" to mom, "on my way" to me))

        val data = SignalNotificationExtractor.extract(sbn(notification))
        assertEquals(listOf(false, true), data.messages.map { it.isFromUser })
    }
}
