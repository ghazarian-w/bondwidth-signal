package com.phonepvr.friends.service

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.phonepvr.friends.data.chat.ChatNotificationExtractor
import com.phonepvr.friends.data.chat.DiscordNotificationParser
import com.phonepvr.friends.data.chat.SignalNotificationParser
import com.phonepvr.friends.data.discord.DiscordContactRepository
import com.phonepvr.friends.data.settings.SettingsRepository
import com.phonepvr.friends.data.signal.SignalContactRepository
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
 * Notices incoming Signal and Discord chats so they can count toward a bond's
 * cadence, for people whose staying-in-touch happens in chat apps rather than
 * over the phone network.
 *
 * Neither app exposes an API (Signal also encrypts its database inside its
 * own sandbox), so the notification each posts for an incoming message is the
 * only sanctioned signal a third-party app gets. Android hands those
 * notifications to this service only after the user grants notification
 * access in system Settings; the in-app toggles (default off, one per app)
 * gate processing on top of that, so Bondwidth looks at nothing until both
 * the system grant and the relevant toggle are on.
 *
 * One service serves both apps: Android's notification-access screen lists
 * listener components, and two chat apps behind one grant is the least
 * surprising shape. The per-app parsers still filter by package themselves.
 *
 * Only attribution metadata is used — who the notification is from and
 * when — never message text (see the parsers). Everything is funnelled into
 * the timeline by the per-app repositories, which apply the burst rule so a
 * chatty conversation logs once per episode.
 *
 * Deliberately no backfill in onListenerConnected: replaying whatever is
 * sitting in the shade would backdate a burst of entries the user never
 * asked to reconstruct. Tracking starts from the next incoming message.
 */
@AndroidEntryPoint
class ChatNotificationListenerService : NotificationListenerService() {

    @Inject lateinit var settingsRepository: SettingsRepository

    @Inject lateinit var signalContactRepository: SignalContactRepository

    @Inject lateinit var discordContactRepository: DiscordContactRepository

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        scope.launch {
            try {
                val settings = settingsRepository.settings.first()
                when (sbn.packageName) {
                    in SignalNotificationParser.SUPPORTED_PACKAGES -> {
                        if (!settings.signalTrackingEnabled) return@launch
                        val parsed = SignalNotificationParser.parse(
                            ChatNotificationExtractor.extract(sbn),
                        ) ?: return@launch
                        signalContactRepository.record(parsed)
                    }
                    DiscordNotificationParser.PACKAGE -> {
                        if (!settings.discordTrackingEnabled) return@launch
                        val parsed = DiscordNotificationParser.parse(
                            ChatNotificationExtractor.extract(sbn),
                        ) ?: return@launch
                        discordContactRepository.record(parsed)
                    }
                }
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
