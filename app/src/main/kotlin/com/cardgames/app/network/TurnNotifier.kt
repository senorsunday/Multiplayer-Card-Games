package com.cardgames.app.network

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.cardgames.app.MainActivity
import com.cardgames.app.R
import com.cardgames.core.catalog.GameplayLocalization

/** The notification that says it's this Player's turn. It is made on the phone; no server is involved. */
class TurnNotifier(private val context: Context) {
    private val manager: NotificationManager? = context.getSystemService(NotificationManager::class.java)

    fun canNotify(): Boolean = canNotify(context)

    /** Names the [game] but no cards, because it can show on the lock screen. */
    fun show(game: String, localeTag: String) {
        val title = GameplayLocalization.ui("yourTurnAlert", localeTag)
        // Creating it again keeps the user's settings and only renames it, for a changed language.
        manager?.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, GameplayLocalization.settings("turnAlerts", localeTag), NotificationManager.IMPORTANCE_HIGH)
        )
        val notification = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(GameplayLocalization.ui("yourTurnAlertFormat", localeTag, game))
            .setCategory(Notification.CATEGORY_EVENT)
            .setAutoCancel(true)
            .setContentIntent(openGame(context))
            .build()
        manager?.notify(NOTIFICATION_ID, notification)
    }

    fun withdraw() {
        manager?.cancel(NOTIFICATION_ID)
    }

    companion object {
        private const val CHANNEL_ID = "mcg_your_turn"
        private const val NOTIFICATION_ID = 4210

        fun canNotify(context: Context): Boolean = AppPermissions.hasNotificationPermission(context) &&
            context.getSystemService(NotificationManager::class.java)?.areNotificationsEnabled() == true

        /** Goes back to the game as it is, instead of opening a second one. */
        internal fun openGame(context: Context): PendingIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
