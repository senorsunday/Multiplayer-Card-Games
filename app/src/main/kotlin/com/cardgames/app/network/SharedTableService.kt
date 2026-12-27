package com.cardgames.app.network

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import com.cardgames.app.R
import com.cardgames.core.catalog.GameplayLocalization

/**
 * Keeps a table with other people connected while the app is in the background, so that it can alert the
 * Player to their turn. Without it Android stops the app within seconds (10 on Android 14), and neither
 * moves nor turns arrive. [com.cardgames.app.BackgroundTable] starts and stops it.
 */
class SharedTableService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val localeTag = intent?.getStringExtra(EXTRA_LOCALE_TAG) ?: "en"
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                GameplayLocalization.app("openTableNotificationTitle", localeTag),
                NotificationManager.IMPORTANCE_LOW
            ).apply { setShowBadge(false) }
        )
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(GameplayLocalization.app("openTableNotificationTitle", localeTag))
            .setContentText(GameplayLocalization.app("openTableNotificationText", localeTag))
            .setOngoing(true)
            .setContentIntent(TurnNotifier.openGame(this))
            .build()
        val entered = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }.onFailure { android.util.Log.w(TAG, "Failed to enter foreground state; stopping service", it) }.isSuccess
        running = this
        if (!entered || !isWanted) stopSelf()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        if (running === this) running = null
        super.onDestroy()
    }

    companion object {
        private const val TAG = "SharedTableService"
        private const val CHANNEL_ID = "mcg_open_table"
        private const val NOTIFICATION_ID = 4211
        private const val EXTRA_LOCALE_TAG = "extra_locale_tag"

        // Both are used on the main thread only.
        private var running: SharedTableService? = null
        private var isWanted = false

        /** Call it as the app leaves the screen: Android refuses a start from further in the background. */
        fun start(context: Context, localeTag: String) {
            isWanted = true
            runCatching {
                context.startForegroundService(Intent(context, SharedTableService::class.java).putExtra(EXTRA_LOCALE_TAG, localeTag))
            }.onFailure { android.util.Log.w(TAG, "Foreground service launch rejected", it) }
        }

        /**
         * Stops the service. One that is still starting stops itself once it is up, because Android ends an
         * app whose service is stopped before it has shown its notification.
         */
        fun stop() {
            isWanted = false
            running?.stopSelf()
        }
    }
}
