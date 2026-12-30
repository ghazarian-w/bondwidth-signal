package com.phonepvr.friends.data.repository

import androidx.room.Room
import com.phonepvr.friends.data.db.FriendsDatabase
import com.phonepvr.friends.data.db.entity.EventEntity
import com.phonepvr.friends.data.signal.ParsedSignalNotification
import com.phonepvr.friends.data.signal.SignalContactRepository
import com.phonepvr.friends.data.signal.SignalRecordResult
import com.phonepvr.friends.domain.model.EventType
import com.phonepvr.friends.domain.model.SignalKind
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * A bond can be created by name alone — no address-book contact, no phone
 * number — for people who exist only on Signal (e.g. by username). Such a
 * bond has nothing for the contacts reconciler or call-log sync to touch,
 * and incoming Signal messages still match it by display name.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ManualBondCreationTest {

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

    @Test
    fun createsANameOnlyBondWithoutContactOrPhones() = runBlocking {
        val id = repository.createManualPerson(
            displayName = "  Signal Pal  ",
            relationshipTag = "Signal only",
            cadenceTargetDays = 14,
            notes = null,
            events = listOf(
                EventEntity(personId = 0, type = EventType.BIRTHDAY, month = 3, day = 14),
            ),
        )

        val person = db.personDao().getById(id)
        assertEquals("Signal Pal", person?.displayName)
        assertEquals("Signal only", person?.relationshipTag)
        assertEquals(14, person?.cadenceTargetDays)
        assertNull(person?.contactLookupKey)
        assertNull(person?.contactId)
        assertTrue(person?.uuid?.isNotBlank() == true)
        assertTrue(db.phoneNumberDao().getForPerson(id).isEmpty())
        assertEquals(1, db.eventDao().getForPerson(id).size)
    }

    @Test
    fun blankNamesAreRejected() = runBlocking {
        var threw = false
        try {
            repository.createManualPerson(displayName = "   ")
        } catch (e: IllegalArgumentException) {
            threw = true
        }
        assertTrue(threw)
        assertTrue(db.personDao().getAll().isEmpty())
    }

    @Test
    fun signalMessagesMatchTheManualBondByName() = runBlocking {
        val id = repository.createManualPerson(displayName = "Mom")

        // A Signal-only sender carries no contact URI — just the profile name.
        val result = signalRepository.record(
            ParsedSignalNotification(
                kind = SignalKind.MESSAGE,
                occurredAtMillis = 1_700_000_000_000L,
                contactLookupKey = null,
                contactId = null,
                displayName = "Mom",
                callDirection = null,
                dedupeKey = "signal:key:1700000000000",
            ),
        )

        assertEquals(SignalRecordResult.LOGGED, result)
        assertEquals(id, db.timelineDao().getAll().single().personId)
    }
}
