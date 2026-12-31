package com.phonepvr.friends.data.sms

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Telephony
import androidx.core.content.ContextCompat
import com.phonepvr.friends.data.repository.SmsAutoSync
import com.phonepvr.friends.widget.refreshUpcomingWidgets
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Watches the SMS provider and re-runs [SmsAutoSync.syncAllPeople] any time
 * it changes, so texts arriving while the process is alive land in the
 * timeline (and the widget) within a couple of seconds. The SMS counterpart
 * of CallLogChangeObserver; the sync itself checks the tracking toggle, so
 * this observer is inert while SMS tracking is off.
 *
 * The provider fires onChange in bursts (one per message row written), so
 * notifications are funneled through a debounced [MutableSharedFlow] that
 * only runs the suspend body once the dust settles.
 *
 * No-op when [Manifest.permission.READ_SMS] is not granted: registering an
 * observer against the SMS provider throws SecurityException on some OEMs
 * without the permission.
 */
@Singleton
class SmsChangeObserver @Inject constructor(
    @ApplicationContext private val context: Context,
    private val smsAutoSync: SmsAutoSync,
) {
    private val handler = Handler(Looper.getMainLooper())
    private var observer: ContentObserver? = null
    private val triggers = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    @OptIn(FlowPreview::class)
    fun start(scope: CoroutineScope) {
        if (observer != null) return
        if (ContextCompat.checkSelfPermission(
                context, Manifest.permission.READ_SMS,
            ) != PackageManager.PERMISSION_GRANTED
        ) return
        triggers
            .debounce(1_000)
            .onEach {
                runCatching { smsAutoSync.syncAllPeople() }
                // Belt-and-braces: the timeline write already redraws via the
                // widget observer, but force a refresh here too.
                runCatching { refreshUpcomingWidgets(context) }
            }
            .flowOn(Dispatchers.IO)
            .launchIn(scope)
        val obs = object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) {
                triggers.tryEmit(Unit)
            }
        }
        context.contentResolver.registerContentObserver(
            Telephony.Sms.CONTENT_URI, true, obs,
        )
        observer = obs
    }

    fun stop() {
        observer?.let { context.contentResolver.unregisterContentObserver(it) }
        observer = null
    }
}
