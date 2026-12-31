package com.phonepvr.friends.data.repository

import android.database.sqlite.SQLiteConstraintException
import android.util.Log
import com.phonepvr.friends.data.db.dao.TimelineDao
import com.phonepvr.friends.data.db.entity.TimelineEntryEntity
import com.phonepvr.friends.data.settings.SettingsRepository
import com.phonepvr.friends.domain.model.EntrySource
import com.phonepvr.friends.domain.model.InteractionType
import com.phonepvr.friends.domain.model.SignalContactRule
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Pulls texts (received and sent) from the device SMS store into every
 * active person's timeline — the SMS counterpart of [CallLogAutoSync].
 * Entries are [InteractionType.MESSAGE] rows with
 * [EntrySource.SMS_NOTIFICATION], so cadence, Width and Year in Review
 * pick them up like any other contact. Both directions count, like calls:
 * texting someone resets their cadence clock just as calling them does.
 *
 * Opt-in on two levels, matching the chat trackers: the in-app toggle
 * ([AppSettings.smsTrackingEnabled][com.phonepvr.friends.data.settings.AppSettings.smsTrackingEnabled],
 * default off) gates the sync here for every trigger, and READ_SMS itself
 * must be granted (the provider query then no-ops via
 * [SmsRepository.scanForPerson]'s SecurityException catch).
 *
 * One row per conversation burst: texts arrive in showers, so candidates
 * are inserted oldest-first and any text within
 * [SignalContactRule.BURST_WINDOW_MILLIS] of the last logged message
 * contact (from any source, either direction) is the same episode and is
 * skipped — the same coalescing the Signal and Discord listeners apply.
 * Message text is never read (see SmsReader).
 *
 * Idempotent: the `callDedupKey` UNIQUE index on provider id makes a
 * repeat run insert nothing (the constraint catch covers two overlapping
 * triggers racing; the [syncMutex] makes that unlikely in the first
 * place). Called from the SMS content observer, the periodic worker and
 * process foregrounding, like its call-log counterpart.
 */
@Singleton
class SmsAutoSync @Inject constructor(
    private val peopleRepository: PeopleRepository,
    private val smsRepository: SmsRepository,
    private val timelineRepository: TimelineRepository,
    private val timelineDao: TimelineDao,
    private val settingsRepository: SettingsRepository,
) {
    private val syncMutex = Mutex()

    /** Timeline rows added across all people. */
    suspend fun syncAllPeople(): Int = syncMutex.withLock {
        // TEMP DEBUG (remove after the SMS on-device diagnosis).
        val toggleOn = settingsRepository.settings.first().smsTrackingEnabled
        Log.d(TAG, "sync start: smsTrackingEnabled=$toggleOn")
        if (!toggleOn) return 0
        val people = peopleRepository.observeActiveWithDetails().first()
        Log.d(TAG, "sync: ${people.size} active people")
        if (people.isEmpty()) return 0
        var added = 0
        for (detail in people) {
            val personId = detail.person.id
            // Oldest first: each inserted text becomes the burst anchor the
            // next candidate is compared against.
            val candidates = smsRepository.scanForPerson(personId)
                .sortedBy { it.deviceSms.timestampMillis }
            // TEMP DEBUG (remove after the SMS on-device diagnosis).
            Log.d(
                TAG,
                "person ${detail.person.displayName}#${personId}: " +
                    "phones=${detail.phoneNumbers.size} candidates=${candidates.size}",
            )
            var lastMessageAt = timelineDao.latestMessageContactAt(personId)
            for (candidate in candidates) {
                val sms = candidate.deviceSms
                if (SignalContactRule.isWithinBurst(lastMessageAt, sms.timestampMillis)) {
                    continue
                }
                try {
                    timelineRepository.addEntry(
                        TimelineEntryEntity(
                            personId = personId,
                            occurredAt = sms.timestampMillis,
                            type = InteractionType.MESSAGE,
                            note = null,
                            source = EntrySource.SMS_NOTIFICATION,
                            countsAsContact = true,
                            callDedupKey = candidate.dedupeKey,
                            callDirection = null,
                            callDurationSeconds = null,
                            createdAt = System.currentTimeMillis(),
                        ),
                    )
                    lastMessageAt = sms.timestampMillis
                    added++
                } catch (e: SQLiteConstraintException) {
                    // The UNIQUE dedupe index fired — a concurrent sync won.
                }
            }
        }
        Log.d(TAG, "sync done: added=$added") // TEMP DEBUG
        added
    }

    private companion object {
        const val TAG = "BondwidthSms" // TEMP DEBUG
    }
}
