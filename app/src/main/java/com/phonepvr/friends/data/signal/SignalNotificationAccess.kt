package com.phonepvr.friends.data.signal

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import com.phonepvr.friends.service.SignalNotificationListenerService

/**
 * Whether Android has granted Bondwidth notification-listener access, and
 * the system Settings screen where the user grants it.
 *
 * Notification access is a special-access grant the user flips by hand in
 * Settings — an app can only deep-link there, never grant it to itself.
 * Declaring the listener service in the manifest is not enough, and on
 * Android 13+ sideloaded installs the toggle starts greyed out until the
 * user allows restricted settings for Bondwidth in its App info.
 */
object SignalNotificationAccess {

    fun isGranted(context: Context): Boolean {
        val component = ComponentName(context, SignalNotificationListenerService::class.java)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            // API 27+: checks this exact listener component.
            context.getSystemService(NotificationManager::class.java)
                ?.isNotificationListenerAccessGranted(component) == true
        } else {
            NotificationManagerCompat.getEnabledListenerPackages(context)
                .contains(context.packageName)
        }
    }

    /** Deep link to this app's toggle (API 30+), else the full listener list. */
    fun settingsIntent(context: Context): Intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val component = ComponentName(context, SignalNotificationListenerService::class.java)
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component.flattenToString())
        } else {
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        }
}
