package com.example.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

object ZoyaNotificationHelper {

    const val UPDATES_CHANNEL_ID = "ZOYA_UPDATES_CHANNEL"
    const val SECURITY_CHANNEL_ID = "ZOYA_SECURITY_CHANNEL"
    const val EXTRA_OPEN_NOTIFICATIONS = "open_notifications"
    const val EXTRA_OPEN_INTRUDER_VAULT = "open_intruder_vault"

    private const val PREFS_NAME = "ZoyaPrefs"
    private const val KEY_UPDATES_ENABLED = "updates_notifications_enabled"

    fun isUpdateNotificationsEnabled(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_UPDATES_ENABLED, true)
    }

    fun setUpdateNotificationsEnabled(context: Context, enabled: Boolean) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_UPDATES_ENABLED, enabled).apply()
    }

    fun canPostSystemNotifications(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun ensureUpdatesChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                UPDATES_CHANNEL_ID,
                "Zoya Updates & Controls",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Zoya app notifications and background controls"
            }
            manager.createNotificationChannel(channel)
        }
    }

    fun ensureSecurityChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                SECURITY_CHANNEL_ID,
                "Zoya Intruder & Security Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Alerts when an intruder tries a wrong lock-screen PIN or password"
            }
            manager.createNotificationChannel(channel)
        }
    }
}
