package com.elitedarkkaiser.redmagic

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat

/** Whether this app may post notifications, and the ways of asking to. */
internal object NotificationAccess {

    /** Asked for at runtime from Android 13. Before that there was nothing to ask. */
    const val PERMISSION: String = Manifest.permission.POST_NOTIFICATIONS

    /** An Activity that can put the system's own question to the user. */
    interface Host {
        /** [onResult] is told whether notifications can be posted once the user has answered. */
        fun requestNotifications(onResult: (Boolean) -> Unit)
    }

    /** The permission itself. True on every Android that never asked for it. */
    fun granted(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, PERMISSION) == PackageManager.PERMISSION_GRANTED

    /** Whether one posted now would be shown: the permission, and the app not being silenced. */
    fun allowed(context: Context): Boolean =
        context.getSystemService(NotificationManager::class.java)?.areNotificationsEnabled() == true

    /** The system's page of this app's notifications, where they are allowed and tuned. */
    fun openSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }
}
