package com.phonepvr.friends.data.backup

import com.phonepvr.friends.data.db.entity.PersonEntity
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupAliasesTest {

    private fun person(aliases: String?) = PersonEntity(
        id = 7,
        uuid = "u-7",
        displayName = "Alice Smith",
        createdAt = 100,
        updatedAt = 200,
        aliases = aliases,
    )

    @Test
    fun aliasesSurviveAnEntityRoundTrip() {
        val entity = person("alice.42\nally")
        assertEquals(entity.aliases, entity.toBackup().toEntity().aliases)
        assertEquals("alice.42\nally", entity.toBackup().aliases)
    }

    @Test
    fun aV4BackupWithoutAliasesStillImports() {
        // A person object as written by backup schema v4 (no aliases field).
        val v4PersonJson = """
            {"schemaVersion":4,"exportedAt":1,"people":[
              {"id":1,"uuid":"u1","displayName":"Mom","isArchived":false,
               "createdAt":100,"updatedAt":200}],
             "phoneNumbers":[],"events":[],"timelineEntries":[]}
        """.trimIndent()
        val backup = Json.decodeFromString<BackupFile>(v4PersonJson)
        val restored = backup.people.single().toEntity()
        assertNull(restored.aliases)
        assertEquals("Mom", restored.displayName)
    }

    @Test
    fun schemaVersionIsAtLeast5ForAliases() {
        // v5 added aliases; later versions (v6: Discord vocabulary) keep them.
        assertTrue(BACKUP_SCHEMA_VERSION >= 5)
    }
}
