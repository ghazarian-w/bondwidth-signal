package com.phonepvr.friends.data.signal

import androidx.room.Room
import com.phonepvr.friends.data.chat.ParsedSignalNotification
import com.phonepvr.friends.data.db.FriendsDatabase
import com.phonepvr.friends.data.db.entity.PersonEntity
import com.phonepvr.friends.data.db.entity.TimelineEntryEntity
import com.phonepvr.friends.domain.model.CallType
import com.phonepvr.friends.domain.model.EntrySource
import com.phonepvr.friends.domain.model.InteractionType
import com.phonepvr.friends.domain.model.SignalKind
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Incoming Signal notifications land in the timeline as SIGNAL entries that
 * move the cadence clock, one per conversation burst, and never for people
 * Bondwidth does not track.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SignalContactRepositoryTest {

    private lateinit var db: FriendsDatabase
    private lateinit var repository: SignalContactRepository

    private val t0 = 1_700_000_000_000L
    private val hour = 60L * 60 * 1000

    private var momId: Long = 0

    @Before
    fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), FriendsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = SignalContactRepository(db.personDao(), db.timelineDao())
        momId = db.personDao().insert(
            PersonEntity(
                uuid = "mom",
                displayName = "Mom",
                contactLookupKey = "0r1-abc",
                contactId = 42,
                createdAt = 1,
                updatedAt = 1,
            ),
        )
    }

    @After
    fun tearDown() = db.close()

    private fun message(
        at: Long = t0,
        lookupKey: String? = "0r1-abc",
        contactId: Long? = 42L,
        displayName: String? = "Mom",
        dedupeKey: String = "signal:key:$at",
    ) = ParsedSignalNotification(
        kind = SignalKind.MESSAGE,
        occurredAtMillis = at,
        contactLookupKey = lookupKey,
        contactId = contactId,
        displayName = displayName,
        callDirection = null,
        dedupeKey = dedupeKey,
    )

    @Test
    fun incomingMessage_logsASignalEntryThatCountsAsContact() = runBlocking {
        val result = repository.record(message())
        assertEquals(SignalRecordResult.LOGGED, result)

        val entries = db.timelineDao().getAll()
        assertEquals(1, entries.size)
        val entry = entries.single()
        assertEquals(momId, entry.personId)
        assertEquals(InteractionType.SIGNAL, entry.type)
        assertEquals(EntrySource.SIGNAL_NOTIFICATION, entry.source)
        assertTrue(entry.countsAsContact)
        assertEquals(t0, entry.occurredAt)
        assertEquals("signal:key:$t0", entry.callDedupKey)
        // The cadence clock reads timeline rows with countsAsContact = 1.
        assertEquals(t0, db.timelineDao().latestContactAt(momId))
    }

    @Test
    fun followUpMessagesInsideTheBurst_areSuppressed() = runBlocking {
        repository.record(message(at = t0))
        val second = repository.record(message(at = t0 + hour))
        assertEquals(SignalRecordResult.WITHIN_BURST, second)
        assertEquals(1, db.timelineDao().getAll().size)
    }

    @Test
    fun messagesAfterTheBurstWindow_logAgain() = runBlocking {
        repository.record(message(at = t0))
        val later = repository.record(message(at = t0 + 3 * hour))
        assertEquals(SignalRecordResult.LOGGED, later)
        assertEquals(2, db.timelineDao().getAll().size)
    }

    @Test
    fun aManuallyLoggedSignalChat_alsoSuppressesTheAutomaticEntry() = runBlocking {
        db.timelineDao().insert(
            TimelineEntryEntity(
                personId = momId,
                occurredAt = t0,
                type = InteractionType.SIGNAL,
                source = EntrySource.MANUAL,
                createdAt = t0,
            ),
        )
        val result = repository.record(message(at = t0 + hour))
        assertEquals(SignalRecordResult.WITHIN_BURST, result)
        assertEquals(1, db.timelineDao().getAll().size)
    }

    @Test
    fun duplicateDeliveries_areDeduped() = runBlocking {
        assertEquals(SignalRecordResult.LOGGED, repository.record(message()))
        assertEquals(SignalRecordResult.DUPLICATE, repository.record(message()))
        assertEquals(1, db.timelineDao().getAll().size)
    }

    @Test
    fun peopleWhoAreNotTracked_areIgnored() = runBlocking {
        val result = repository.record(
            message(lookupKey = "0r9-zzz", contactId = 99L, displayName = "Stranger"),
        )
        assertEquals(SignalRecordResult.NO_MATCHING_BOND, result)
        assertTrue(db.timelineDao().getAll().isEmpty())
    }

    @Test
    fun archivedBonds_areIgnored() = runBlocking {
        db.personDao().insert(
            PersonEntity(
                uuid = "old-pal",
                displayName = "Old Pal",
                contactLookupKey = "0r5-old",
                contactId = 55,
                isArchived = true,
                createdAt = 1,
                updatedAt = 1,
            ),
        )
        val result = repository.record(
            message(lookupKey = "0r5-old", contactId = 55L, displayName = "Old Pal"),
        )
        assertEquals(SignalRecordResult.NO_MATCHING_BOND, result)
        assertTrue(db.timelineDao().getAll().isEmpty())
    }

    @Test
    fun displayNameFallback_matchesASingleActiveBond() = runBlocking {
        db.personDao().insert(
            PersonEntity(uuid = "solo", displayName = "Solo", createdAt = 1, updatedAt = 1),
        )
        val result = repository.record(
            message(lookupKey = null, contactId = null, displayName = "solo"),
        )
        assertEquals(SignalRecordResult.LOGGED, result)
        assertEquals(1, db.timelineDao().getAll().size)
    }

    @Test
    fun displayNameFallback_refusesAmbiguousNames() = runBlocking {
        db.personDao().insert(
            PersonEntity(uuid = "alex-1", displayName = "Alex", createdAt = 1, updatedAt = 1),
        )
        db.personDao().insert(
            PersonEntity(uuid = "alex-2", displayName = "Alex", createdAt = 1, updatedAt = 1),
        )
        val result = repository.record(
            message(lookupKey = null, contactId = null, displayName = "Alex"),
        )
        assertEquals(SignalRecordResult.NO_MATCHING_BOND, result)
        assertTrue(db.timelineDao().getAll().isEmpty())
    }

    @Test
    fun missedSignalCall_logsWithoutCountingAsContact() = runBlocking {
        val result = repository.record(
            ParsedSignalNotification(
                kind = SignalKind.CALL,
                occurredAtMillis = t0,
                contactLookupKey = "0r1-abc",
                contactId = 42L,
                displayName = "Mom",
                callDirection = CallType.MISSED,
                dedupeKey = "signal-call:key:$t0",
            ),
        )
        assertEquals(SignalRecordResult.LOGGED, result)
        val entry = db.timelineDao().getAll().single()
        assertEquals(InteractionType.SIGNAL, entry.type)
        assertEquals(CallType.MISSED, entry.callDirection)
        assertFalse(entry.countsAsContact)
        // …and it does not hold the burst window against the next real message.
        assertEquals(
            SignalRecordResult.LOGGED,
            repository.record(message(at = t0 + 60_000)),
        )
    }
}
