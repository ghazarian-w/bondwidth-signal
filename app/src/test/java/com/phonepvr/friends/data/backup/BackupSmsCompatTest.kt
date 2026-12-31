package com.phonepvr.friends.data.backup

import com.phonepvr.friends.data.db.entity.TimelineEntryEntity
import com.phonepvr.friends.domain.model.EntrySource
import com.phonepvr.friends.domain.model.InteractionType
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * SMS-sync entries are part of the backup file format from schema v7 on: older
 * builds must refuse a v7 backup cleanly (see BackupManager's version check)
 * instead of crashing on an enum they do not know, and v6-and-older backups
 * must still restore. Mirrors the Signal (v4) and Discord (v6) guards; the
 * interaction type itself stays MESSAGE, only the source is new.
 */
class BackupSmsCompatTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Test
    fun smsEntriesRoundTripThroughBackupModels() {
        val entry = TimelineEntryEntity(
            id = 9,
            personId = 3,
            occurredAt = 123_456L,
            type = InteractionType.MESSAGE,
            source = EntrySource.SMS_NOTIFICATION,
            countsAsContact = true,
            callDedupKey = "sms:42",
            createdAt = 123_999L,
        )
        val restored = entry.toBackup().toEntity()
        assertEquals(entry.type, restored.type)
        assertEquals(entry.source, restored.source)
        assertEquals(entry.occurredAt, restored.occurredAt)
        assertEquals(entry.callDedupKey, restored.callDedupKey)
    }

    @Test
    fun smsVocabularyRequiresSchemaV7OrNewer() {
        assertTrue(
            "SMS_NOTIFICATION entries need backup schema >= 7 so older builds " +
                "refuse them instead of crashing in EntrySource.valueOf",
            BACKUP_SCHEMA_VERSION >= 7,
        )
    }
}
