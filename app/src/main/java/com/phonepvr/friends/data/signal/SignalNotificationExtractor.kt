package com.phonepvr.friends.data.signal

import android.app.Notification
import android.os.Build
import android.os.Bundle
import android.service.notification.StatusBarNotification

/**
 * Maps a posted [StatusBarNotification] to the plain [SignalNotificationData]
 * the parser consumes. This is the only Android-shaped code in the feature:
 * everything downstream (parsing, matching, burst coalescing) is pure and
 * JVM-tested.
 *
 * Person objects in notification extras need API 28; below that the legacy
 * string extras are used on a best-effort basis (display-name matching).
 * The MessagingStyle "user" person is dropped from the people list — the
 * parser wants the *other* participants — and used instead to flag the
 * user's own messages in the thread.
 */
object SignalNotificationExtractor {

    fun extract(sbn: StatusBarNotification): SignalNotificationData {
        val notification = sbn.notification
        val extras = notification.extras
        val userPerson = messagingUser(extras)

        val people = peopleRefs(extras, userPerson)
        val messages = messageRefs(extras, userPerson)

        return SignalNotificationData(
            packageName = sbn.packageName,
            notificationKey = sbn.key,
            postTimeMillis = sbn.postTime,
            category = notification.category,
            isGroupSummary = notification.flags and Notification.FLAG_GROUP_SUMMARY != 0,
            isOngoing = notification.flags and Notification.FLAG_ONGOING != 0,
            isGroupConversation = extras.getBoolean(KEY_IS_GROUP_CONVERSATION, false),
            title = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()
                ?: extras.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
            people = people,
            messages = messages,
        )
    }

    // Notification.MessagingStyle stores this in the extras it applies.
    private const val KEY_IS_GROUP_CONVERSATION = "android.isGroupConversation"
    private const val KEY_SENDER_PERSON = "sender_person"
    private const val KEY_SENDER_NAME = "sender"
    private const val KEY_TEXT = "text"
    private const val KEY_TIMESTAMP = "timestamp"

    private fun peopleRefs(extras: Bundle, userPerson: Notification.Person?): List<SignalPersonRef> {
        val modern = modernPeople(extras)
        if (modern != null) {
            return modern
                .filterNot { userPerson != null && samePerson(it, userPerson) }
                .map { SignalPersonRef(uri = it.uri?.toString(), name = it.name?.toString()) }
        }
        // Pre-API-28 fallback: EXTRA_PEOPLE carried URI/phone strings.
        @Suppress("DEPRECATION")
        val legacy = extras.getStringArray(Notification.EXTRA_PEOPLE).orEmpty()
        return legacy.map { value ->
            SignalPersonRef(
                uri = value.takeIf { "://" in it },
                name = value.takeIf { "://" !in it },
            )
        }
    }

    private fun modernPeople(extras: Bundle): List<Notification.Person>? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        return parcelablePeople(extras, Notification.EXTRA_PEOPLE_LIST)
    }

    private fun messagingUser(extras: Bundle): Notification.Person? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        return parcelablePerson(extras, Notification.EXTRA_MESSAGING_PERSON)
    }

    private fun messageRefs(extras: Bundle, userPerson: Notification.Person?): List<SignalMessageRef> {
        val bundles = extras.getParcelableArray(Notification.EXTRA_MESSAGES).orEmpty()
        return bundles.mapNotNull { it as? Bundle }.map { bundle ->
            val senderPerson = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                parcelablePerson(bundle, KEY_SENDER_PERSON)
            } else {
                null
            }
            val legacySenderName = bundle.getCharSequence(KEY_SENDER_NAME)?.toString()
            val senderName = senderPerson?.name?.toString() ?: legacySenderName
            SignalMessageRef(
                timestampMillis = bundle.getLong(KEY_TIMESTAMP, 0L),
                text = bundle.getCharSequence(KEY_TEXT)?.toString(),
                senderName = senderName,
                senderUri = senderPerson?.uri?.toString(),
                isFromUser = isFromUser(senderPerson, senderName, userPerson),
            )
        }
    }

    private fun isFromUser(
        senderPerson: Notification.Person?,
        senderName: String?,
        userPerson: Notification.Person?,
    ): Boolean {
        if (senderPerson != null && userPerson != null) return samePerson(senderPerson, userPerson)
        val userName = userPerson?.name?.toString()
        return !senderName.isNullOrBlank() && !userName.isNullOrBlank() &&
            senderName.equals(userName, ignoreCase = true)
    }

    /** Two Person snapshots are the same person when any identifier matches. */
    private fun samePerson(a: Notification.Person, b: Notification.Person): Boolean =
        (a.uri != null && a.uri == b.uri) ||
            (a.key != null && a.key == b.key) ||
            (a.name != null && a.name == b.name)

    @Suppress("DEPRECATION")
    private fun parcelablePerson(extras: Bundle, key: String): Notification.Person? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            extras.getParcelable(key, Notification.Person::class.java)
        } else {
            extras.getParcelable(key)
        }

    @Suppress("DEPRECATION")
    private fun parcelablePeople(extras: Bundle, key: String): List<Notification.Person> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            extras.getParcelableArrayList(key, Notification.Person::class.java).orEmpty()
        } else {
            extras.getParcelableArrayListExtra<Notification.Person>(key).orEmpty()
        }
}
