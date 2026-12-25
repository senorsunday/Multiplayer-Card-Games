package com.cardgames.app.network

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import com.cardgames.app.MainActivity
import com.cardgames.core.catalog.GameplayLocalization

/**
 * Lightweight Foreground Service keeping [LocalWebHostServer] alive when the host locks
 * their screen or switches apps during a Local Wi-Fi browser multiplayer game.
 */
class LocalWebHostService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            onStopRequested?.invoke()
            stopForegroundCompat()
            stopSelf()
            return START_NOT_STICKY
        }

        val url = intent?.getStringExtra(EXTRA_SERVER_URL).orEmpty()
        val localeTag = intent?.getStringExtra(EXTRA_LOCALE_TAG) ?: "en"
        ensureChannel(localeTag)
        val notification = buildNotification(url, localeTag)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }.onFailure { err ->
            android.util.Log.w("LocalWebHostService", "Failed to enter foreground state; stopping service", err)
            stopSelf()
            return START_NOT_STICKY
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopForegroundCompat()
        super.onDestroy()
    }

    private fun stopForegroundCompat() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        }
    }

    private fun ensureChannel(localeTag: String) {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        // Creating it again keeps the user's settings and only renames it, for a changed language.
        val channel = NotificationChannel(
            CHANNEL_ID,
            GameplayLocalization.app("localWiFiBrowserHost", localeTag),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(url: String, localeTag: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, LocalWebHostService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val bodyText = if (url.isNotBlank()) GameplayLocalization.app("guestsCanJoinAtFormat", localeTag, url) else GameplayLocalization.app("hostNotificationActive", localeTag)
        val stopAction = Notification.Action.Builder(null, GameplayLocalization.app("stopHost", localeTag), stopPending).build()

        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(GameplayLocalization.app("hostNotificationTitle", localeTag))
            .setContentText(bodyText)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPending)
            .addAction(stopAction)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "mcg_local_web_host"
        private const val NOTIFICATION_ID = 4209
        private const val ACTION_START = "com.cardgames.app.action.START_WEB_HOST"
        private const val ACTION_STOP = "com.cardgames.app.action.STOP_WEB_HOST"
        private const val EXTRA_SERVER_URL = "extra_server_url"
        private const val EXTRA_LOCALE_TAG = "extra_locale_tag"

        @Volatile
        var onStopRequested: (() -> Unit)? = null

        /** The host (one app screen's ViewModel) that owns the running Browser Host, if any. */
        @Volatile
        private var owner: Any? = null

        /** Makes [host] the Browser Host's owner, with [onStop] for the notification's Stop action. */
        @Synchronized
        fun claim(host: Any, onStop: () -> Unit) {
            owner = host
            onStopRequested = onStop
        }

        /**
         * Gives up [host]'s ownership. Returns true when it was the owner, so only the owning host clears
         * the Stop callback and stops the foreground service; another screen's newer host keeps both.
         */
        @Synchronized
        fun release(host: Any): Boolean {
            if (owner !== host) return false
            owner = null
            onStopRequested = null
            return true
        }

        /**
         * Requests foreground protection for the web host. Returns false when Android rejects the
         * launch (for example when the app is already in the background), so the caller can tell the
         * host that the browser table only stays alive while the app is in the foreground.
         */
        fun start(context: Context, url: String, localeTag: String): Boolean {
            return runCatching {
                val intent = Intent(context, LocalWebHostService::class.java).apply {
                    action = ACTION_START
                    putExtra(EXTRA_SERVER_URL, url)
                    putExtra(EXTRA_LOCALE_TAG, localeTag)
                }
                context.startForegroundService(intent)
            }.onFailure { err ->
                android.util.Log.w("LocalWebHostService", "Foreground service launch rejected", err)
            }.isSuccess
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, LocalWebHostService::class.java))
            }
        }
    }
}
