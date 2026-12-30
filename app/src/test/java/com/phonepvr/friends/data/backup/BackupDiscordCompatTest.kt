package com.phonepvr.friends.data.backup

import com.phonepvr.friends.data.db.entity.TimelineEntryEntity
import com.phonepvr.friends.domain.model.EntrySource
import com.phonepvr.friends.domain.model.InteractionType
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Discord entries are part of the backup file format from schema v6 on: older
 * builds must refuse a v6 backup cleanly (see BackupManager's version check)
 * instead of crashing on an enum they do not know, and v5-and-older backups
 * must still restore. Mirrors the Signal vocabulary guard from schema v4.
 */
class BackupDiscordCompatTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Test
    fun discordEntriesRoundTripThroughBackupModels() {
        val entry = TimelineEntryEntity(
            id = 9,
            personId = 3,
            occurredAt = 123_456L,
            type = InteractionType.DISCORD,
            source = EntrySource.DISCORD_NOTIFICATION,
            countsAsContact = true,
            callDedupKey = "discord:key:123456",
            createdAt = 123_999L,
        )
        val restored = entry.toBackup().toEntity()
        assertEquals(entry.type, restored.type)
        assertEquals(entry.source, restored.source)
        assertEquals(entry.occurredAt, restored.occurredAt)
        assertEquals(entry.callDedupKey, restored.callDedupKey)
    }

    @Test
    fun discordVocabularyRequiresSchemaV6OrNewer() {
        assertTrue(
            "DISCORD entries need backup schema >= 6 so older builds refuse them " +
                "instead of crashing in InteractionType.valueOf",
            BACKUP_SCHEMA_VERSION >= 6,
        )
    }
}
