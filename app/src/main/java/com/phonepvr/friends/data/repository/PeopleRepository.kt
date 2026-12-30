package com.phonepvr.friends.data.repository

import androidx.room.withTransaction
import com.phonepvr.friends.data.db.FriendsDatabase
import com.phonepvr.friends.data.db.dao.EventDao
import com.phonepvr.friends.data.db.dao.PersonDao
import com.phonepvr.friends.data.db.dao.PhoneNumberDao
import com.phonepvr.friends.data.db.entity.EventEntity
import com.phonepvr.friends.data.db.entity.PersonEntity
import com.phonepvr.friends.data.db.entity.PhoneNumberEntity
import com.phonepvr.friends.data.db.relation.PersonWithDetails
import com.phonepvr.friends.domain.model.BondNameMatcher
import kotlinx.coroutines.flow.Flow
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PeopleRepository @Inject constructor(
    private val database: FriendsDatabase,
    private val personDao: PersonDao,
    private val phoneNumberDao: PhoneNumberDao,
    private val eventDao: EventDao,
) {
    fun observeActiveWithDetails(): Flow<List<PersonWithDetails>> =
        personDao.observeActiveWithDetails()

    fun observePersonWithDetails(id: Long): Flow<PersonWithDetails?> =
        personDao.observeWithDetails(id)

    suspend fun createPerson(
        person: PersonEntity,
        phoneNumbers: List<PhoneNumberEntity>,
        events: List<EventEntity>,
    ): Long = database.withTransaction {
        val newId = personDao.insert(person)
        phoneNumberDao.insertAll(phoneNumbers.map { it.copy(id = 0, personId = newId) })
        events.forEach { eventDao.insert(it.copy(id = 0, personId = newId)) }
        newId
    }

    /**
     * Creates a bond by name alone: no address-book contact, no phone numbers.
     * For people who exist only outside the address book — e.g. a Signal-only
     * contact known by username. The contacts reconciler leaves never-linked
     * bonds alone, call-log sync simply finds no numbers to match, and Signal
     * messages still resolve by display name. The name must be non-blank.
     */
    suspend fun createManualPerson(
        displayName: String,
        relationshipTag: String? = null,
        cadenceTargetDays: Int? = null,
        notes: String? = null,
        events: List<EventEntity> = emptyList(),
        aliases: String? = null,
    ): Long {
        val name = displayName.trim()
        require(name.isNotEmpty()) { "A manual bond needs a name." }
        val now = System.currentTimeMillis()
        return createPerson(
            person = PersonEntity(
                uuid = UUID.randomUUID().toString(),
                displayName = name,
                relationshipTag = relationshipTag?.trim()?.ifBlank { null },
                cadenceTargetDays = cadenceTargetDays,
                notes = notes?.trim()?.ifBlank { null },
                createdAt = now,
                updatedAt = now,
                aliases = BondNameMatcher.formatAliases(
                    BondNameMatcher.parseAliases(aliases),
                ),
            ),
            phoneNumbers = emptyList(),
            events = events,
        )
    }

    suspend fun updatePerson(
        person: PersonEntity,
        phoneNumbers: List<PhoneNumberEntity>,
        events: List<EventEntity>,
    ) {
        database.withTransaction {
            personDao.update(person)
            phoneNumberDao.deleteForPerson(person.id)
            phoneNumberDao.insertAll(phoneNumbers.map { it.copy(id = 0, personId = person.id) })
            eventDao.getForPerson(person.id).forEach { eventDao.delete(it) }
            events.forEach { eventDao.insert(it.copy(id = 0, personId = person.id)) }
        }
    }

    suspend fun deletePerson(person: PersonEntity) {
        personDao.delete(person)
    }

    /**
     * Removes the bonds with these ids, with their history, in one transaction.
     * Address-book contacts are not touched: a bond only points at one.
     */
    suspend fun deletePeople(ids: Collection<Long>): Int =
        if (ids.isEmpty()) 0 else personDao.deleteByIds(ids.distinct())

    /** Inline cadence update used by the Person Detail tap-the-card flow. */
    suspend fun setCadenceTargetDays(personId: Long, days: Int?) {
        personDao.setCadenceTargetDays(personId, days, System.currentTimeMillis())
    }

    /** Used by the inline "Add birthday / anniversary" prompt on Person Detail. */
    suspend fun addEvent(event: EventEntity) {
        eventDao.insert(event.copy(id = 0))
    }

    /** Used by the inline tap-to-edit flow on Person Detail event slots. */
    suspend fun updateEvent(event: EventEntity) {
        eventDao.update(event)
    }

    /** One-time backfill: any person with a null cadence picks up [days]. */
    suspend fun backfillMissingCadence(days: Int): Int =
        personDao.backfillMissingCadence(days, System.currentTimeMillis())
}
