package com.phonepvr.friends.data.backup

import com.phonepvr.friends.data.db.entity.TimelineEntryEntity
import com.phonepvr.friends.domain.model.EntrySource
import com.phonepvr.friends.domain.model.InteractionType
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Signal entries are part of the backup file format from schema v4 on: older
 * builds must refuse a v4 backup cleanly (see BackupManager's version check)
 * instead of crashing on an enum they do not know, and v3-and-older backups
 * must still restore.
 */
class BackupSignalCompatTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Test
    fun signalEntriesRoundTripThroughBackupModels() {
        val entry = TimelineEntryEntity(
            id = 9,
            personId = 3,
            occurredAt = 123_456L,
            type = InteractionType.SIGNAL,
            source = EntrySource.SIGNAL_NOTIFICATION,
            countsAsContact = true,
            callDedupKey = "signal:key:123456",
            createdAt = 123_999L,
        )
        val restored = entry.toBackup().toEntity()
        assertEquals(entry.type, restored.type)
        assertEquals(entry.source, restored.source)
        assertEquals(entry.occurredAt, restored.occurredAt)
        assertEquals(entry.callDedupKey, restored.callDedupKey)
    }

    @Test
    fun signalVocabularyRequiresSchemaV4OrNewer() {
        assertTrue(
            "SIGNAL entries need backup schema >= 4 so older builds refuse them " +
                "instead of crashing in InteractionType.valueOf",
            BACKUP_SCHEMA_VERSION >= 4,
        )
    }

    @Test
    fun aV3BackupWithOnlyCallEntries_stillRestores() {
        val v3Entry = """
            {"id":5,"personId":2,"occurredAt":777,"type":"CALL","note":null,
             "source":"CALL_LOG","countsAsContact":true,"callDedupKey":"call:1",
             "callDirection":"OUTGOING","callDurationSeconds":95,"createdAt":778}
        """.trimIndent()
        val restored = json.decodeFromString(BackupTimelineEntry.serializer(), v3Entry).toEntity()
        assertEquals(InteractionType.CALL, restored.type)
        assertEquals(EntrySource.CALL_LOG, restored.source)
        assertEquals(95L, restored.callDurationSeconds)
    }
}
