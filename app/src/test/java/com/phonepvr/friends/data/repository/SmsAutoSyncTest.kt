package com.phonepvr.friends.data.repository

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.Telephony
import androidx.room.Room
import com.phonepvr.friends.data.db.FriendsDatabase
import com.phonepvr.friends.data.db.entity.PersonEntity
import com.phonepvr.friends.data.db.entity.PhoneNumberEntity
import com.phonepvr.friends.data.settings.SettingsRepository
import com.phonepvr.friends.data.sms.SmsReader
import com.phonepvr.friends.domain.model.EntrySource
import com.phonepvr.friends.domain.model.InteractionType
import com.phonepvr.friends.domain.phone.PhoneNumberMatcher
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
import org.robolectric.shadows.ShadowContentResolver

/**
 * Texts (received and sent) land in the timeline as MESSAGE entries
 * (SMS_NOTIFICATION source) that move the cadence clock, coalesced to one
 * per conversation burst across both directions — the SMS counterpart of
 * the call-log sync. The other party and timestamp only; the provider fake
 * serves rows with no body column at all, mirroring SmsReader never
 * selecting it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SmsAutoSyncTest {

    private class FakeSmsProvider : ContentProvider() {
        data class Row(val id: Long, val address: String, val date: Long, val type: Int)

        val rows = mutableListOf<Row>()
        var denyAccess = false

        override fun onCreate(): Boolean = true

        override fun query(
            uri: Uri,
            projection: Array<String>?,
            selection: String?,
            selectionArgs: Array<String>?,
            sortOrder: String?,
        ): Cursor {
            if (denyAccess) throw SecurityException("READ_SMS denied")
            return MatrixCursor(arrayOf("_id", "address", "date", "type")).apply {
                rows.forEach { addRow(arrayOf(it.id, it.address, it.date, it.type)) }
            }
        }

        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, where: String?, selectionArgs: Array<String>?) = 0
        override fun update(
            uri: Uri,
            values: ContentValues?,
            where: String?,
            selectionArgs: Array<String>?,
        ) = 0
    }

    private lateinit var db: FriendsDatabase
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var smsAutoSync: SmsAutoSync
    private lateinit var provider: FakeSmsProvider
    private lateinit var now: Long

    private val momNumber = "0470123456"

    @Before
    fun setUp() {
        val app = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(app, FriendsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        provider = FakeSmsProvider()
        ShadowContentResolver.registerProviderInternal("sms", provider)
        val peopleRepository = PeopleRepository(db, db.personDao(), db.phoneNumberDao(), db.eventDao())
        settingsRepository = SettingsRepository(app)
        smsAutoSync = SmsAutoSync(
            peopleRepository = peopleRepository,
            smsRepository = SmsRepository(SmsReader(app), db.phoneNumberDao(), db.timelineDao()),
            timelineRepository = TimelineRepository(db.timelineDao()),
            timelineDao = db.timelineDao(),
            settingsRepository = settingsRepository,
        )
        now = System.currentTimeMillis()
    }

    @After
    fun tearDown() = db.close()

    private suspend fun createBondWithNumber(rawNumber: String = momNumber): Long =
        PeopleRepository(db, db.personDao(), db.phoneNumberDao(), db.eventDao()).createPerson(
            person = PersonEntity(
                uuid = "u-mom",
                displayName = "Mom",
                createdAt = 1,
                updatedAt = 2,
            ),
            phoneNumbers = listOf(
                PhoneNumberEntity(
                    personId = 0,
                    rawNumber = rawNumber,
                    normalizedNumber = PhoneNumberMatcher.normalize(rawNumber),
                ),
            ),
            events = emptyList(),
        )

    private fun sms(
        id: Long,
        address: String = momNumber,
        at: Long = now - 60_000,
        incoming: Boolean = true,
    ) = provider.rows.add(
        FakeSmsProvider.Row(
            id = id,
            address = address,
            date = at,
            type = if (incoming) Telephony.Sms.MESSAGE_TYPE_INBOX else Telephony.Sms.MESSAGE_TYPE_SENT,
        ),
    )

    @Test
    fun incomingTextFromABondIsLoggedAsMessageContact() = runBlocking {
        settingsRepository.setSmsTrackingEnabled(true)
        val personId = createBondWithNumber()
        sms(id = 11)

        assertEquals(1, smsAutoSync.syncAllPeople())

        val entry = db.timelineDao().getAll().single()
        assertEquals(personId, entry.personId)
        assertEquals(InteractionType.MESSAGE, entry.type)
        assertEquals(EntrySource.SMS_NOTIFICATION, entry.source)
        assertTrue(entry.countsAsContact)
        assertEquals("sms:11", entry.callDedupKey)
        assertEquals(now - 60_000, entry.occurredAt)
    }

    @Test
    fun outgoingTextFromABondIsLoggedAsMessageContact() = runBlocking {
        settingsRepository.setSmsTrackingEnabled(true)
        val personId = createBondWithNumber()
        sms(id = 21, incoming = false)

        assertEquals(1, smsAutoSync.syncAllPeople())

        val entry = db.timelineDao().getAll().single()
        assertEquals(personId, entry.personId)
        assertEquals(InteractionType.MESSAGE, entry.type)
        assertEquals(EntrySource.SMS_NOTIFICATION, entry.source)
        assertTrue(entry.countsAsContact)
        assertEquals("sms:21", entry.callDedupKey)
    }

    @Test
    fun aSentTextAnchorsTheBurst_repliesInsideTheWindowCoalesce() = runBlocking {
        settingsRepository.setSmsTrackingEnabled(true)
        createBondWithNumber()
        val t0 = now - 5 * 3_600_000L
        sms(id = 1, at = t0, incoming = false) // user texts first
        sms(id = 2, at = t0 + 3600_000L) // reply an hour later: same episode
        sms(id = 3, at = t0 + 4 * 3_600_000L) // long after: a new episode

        assertEquals(2, smsAutoSync.syncAllPeople())

        val keys = db.timelineDao().getAll().map { it.callDedupKey }.toSet()
        assertEquals(setOf("sms:1", "sms:3"), keys)
    }

    @Test
    fun textsInsideOneConversationBurstCoalesceToOneEntry() = runBlocking {
        settingsRepository.setSmsTrackingEnabled(true)
        createBondWithNumber()
        val t0 = now - 5 * 3_600_000L
        sms(id = 1, at = t0)
        sms(id = 2, at = t0 + 45 * 60_000L) // same episode, 45 min later
        sms(id = 3, at = t0 + 30 * 3_600_000L) // long after — a new episode

        assertEquals(2, smsAutoSync.syncAllPeople())

        val keys = db.timelineDao().getAll().map { it.callDedupKey }.toSet()
        assertEquals(setOf("sms:1", "sms:3"), keys)
    }

    @Test
    fun formattingVariantsOfTheSameNumberStillMatch() = runBlocking {
        settingsRepository.setSmsTrackingEnabled(true)
        createBondWithNumber(rawNumber = "0470123456")
        sms(id = 7, address = "0470 12 34 56")

        assertEquals(1, smsAutoSync.syncAllPeople())
    }

    @Test
    fun textsFromUnknownSendersAreIgnored() = runBlocking {
        settingsRepository.setSmsTrackingEnabled(true)
        createBondWithNumber()
        sms(id = 9, address = "+32479999999")

        assertEquals(0, smsAutoSync.syncAllPeople())
        assertTrue(db.timelineDao().getAll().isEmpty())
    }

    @Test
    fun resyncingDoesNotDuplicateEntries() = runBlocking {
        settingsRepository.setSmsTrackingEnabled(true)
        createBondWithNumber()
        sms(id = 5)

        assertEquals(1, smsAutoSync.syncAllPeople())
        assertEquals(0, smsAutoSync.syncAllPeople())
        assertEquals(1, db.timelineDao().getAll().size)
    }

    @Test
    fun nothingIsLoggedWhileTheToggleIsOff() = runBlocking {
        settingsRepository.setSmsTrackingEnabled(false)
        createBondWithNumber()
        sms(id = 5)

        assertEquals(0, smsAutoSync.syncAllPeople())
        assertTrue(db.timelineDao().getAll().isEmpty())
    }

    @Test
    fun aRevokedPermissionReadsAsUnavailableNotACrash() = runBlocking {
        settingsRepository.setSmsTrackingEnabled(true)
        createBondWithNumber()
        provider.denyAccess = true

        assertEquals(0, smsAutoSync.syncAllPeople())
        assertTrue(db.timelineDao().getAll().isEmpty())
    }
}
