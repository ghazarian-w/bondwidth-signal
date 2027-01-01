package com.phonepvr.friends.data.signal

import android.database.sqlite.SQLiteConstraintException
import com.phonepvr.friends.data.chat.ParsedSignalNotification
import com.phonepvr.friends.data.db.dao.PersonDao
import com.phonepvr.friends.data.db.dao.TimelineDao
import com.phonepvr.friends.data.db.entity.PersonEntity
import com.phonepvr.friends.data.db.entity.TimelineEntryEntity
import com.phonepvr.friends.domain.model.BondNameMatcher
import com.phonepvr.friends.domain.model.EntrySource
import com.phonepvr.friends.domain.model.InteractionType
import com.phonepvr.friends.domain.model.SignalContactRule
import javax.inject.Inject
import javax.inject.Singleton

/** Outcome of recording one parsed Signal notification. */
enum class SignalRecordResult {
    LOGGED,
    DUPLICATE,
    WITHIN_BURST,
    NO_MATCHING_BOND,
}

/**
 * Writes detected Signal contact into the timeline — the Signal counterpart
 * of CallLogAutoSync. Entries are [InteractionType.SIGNAL] rows with
 * [EntrySource.SIGNAL_NOTIFICATION], so cadence, Width and Year in Review
 * pick them up through the same counts-as-contact path as calls.
 *
 * Matching mirrors the call log's conservatism: resolve to an existing
 * active bond or drop the notification. Bonds are never auto-created, and
 * archived bonds collect no new history. Resolution prefers the contact
 * lookup key from the notification's Person URI (stable across renames),
 * then the contact id, then — only when exactly one active bond carries
 * the display name — that name; an ambiguous name logs nothing.
 *
 * One row per conversation burst: a notification arriving within
 * [SignalContactRule.BURST_WINDOW_MILLIS] of the last logged Signal contact
 * is the same episode and is suppressed. Message text is never stored.
 */
@Singleton
class SignalContactRepository @Inject constructor(
    private val personDao: PersonDao,
    private val timelineDao: TimelineDao,
) {
    suspend fun record(parsed: ParsedSignalNotification): SignalRecordResult {
        if (timelineDao.existsByCallDedupKey(parsed.dedupeKey)) {
            return SignalRecordResult.DUPLICATE
        }
        val person = resolveBond(parsed) ?: return SignalRecordResult.NO_MATCHING_BOND

        val countsAsContact = SignalContactRule.countsAsContact(
            parsed.kind,
            parsed.callDirection,
        )
        if (countsAsContact) {
            val lastSignalAt = timelineDao.latestSignalContactAt(person.id)
            if (SignalContactRule.isWithinBurst(lastSignalAt, parsed.occurredAtMillis)) {
                return SignalRecordResult.WITHIN_BURST
            }
        }

        val entry = TimelineEntryEntity(
            personId = person.id,
            occurredAt = parsed.occurredAtMillis,
            type = InteractionType.SIGNAL,
            note = null,
            source = EntrySource.SIGNAL_NOTIFICATION,
            countsAsContact = countsAsContact,
            callDedupKey = parsed.dedupeKey,
            callDirection = parsed.callDirection,
            callDurationSeconds = null,
            createdAt = System.currentTimeMillis(),
        )
        return try {
            timelineDao.insert(entry)
            SignalRecordResult.LOGGED
        } catch (e: SQLiteConstraintException) {
            // The UNIQUE dedupe index fired — a concurrent redelivery won.
            SignalRecordResult.DUPLICATE
        }
    }

    private suspend fun resolveBond(parsed: ParsedSignalNotification): PersonEntity? {
        val byContact = personDao.findAnyByContact(
            lookupKey = parsed.contactLookupKey.orEmpty(),
            contactId = parsed.contactId ?: NO_CONTACT_ID,
        )
        if (byContact != null) {
            // The notification names this contact, so the bond it names is
            // authoritative: an archived row means the user untracked them.
            return byContact.takeUnless { it.isArchived }
        }
        val name = parsed.displayName?.trim().orEmpty()
        if (name.isEmpty()) return null
        return personDao.getAll()
            .filter {
                !it.isArchived &&
                    BondNameMatcher.namesMatch(name, it.displayName, it.aliases)
            }
            .singleOrNull()
    }

    private companion object {
        /** Real contact ids are positive; -1 matches nothing. */
        const val NO_CONTACT_ID = -1L
    }
}
