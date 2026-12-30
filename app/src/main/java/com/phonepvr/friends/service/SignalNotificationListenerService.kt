package com.phonepvr.friends.service

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.phonepvr.friends.data.settings.SettingsRepository
import com.phonepvr.friends.data.signal.SignalContactRepository
import com.phonepvr.friends.data.signal.SignalNotificationExtractor
import com.phonepvr.friends.data.signal.SignalNotificationParser
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Notices incoming Signal chats so they can count toward a bond's cadence,
 * for people whose staying-in-touch happens over Signal rather than the
 * phone network.
 *
 * Signal exposes no API and encrypts its database inside its own sandbox,
 * so the notification it posts for each incoming message is the only
 * sanctioned signal a third-party app gets. Android hands those
 * notifications to this service only after the user grants notification
 * access in system Settings; the in-app toggle (default off) gates
 * processing on top of that, so Bondwidth looks at nothing until both are
 * on.
 *
 * Only attribution metadata is used — who the notification is from and
 * when — never message text (see SignalNotificationParser). Everything is
 * funnelled into the timeline by [SignalContactRepository], which applies
 * the burst rule so a chatty conversation logs once per episode.
 *
 * Deliberately no backfill in onListenerConnected: replaying whatever is
 * sitting in the shade would backdate a burst of entries the user never
 * asked to reconstruct. Tracking starts from the next incoming message.
 */
@AndroidEntryPoint
class SignalNotificationListenerService : NotificationListenerService() {

    @Inject lateinit var settingsRepository: SettingsRepository

    @Inject lateinit var signalContactRepository: SignalContactRepository

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        scope.launch {
            try {
                if (!settingsRepository.settings.first().signalTrackingEnabled) return@launch
                val parsed = SignalNotificationParser.parse(
                    SignalNotificationExtractor.extract(sbn),
                ) ?: return@launch
                signalContactRepository.record(parsed)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // A notification listener must never take the system down
                // with it; a dropped detection is picked up by the next one.
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
