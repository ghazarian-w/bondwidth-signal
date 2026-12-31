package com.phonepvr.friends.data.repository

import android.util.Log
import com.phonepvr.friends.data.db.dao.PhoneNumberDao
import com.phonepvr.friends.data.db.dao.TimelineDao
import com.phonepvr.friends.data.phone.AndroidPhoneNumberMatcher
import com.phonepvr.friends.data.sms.DeviceSms
import com.phonepvr.friends.data.sms.SmsReader
import com.phonepvr.friends.domain.phone.PhoneNumberMatcher
import javax.inject.Inject
import javax.inject.Singleton

/** An incoming text matched to a specific tracked person, ready to be logged. */
data class PersonSmsCandidate(
    val deviceSms: DeviceSms,
    val dedupeKey: String,
)

/**
 * The SMS counterpart of [CallLogRepository]: scans the device SMS store
 * (inbox and sent) for texts exchanged with one person's stored phone
 * numbers. Matching reuses the same two-stage approach (last-7-digit
 * prefilter, then `PhoneNumberUtils.compare` strict confirm) so `+CC`,
 * `0`-prefix and no-prefix variants all match. Message text is never read
 * (see [SmsReader]) — the other party and the timestamp only.
 */
@Singleton
class SmsRepository @Inject constructor(
    private val smsReader: SmsReader,
    private val phoneNumberDao: PhoneNumberDao,
    private val timelineDao: TimelineDao,
) {
    /**
     * Texts (received and sent) from the last [windowDays] exchanged with
     * one of [personId]'s stored phones, excluding any already present in
     * the timeline (matched by provider id). Newest first. Returns empty
     * when the person has no phones, when nothing matched, or when READ_SMS
     * is not granted.
     */
    suspend fun scanForPerson(personId: Long, windowDays: Int = 365): List<PersonSmsCandidate> {
        val phones = phoneNumberDao.getForPerson(personId)
        if (phones.isEmpty()) return emptyList()
        val sinceMillis =
            System.currentTimeMillis() - windowDays.toLong() * 24L * 60L * 60L * 1000L
        // READ_SMS is requested in Settings when the toggle is switched on,
        // but the grant can be revoked afterwards — catch the resulting
        // SecurityException here so a revoked permission reads as
        // "tracking unavailable", never a crash (same stance as the call log).
        val deviceMessages = try {
            smsReader.recentSms(sinceMillis)
        } catch (e: SecurityException) {
            // TEMP DEBUG (remove after the SMS on-device diagnosis).
            Log.w(TAG, "SMS provider query denied — READ_SMS not granted?", e)
            return emptyList()
        }
        if (deviceMessages.isEmpty()) return emptyList()

        val matchKeys = phones
            .mapNotNull { PhoneNumberMatcher.matchKey(it.normalizedNumber) }
            .toSet()
        if (matchKeys.isEmpty()) return emptyList()

        val matched = deviceMessages
            .asSequence()
            .filter { PhoneNumberMatcher.matchKey(it.address) in matchKeys }
            .filter { sms ->
                phones.any { AndroidPhoneNumberMatcher.strictMatches(sms.address, it.rawNumber) }
            }
            .map { sms ->
                PersonSmsCandidate(
                    deviceSms = sms,
                    dedupeKey = smsDedupKey(sms.id),
                )
            }
            .toList()

        val notYetLogged = mutableListOf<PersonSmsCandidate>()
        for (candidate in matched) {
            if (!timelineDao.existsByCallDedupKey(candidate.dedupeKey)) {
                notYetLogged.add(candidate)
            }
        }
        return notYetLogged.sortedByDescending { it.deviceSms.timestampMillis }
    }

    companion object {
        /** Stable identifier for one SMS row, so a re-scan never queues it twice. */
        fun smsDedupKey(providerId: Long): String = "sms:$providerId"

        private const val TAG = "BondwidthSms" // TEMP DEBUG
    }
}
