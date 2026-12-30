package com.phonepvr.friends.data.repository

import androidx.room.Room
import com.phonepvr.friends.data.db.FriendsDatabase
import com.phonepvr.friends.data.signal.ParsedSignalNotification
import com.phonepvr.friends.data.signal.SignalContactRepository
import com.phonepvr.friends.data.signal.SignalRecordResult
import com.phonepvr.friends.domain.model.SignalKind
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * A bond whose contact name differs from the name the person uses on Signal
 * still matches, via the aliases recorded on the bond — without the user
 * having to rename the contact.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SignalAliasMatchingTest {

    private lateinit var db: FriendsDatabase
    private lateinit var repository: PeopleRepository
    private lateinit var signalRepository: SignalContactRepository

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), FriendsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = PeopleRepository(db, db.personDao(), db.phoneNumberDao(), db.eventDao())
        signalRepository = SignalContactRepository(db.personDao(), db.timelineDao())
    }

    @After
    fun tearDown() = db.close()

    private fun signalFrom(name: String, at: Long = 1_700_000_000_000L): ParsedSignalNotification =
        ParsedSignalNotification(
            kind = SignalKind.MESSAGE,
            occurredAtMillis = at,
            contactLookupKey = null,
            contactId = null,
            displayName = name,
            callDirection = null,
            dedupeKey = "signal:key:$at",
        )

    @Test
    fun matchesByAliasWhenTheDisplayNameDiffers() = runBlocking {
        val id = repository.createManualPerson(
            displayName = "Alice Smith",
            aliases = "alice.42\nally",
        )

        val result = signalRepository.record(signalFrom("ally"))

        assertEquals(SignalRecordResult.LOGGED, result)
        assertEquals(id, db.timelineDao().getAll().single().personId)
    }

    @Test
    fun unknownNamesStillDoNotMatch() = runBlocking {
        repository.createManualPerson(displayName = "Alice Smith", aliases = "alice.42")

        val result = signalRepository.record(signalFrom("Mallory"))

        assertEquals(SignalRecordResult.NO_MATCHING_BOND, result)
        assertTrue(db.timelineDao().getAll().isEmpty())
    }

    @Test
    fun anAliasSharedByTwoBondsStaysAmbiguousAndIsDropped() = runBlocking {
        repository.createManualPerson(displayName = "Alice Smith", aliases = "pal")
        repository.createManualPerson(displayName = "Bob Jones", aliases = "pal")

        val result = signalRepository.record(signalFrom("pal"))

        assertEquals(SignalRecordResult.NO_MATCHING_BOND, result)
        assertTrue(db.timelineDao().getAll().isEmpty())
    }

    @Test
    fun aliasesArePersistedTrimmedAndBlankOnesDropped() = runBlocking {
        val id = repository.createManualPerson(
            displayName = "Alice Smith",
            aliases = "  alice.42 \n\nally  ",
        )

        assertEquals("alice.42\nally", db.personDao().getById(id)?.aliases)
    }
}
