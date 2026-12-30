package com.phonepvr.friends.data.signal

import android.app.Notification
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Parcelable
import android.service.notification.StatusBarNotification

/**
 * Maps a posted [StatusBarNotification] to the plain [SignalNotificationData]
 * the parser consumes. This is the only Android-shaped code in the feature:
 * everything downstream (parsing, matching, burst coalescing) is pure and
 * JVM-tested.
 *
 * The MessagingStyle "user" person is dropped from the people list — the
 * parser wants the *other* participants — and used instead to flag the
 * user's own messages in the thread.
 *
 * Person snapshots are read reflectively rather than via the compile-time
 * person type: the extras carried `android.app.Notification.Person` on
 * API 28–34 and carry top-level `android.app.Person` on newer releases, and
 * the nested class is gone from the API 36 stub this compiles against.
 * Both expose the same getUri/getName/getKey accessors, and reflection
 * keeps this file free of either symbol. Below API 28 there are no Person
 * parcelables at all, so the legacy string extras are used on a
 * best-effort basis (display-name matching).
 */
object SignalNotificationExtractor {

    fun extract(sbn: StatusBarNotification): SignalNotificationData {
        val notification = sbn.notification
        val extras = notification.extras
        val userPerson = messagingUser(extras)

        return SignalNotificationData(
            packageName = sbn.packageName,
            notificationKey = sbn.key,
            postTimeMillis = sbn.postTime,
            category = notification.category,
            isGroupSummary = notification.flags and Notification.FLAG_GROUP_SUMMARY != 0,
            isOngoing = notification.flags and FLAG_ONGOING != 0,
            isGroupConversation = extras.getBoolean(KEY_IS_GROUP_CONVERSATION, false),
            title = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()
                ?: extras.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
            people = peopleRefs(extras, userPerson),
            messages = messageRefs(extras, userPerson),
        )
    }

    // Notification.MessagingStyle stores this in the extras it applies.
    private const val KEY_IS_GROUP_CONVERSATION = "android.isGroupConversation"
    private const val KEY_SENDER_PERSON = "sender_person"
    private const val KEY_SENDER_NAME = "sender"
    private const val KEY_TEXT = "text"
    private const val KEY_TIMESTAMP = "timestamp"
    private const val KEY_TIMESTAMP_FALLBACK = "time"

    // Notification.FLAG_ONGOING, spelled out: the constant is no longer in
    // the API 36 stub this compiles against, but the flag value is stable.
    private const val FLAG_ONGOING = 0x00000002

    private fun peopleRefs(extras: Bundle, userPerson: PersonSnapshot?): List<SignalPersonRef> {
        val modern = parcelableList(extras, Notification.EXTRA_PEOPLE_LIST)
            .mapNotNull { personSnapshot(it) }
            .filterNot { userPerson != null && samePerson(it, userPerson) }
        if (modern.isNotEmpty()) {
            return modern.map { SignalPersonRef(uri = it.uri, name = it.name) }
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

    private fun messagingUser(extras: Bundle): PersonSnapshot? =
        personSnapshot(parcelable(extras, Notification.EXTRA_MESSAGING_PERSON))

    @Suppress("DEPRECATION")
    private fun messageRefs(extras: Bundle, userPerson: PersonSnapshot?): List<SignalMessageRef> {
        val bundles = extras.getParcelableArray(Notification.EXTRA_MESSAGES).orEmpty()
        return bundles.mapNotNull { it as? Bundle }.map { bundle ->
            val senderPerson = personSnapshot(parcelable(bundle, KEY_SENDER_PERSON))
            val legacySenderName = bundle.getCharSequence(KEY_SENDER_NAME)?.toString()
            val senderName = senderPerson?.name ?: legacySenderName
            SignalMessageRef(
                // Framework/compat bundles normally carry "timestamp", but it
                // has been observed missing (0) in some environments — the
                // parser falls back to the notification's post time then.
                timestampMillis = bundle.getLong(KEY_TIMESTAMP, 0L)
                    .takeIf { it > 0L } ?: bundle.getLong(KEY_TIMESTAMP_FALLBACK, 0L),
                text = bundle.getCharSequence(KEY_TEXT)?.toString(),
                senderName = senderName,
                senderUri = senderPerson?.uri,
                isFromUser = isFromUser(senderPerson, senderName, userPerson),
            )
        }
    }

    private fun isFromUser(
        senderPerson: PersonSnapshot?,
        senderName: String?,
        userPerson: PersonSnapshot?,
    ): Boolean {
        if (senderPerson != null && userPerson != null) return samePerson(senderPerson, userPerson)
        val userName = userPerson?.name
        return !senderName.isNullOrBlank() && !userName.isNullOrBlank() &&
            senderName.equals(userName, ignoreCase = true)
    }

    private data class PersonSnapshot(
        val uri: String?,
        val name: String?,
        val key: String?,
    )

    /** Two snapshots are the same person when any identifier matches. */
    private fun samePerson(a: PersonSnapshot, b: PersonSnapshot): Boolean =
        (a.uri != null && a.uri == b.uri) ||
            (a.key != null && a.key == b.key) ||
            (a.name != null && a.name == b.name)

    /**
     * Reads (uri, name, key) off whichever person class the platform put in
     * the extras. A parcelable answering none of the accessors isn't a
     * person we can use, so it comes back null.
     */
    private fun personSnapshot(parcelable: Parcelable?): PersonSnapshot? {
        if (parcelable == null) return null
        fun call(method: String): Any? = runCatching {
            parcelable.javaClass.getMethod(method).invoke(parcelable)
        }.getOrNull()
        // getUri() returns a Uri on Notification.Person but the uri string on
        // top-level android.app.Person (whose Builder.setUri takes a String);
        // accept both shapes rather than binding to one platform variant.
        val uri = when (val rawUri = call("getUri") ?: call("getUriString")) {
            is Uri -> rawUri.toString()
            is String -> rawUri
            else -> null
        }
        val snapshot = PersonSnapshot(
            uri = uri,
            name = (call("getName") as? CharSequence)?.toString(),
            key = call("getKey") as? String,
        )
        return snapshot.takeUnless { it.uri == null && it.name == null && it.key == null }
    }

    @Suppress("DEPRECATION")
    private fun parcelable(extras: Bundle, key: String): Parcelable? =
        extras.getParcelable(key)

    /**
     * Reads a parcelable list extra. The typed getter needs API 33; the
     * deprecated untyped one it replaced is gone from the API 36 stub this
     * compiles against, so on API 28–32 it is called reflectively instead.
     */
    private fun parcelableList(extras: Bundle, key: String): List<Parcelable> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return extras.getParcelableArrayList(key, Parcelable::class.java).orEmpty()
        }
        return runCatching {
            val method = extras.javaClass.getMethod("getParcelableArrayListExtra", String::class.java)
            @Suppress("UNCHECKED_CAST")
            (method.invoke(extras, key) as? ArrayList<Parcelable>).orEmpty()
        }.getOrDefault(emptyList())
    }
}
