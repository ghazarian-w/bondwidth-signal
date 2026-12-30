package com.phonepvr.friends.data.settings

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Discord tracking reads the user's Discord direct messages, so it stays off
 * until they switch it on — same opt-in shape as Signal tracking, and
 * deliberately absent from the backup snapshot (notification access is
 * granted per device, in system Settings, and shared with Signal tracking).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DiscordTrackingSettingsTest {

    private val repo = SettingsRepository(RuntimeEnvironment.getApplication())

    // The DataStore file survives across test methods in the Robolectric
    // sandbox and JUnit does not guarantee method order, so each test puts
    // the toggle where it needs it instead of assuming a pristine start.

    @Test
    fun `discord tracking is off until switched on`() = runBlocking {
        repo.setDiscordTrackingEnabled(false)
        assertFalse(repo.settings.first().discordTrackingEnabled)

        repo.setDiscordTrackingEnabled(true)
        assertTrue(repo.settings.first().discordTrackingEnabled)

        repo.setDiscordTrackingEnabled(false)
        assertFalse(repo.settings.first().discordTrackingEnabled)
    }

    @Test
    fun `discord tracking is not part of the backup snapshot`() = runBlocking {
        repo.setDiscordTrackingEnabled(true)
        try {
            assertFalse(repo.snapshot().containsKey("discord_tracking_enabled"))
        } finally {
            repo.setDiscordTrackingEnabled(false)
        }
    }
}
