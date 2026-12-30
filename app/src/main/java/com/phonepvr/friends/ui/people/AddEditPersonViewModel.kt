package com.phonepvr.friends.ui.people

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.phonepvr.friends.data.db.entity.EventEntity
import com.phonepvr.friends.data.contacts.BondContactMatcher
import com.phonepvr.friends.data.db.entity.PersonEntity
import com.phonepvr.friends.data.db.entity.PhoneNumberEntity
import com.phonepvr.friends.data.repository.PeopleRepository
import com.phonepvr.friends.data.settings.SettingsRepository
import com.phonepvr.friends.domain.model.BondNameMatcher
import com.phonepvr.friends.domain.model.EventType
import com.phonepvr.friends.ui.common.packDateDigits
import com.phonepvr.friends.ui.common.parseDateDigits
import com.phonepvr.friends.ui.navigation.Routes
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Raw digit string (0–8 chars) backing the masked DD/MM/YYYY field. A length
 * of 4 means "year omitted", 8 means full date; anything else is in-progress
 * input.
 */
data class DateFields(val digits: String = "")

data class PersonFormState(
    /**
     * The bond's name. Read-only when the bond is linked to an address-book
     * contact (the contact owns it); editable for manual bonds, which have
     * no contact — see [nameEditable].
     */
    val displayName: String = "",
    /** True when creating a bond, or editing one with no linked contact. */
    val nameEditable: Boolean = false,
    val relationshipTag: String = "",
    val cadenceTargetDays: String = "",
    val notes: String = "",
    val birthday: DateFields = DateFields(),
    val anniversary: DateFields = DateFields(),
    val loading: Boolean = false,
    /**
     * Other names this person writes under in chat apps (Signal, Discord, …),
     * one per line in the form. Always editable — aliases are bond-owned,
     * even when the name comes from the address book.
     */
    val aliases: String = "",
)

@HiltViewModel
class AddEditPersonViewModel @Inject constructor(
    private val repository: PeopleRepository,
    settingsRepository: SettingsRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val personId: Long? = savedStateHandle.get<Long>(Routes.PERSON_ID_ARG)
    val isEditing: Boolean = personId != null

    private val _form = MutableStateFlow(PersonFormState())
    val form: StateFlow<PersonFormState> = _form.asStateFlow()

    private var loadedPerson: PersonEntity? = null

    // Phones are owned by the linked contact, not edited here; keep them as
    // loaded so save() preserves them (they back call-matching).
    private var loadedPhones: List<PhoneNumberEntity> = emptyList()

    init {
        if (personId != null) {
            _form.value = _form.value.copy(loading = true)
            viewModelScope.launch {
                val details = repository.observePersonWithDetails(personId).first()
                if (details != null) {
                    loadedPerson = details.person
                    loadedPhones = details.phoneNumbers
                    _form.value = PersonFormState(
                        displayName = details.person.displayName,
                        nameEditable = !BondContactMatcher.isLinked(details.person),
                        relationshipTag = details.person.relationshipTag.orEmpty(),
                        cadenceTargetDays = details.person.cadenceTargetDays?.toString().orEmpty(),
                        notes = details.person.notes.orEmpty(),
                        aliases = details.person.aliases.orEmpty(),
                        birthday = details.events
                            .firstOrNull { it.type == EventType.BIRTHDAY }
                            ?.toDateFields() ?: DateFields(),
                        anniversary = details.events
                            .firstOrNull { it.type == EventType.WEDDING_ANNIVERSARY }
                            ?.toDateFields() ?: DateFields(),
                        loading = false,
                    )
                } else {
                    _form.value = _form.value.copy(loading = false)
                }
            }
        } else {
            // Manual creation: the name is the user's to type (there is no
            // linked contact to take it from).
            _form.value = _form.value.copy(nameEditable = true)
            // Pre-fill the cadence for a new person from the configured default.
            viewModelScope.launch {
                val defaultCadence = settingsRepository.settings.first().defaultCadenceDays
                if (_form.value.cadenceTargetDays.isEmpty()) {
                    _form.value = _form.value.copy(
                        cadenceTargetDays = defaultCadence.toString(),
                    )
                }
            }
        }
    }

    fun onDisplayNameChange(value: String) {
        _form.value = _form.value.copy(displayName = value)
    }

    fun onTagChange(value: String) {
        _form.value = _form.value.copy(relationshipTag = value)
    }

    fun onCadenceChange(value: String) {
        if (value.all { it.isDigit() }) {
            _form.value = _form.value.copy(cadenceTargetDays = value)
        }
    }

    fun onAliasesChange(value: String) {
        _form.value = _form.value.copy(aliases = value)
    }

    fun onNotesChange(value: String) {
        _form.value = _form.value.copy(notes = value)
    }

    fun updateBirthday(transform: (DateFields) -> DateFields) {
        _form.value = _form.value.copy(birthday = transform(_form.value.birthday))
    }

    fun updateAnniversary(transform: (DateFields) -> DateFields) {
        _form.value = _form.value.copy(anniversary = transform(_form.value.anniversary))
    }

    fun save(onSaved: () -> Unit) {
        val state = _form.value
        val events = listOfNotNull(
            state.birthday.toEvent(EventType.BIRTHDAY),
            state.anniversary.toEvent(EventType.WEDDING_ANNIVERSARY),
        )
        val cadence = state.cadenceTargetDays.toIntOrNull()?.takeIf { it > 0 }
        val tag = state.relationshipTag.trim().ifBlank { null }
        val notes = state.notes.trim().ifBlank { null }
        val existing = loadedPerson

        if (existing == null) {
            // Manual creation: a name-only bond with no linked contact and no
            // numbers (e.g. someone only reachable on Signal by username).
            val name = state.displayName.trim()
            if (name.isEmpty()) return
            viewModelScope.launch {
                repository.createManualPerson(
                    displayName = name,
                    relationshipTag = tag,
                    cadenceTargetDays = cadence,
                    notes = notes,
                    events = events,
                    aliases = BondNameMatcher.formatAliases(
                        BondNameMatcher.parseAliases(state.aliases),
                    ),
                )
                onSaved()
            }
            return
        }

        viewModelScope.launch {
            // The name is only ours to change when no contact owns it; a
            // blanked-out name field never erases an existing bond's name.
            val newName = if (state.nameEditable && state.displayName.isNotBlank()) {
                state.displayName.trim()
            } else {
                existing.displayName
            }
            repository.updatePerson(
                person = existing.copy(
                    displayName = newName,
                    relationshipTag = tag,
                    cadenceTargetDays = cadence,
                    notes = notes,
                    aliases = BondNameMatcher.formatAliases(
                        BondNameMatcher.parseAliases(state.aliases),
                    ),
                    updatedAt = System.currentTimeMillis(),
                ),
                // Phones are owned by the contact — pass the loaded set back
                // unchanged so updatePerson's replace doesn't wipe them.
                phoneNumbers = loadedPhones,
                events = events,
            )
            onSaved()
        }
    }

    fun delete(onDeleted: () -> Unit) {
        val existing = loadedPerson ?: return
        viewModelScope.launch {
            repository.deletePerson(existing)
            onDeleted()
        }
    }
}

private fun EventEntity.toDateFields(): DateFields =
    DateFields(digits = packDateDigits(day = day, month = month, year = year))

private fun DateFields.toEvent(type: EventType): EventEntity? {
    val parsed = parseDateDigits(digits) ?: return null
    return EventEntity(
        personId = 0,
        type = type,
        month = parsed.month,
        day = parsed.day,
        year = parsed.year,
    )
}
