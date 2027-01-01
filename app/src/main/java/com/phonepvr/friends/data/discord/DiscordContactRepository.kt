package com.phonepvr.friends.data.discord

import android.database.sqlite.SQLiteConstraintException
import com.phonepvr.friends.data.chat.ParsedDiscordNotification
import com.phonepvr.friends.data.db.dao.PersonDao
import com.phonepvr.friends.data.db.dao.TimelineDao
import com.phonepvr.friends.data.db.entity.TimelineEntryEntity
import com.phonepvr.friends.domain.model.BondNameMatcher
import com.phonepvr.friends.domain.model.EntrySource
import com.phonepvr.friends.domain.model.InteractionType
import com.phonepvr.friends.domain.model.SignalContactRule
import javax.inject.Inject
import javax.inject.Singleton

/** Outcome of recording one parsed Discord notification. */
enum class DiscordRecordResult {
    LOGGED,
    DUPLICATE,
    WITHIN_BURST,
    NO_MATCHING_BOND,
}

/**
 * Writes detected Discord contact into the timeline — the Discord counterpart
 * of SignalContactRepository. Entries are [InteractionType.DISCORD] rows with
 * [EntrySource.DISCORD_NOTIFICATION], so cadence, Width and Year in Review
 * pick them up through the same counts-as-contact path as calls and Signal.
 *
 * Unlike Signal, Discord notifications carry no contact URI — a Discord
 * handle is not an address-book identity — so resolution is by name only:
 * the bond whose display name or recorded chat alias matches, and only when
 * exactly one active bond matches. An ambiguous name logs nothing, bonds
 * are never auto-created, and archived bonds collect no new history. This is
 * what the per-bond aliases are for: someone whose Discord name differs from
 * their contact name still resolves once the user records the handle.
 *
 * One row per conversation burst, sharing Signal's window
 * ([SignalContactRule.BURST_WINDOW_MILLIS]): messages inside it are the same
 * conversation episode as the last logged Discord contact. Message text is
 * never stored.
 */
@Singleton
class DiscordContactRepository @Inject constructor(
    private val personDao: PersonDao,
    private val timelineDao: TimelineDao,
) {
    suspend fun record(parsed: ParsedDiscordNotification): DiscordRecordResult {
        if (timelineDao.existsByCallDedupKey(parsed.dedupeKey)) {
            return DiscordRecordResult.DUPLICATE
        }
        val person = resolveBond(parsed.displayName) ?: return DiscordRecordResult.NO_MATCHING_BOND

        val lastDiscordAt = timelineDao.latestDiscordContactAt(person.id)
        if (SignalContactRule.isWithinBurst(lastDiscordAt, parsed.occurredAtMillis)) {
            return DiscordRecordResult.WITHIN_BURST
        }

        val entry = TimelineEntryEntity(
            personId = person.id,
            occurredAt = parsed.occurredAtMillis,
            type = InteractionType.DISCORD,
            note = null,
            source = EntrySource.DISCORD_NOTIFICATION,
            countsAsContact = true,
            callDedupKey = parsed.dedupeKey,
            callDirection = null,
            callDurationSeconds = null,
            createdAt = System.currentTimeMillis(),
        )
        return try {
            timelineDao.insert(entry)
            DiscordRecordResult.LOGGED
        } catch (e: SQLiteConstraintException) {
            // The UNIQUE dedupe index fired — a concurrent redelivery won.
            DiscordRecordResult.DUPLICATE
        }
    }

    private suspend fun resolveBond(displayName: String) =
        personDao.getAll()
            .filter {
                !it.isArchived &&
                    BondNameMatcher.namesMatch(displayName, it.displayName, it.aliases)
            }
            .singleOrNull()
}
