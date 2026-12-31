package com.phonepvr.friends.data.sms

import android.content.Context
import android.provider.Telephony
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * One incoming text, reduced to attribution metadata. The message *body* is
 * deliberately never selected from the provider: Bondwidth needs only who
 * texted the user and when, the same metadata-only rule as the Signal and
 * Discord notification parsers.
 */
data class DeviceSms(
    /** Provider _ID of the inbox row; the stable dedupe identity. */
    val id: Long,
    /** Sender address as the provider stores it (any formatting). */
    val address: String,
    val timestampMillis: Long,
)

/**
 * Read-only access to the SMS inbox via the Telephony content provider.
 *
 * Inbox only: messages the user *sent* live in the sent box and are not
 * read — tracking is about people reaching out, replies included.
 * Throws [SecurityException] when READ_SMS is not granted; callers treat
 * that as "tracking unavailable", mirroring CallLogReader's callers.
 */
@Singleton
class SmsReader @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    /** Incoming texts since [sinceMillis], newest first. */
    fun recentIncomingSms(sinceMillis: Long): List<DeviceSms> {
        val messages = mutableListOf<DeviceSms>()
        context.contentResolver.query(
            Telephony.Sms.Inbox.CONTENT_URI,
            arrayOf(
                Telephony.Sms._ID,
                Telephony.Sms.ADDRESS,
                Telephony.Sms.DATE,
            ),
            "${Telephony.Sms.DATE} >= ?",
            arrayOf(sinceMillis.toString()),
            "${Telephony.Sms.DATE} DESC",
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(Telephony.Sms._ID)
            val addressColumn = cursor.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)
            val dateColumn = cursor.getColumnIndexOrThrow(Telephony.Sms.DATE)
            while (cursor.moveToNext()) {
                messages.add(
                    DeviceSms(
                        id = cursor.getLong(idColumn),
                        address = cursor.getString(addressColumn).orEmpty(),
                        timestampMillis = cursor.getLong(dateColumn),
                    ),
                )
            }
        }
        return messages
    }
}
