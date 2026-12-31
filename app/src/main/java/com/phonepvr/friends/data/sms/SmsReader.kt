package com.phonepvr.friends.data.sms

import android.content.Context
import android.provider.Telephony
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * One text message, reduced to attribution metadata. The message *body* is
 * deliberately never selected from the provider: Bondwidth needs only who
 * the message was exchanged with and when, the same metadata-only rule as
 * the Signal and Discord notification parsers.
 *
 * Both directions are read — unlike Signal/Discord notifications, where the
 * user's own sends post nothing, the SMS provider exposes the sent box to
 * any app holding READ_SMS. Drafts, queued and failed rows are left out.
 */
data class DeviceSms(
    /** Provider _ID of the sms row; unique across boxes, the dedupe identity. */
    val id: Long,
    /** The other party's address as the provider stores it (any formatting). */
    val address: String,
    val timestampMillis: Long,
    /** True for the inbox (received), false for the sent box. */
    val isIncoming: Boolean,
)

/**
 * Read-only access to SMS (inbox + sent) via the Telephony content provider.
 * Throws [SecurityException] when READ_SMS is not granted; callers treat
 * that as "tracking unavailable", mirroring CallLogReader's callers.
 */
@Singleton
class SmsReader @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    /** Texts (received and sent) since [sinceMillis], newest first. */
    fun recentSms(sinceMillis: Long): List<DeviceSms> {
        val messages = mutableListOf<DeviceSms>()
        context.contentResolver.query(
            Telephony.Sms.CONTENT_URI,
            arrayOf(
                Telephony.Sms._ID,
                Telephony.Sms.ADDRESS,
                Telephony.Sms.DATE,
                Telephony.Sms.TYPE,
            ),
            "${Telephony.Sms.DATE} >= ? AND ${Telephony.Sms.TYPE} IN (?, ?)",
            arrayOf(
                sinceMillis.toString(),
                Telephony.Sms.MESSAGE_TYPE_INBOX.toString(),
                Telephony.Sms.MESSAGE_TYPE_SENT.toString(),
            ),
            "${Telephony.Sms.DATE} DESC",
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(Telephony.Sms._ID)
            val addressColumn = cursor.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)
            val dateColumn = cursor.getColumnIndexOrThrow(Telephony.Sms.DATE)
            val typeColumn = cursor.getColumnIndexOrThrow(Telephony.Sms.TYPE)
            while (cursor.moveToNext()) {
                messages.add(
                    DeviceSms(
                        id = cursor.getLong(idColumn),
                        address = cursor.getString(addressColumn).orEmpty(),
                        timestampMillis = cursor.getLong(dateColumn),
                        isIncoming = cursor.getInt(typeColumn) == Telephony.Sms.MESSAGE_TYPE_INBOX,
                    ),
                )
            }
        }
        // TEMP DEBUG (remove after the SMS on-device diagnosis): count + a
        // few sample addresses so format mismatches are visible. Never bodies.
        Log.d(
            TAG,
            "provider returned ${messages.size} sms rows; sample=" +
                messages.take(3).joinToString(",") {
                    "${it.address}@${it.timestampMillis}${if (it.isIncoming) "" else "(sent)"}"
                },
        )
        return messages
    }

    private companion object {
        const val TAG = "BondwidthSms" // TEMP DEBUG
    }
}
