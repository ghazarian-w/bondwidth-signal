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
 * Signal tracking reads the user's Signal notifications, so it stays off
 * until they switch it on — same opt-in shape as the other device-local
 * toggles, and deliberately absent from the backup snapshot (notification
 * access is granted per device, in system Settings).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SignalTrackingSettingsTest {

    private val repo = SettingsRepository(RuntimeEnvironment.getApplication())

    @Test
    fun `signal tracking is off until switched on`() = runBlocking {
        assertFalse(repo.settings.first().signalTrackingEnabled)

        repo.setSignalTrackingEnabled(true)
        assertTrue(repo.settings.first().signalTrackingEnabled)

        repo.setSignalTrackingEnabled(false)
        assertFalse(repo.settings.first().signalTrackingEnabled)
    }

    @Test
    fun `signal tracking is not part of the backup snapshot`() = runBlocking {
        repo.setSignalTrackingEnabled(true)
        assertFalse(repo.snapshot().containsKey("signal_tracking_enabled"))
    }
}
