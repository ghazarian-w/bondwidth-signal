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
 * SMS tracking reads the user's text messages (metadata only), so it stays
 * off until they switch it on — same opt-in shape as the chat trackers, and
 * deliberately absent from the backup snapshot (the READ_SMS grant is
 * per-device and cannot travel).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SmsTrackingSettingsTest {

    private val repo = SettingsRepository(RuntimeEnvironment.getApplication())

    // The DataStore file survives across test methods in the Robolectric
    // sandbox and JUnit does not guarantee method order, so each test puts
    // the toggle where it needs it instead of assuming a pristine start.

    @Test
    fun `sms tracking is off until switched on`() = runBlocking {
        repo.setSmsTrackingEnabled(false)
        assertFalse(repo.settings.first().smsTrackingEnabled)

        repo.setSmsTrackingEnabled(true)
        assertTrue(repo.settings.first().smsTrackingEnabled)

        repo.setSmsTrackingEnabled(false)
        assertFalse(repo.settings.first().smsTrackingEnabled)
    }

    @Test
    fun `sms tracking is not part of the backup snapshot`() = runBlocking {
        repo.setSmsTrackingEnabled(true)
        try {
            assertFalse(repo.snapshot().containsKey("sms_tracking_enabled"))
        } finally {
            repo.setSmsTrackingEnabled(false)
        }
    }
}
