package com.phonepvr.friends.data.discord

import androidx.room.Room
import com.phonepvr.friends.data.chat.ParsedDiscordNotification
import com.phonepvr.friends.data.db.FriendsDatabase
import com.phonepvr.friends.data.db.entity.PersonEntity
import com.phonepvr.friends.data.repository.PeopleRepository
import com.phonepvr.friends.domain.model.EntrySource
import com.phonepvr.friends.domain.model.InteractionType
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
 * Discord direct messages land in the timeline as DISCORD entries that move
 * the cadence clock, resolved by display name or recorded chat alias only
 * (Discord notifications carry no contact URI), one per conversation burst,
 * and never for archived or ambiguous bonds.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DiscordContactRepositoryTest {

    private lateinit var db: FriendsDatabase
    private lateinit var peopleRepository: PeopleRepository
    private lateinit var discordRepository: DiscordContactRepository

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), FriendsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        peopleRepository = PeopleRepository(db, db.personDao(), db.phoneNumberDao(), db.eventDao())
        discordRepository = DiscordContactRepository(db.personDao(), db.timelineDao())
    }

    @After
    fun tearDown() = db.close()

    private fun dmFrom(
        name: String,
        at: Long = 1_700_000_000_000L,
    ) = ParsedDiscordNotification(
        occurredAtMillis = at,
        displayName = name,
        dedupeKey = "discord:key:$at",
    )

    @Test
    fun matchesByDisplayNameAndLogsADiscordEntry() = runBlocking {
        val id = peopleRepository.createManualPerson(displayName = "alice.42")

        val result = discordRepository.record(dmFrom("alice.42"))

        assertEquals(DiscordRecordResult.LOGGED, result)
        val entry = db.timelineDao().getAll().single()
        assertEquals(id, entry.personId)
        assertEquals(InteractionType.DISCORD, entry.type)
        assertEquals(EntrySource.DISCORD_NOTIFICATION, entry.source)
        assertTrue(entry.countsAsContact)
    }

    @Test
    fun matchesByAliasWhenTheDiscordNameDiffersFromTheContactName() = runBlocking {
        val id = peopleRepository.createManualPerson(
            displayName = "Alice Smith",
            aliases = "alice.42",
        )

        val result = discordRepository.record(dmFrom("alice.42"))

        assertEquals(DiscordRecordResult.LOGGED, result)
        assertEquals(id, db.timelineDao().getAll().single().personId)
    }

    @Test
    fun unknownHandlesDoNotMatch() = runBlocking {
        peopleRepository.createManualPerson(displayName = "Alice Smith", aliases = "alice.42")

        val result = discordRepository.record(dmFrom("mallory"))

        assertEquals(DiscordRecordResult.NO_MATCHING_BOND, result)
        assertTrue(db.timelineDao().getAll().isEmpty())
    }

    @Test
    fun anAliasSharedByTwoBondsStaysAmbiguousAndIsDropped() = runBlocking {
        peopleRepository.createManualPerson(displayName = "Alice Smith", aliases = "pal")
        peopleRepository.createManualPerson(displayName = "Bob Jones", aliases = "pal")

        val result = discordRepository.record(dmFrom("pal"))

        assertEquals(DiscordRecordResult.NO_MATCHING_BOND, result)
        assertTrue(db.timelineDao().getAll().isEmpty())
    }

    @Test
    fun archivedBondsCollectNoDiscordHistory() = runBlocking {
        db.personDao().insert(
            PersonEntity(
                uuid = "u-archived",
                displayName = "Alice Smith",
                aliases = "alice.42",
                isArchived = true,
                createdAt = 1,
                updatedAt = 2,
            ),
        )

        val result = discordRepository.record(dmFrom("alice.42"))

        assertEquals(DiscordRecordResult.NO_MATCHING_BOND, result)
        assertTrue(db.timelineDao().getAll().isEmpty())
    }

    @Test
    fun followUpMessagesInsideTheBurstWindowAreCoalesced() = runBlocking {
        peopleRepository.createManualPerson(displayName = "alice.42")
        val t0 = 1_700_000_000_000L

        assertEquals(DiscordRecordResult.LOGGED, discordRepository.record(dmFrom("alice.42", t0)))
        assertEquals(
            DiscordRecordResult.WITHIN_BURST,
            discordRepository.record(dmFrom("alice.42", t0 + 60_000)),
        )
        assertEquals(1, db.timelineDao().getAll().size)
    }

    @Test
    fun redeliveredNotificationsAreDeduplicated() = runBlocking {
        peopleRepository.createManualPerson(displayName = "alice.42")
        val parsed = dmFrom("alice.42")

        assertEquals(DiscordRecordResult.LOGGED, discordRepository.record(parsed))
        assertEquals(DiscordRecordResult.DUPLICATE, discordRepository.record(parsed))
        assertEquals(1, db.timelineDao().getAll().size)
    }
}
