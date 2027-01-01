package com.twobits.hoardr.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.twobits.hoardr.MainActivity
import com.twobits.items.Money
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** Value alerts: a notification when an item's value passes the amount set on it. */
@Singleton
class HoardrAlerts
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        /** Notifies when the value went from under the alert to at or over it. */
        fun checkPassed(
            before: HoardItem,
            after: HoardItem,
        ) {
            val above = after.alertAbove ?: return
            val old = before.value ?: 0.0
            val new = after.value ?: return
            if (old >= above || new < above) return
            notify(after, "${after.name} is now worth about ${Money.format(new)}, past your ${Money.format(above)} alert.")
        }

        private fun notify(
            item: HoardItem,
            text: String,
        ) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                return
            }
            val manager = context.getSystemService(NotificationManager::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                manager.createNotificationChannel(NotificationChannel(CHANNEL, "Value alerts", NotificationManager.IMPORTANCE_DEFAULT))
            }
            val open =
                PendingIntent.getActivity(
                    context,
                    item.id.toInt(),
                    Intent(context, MainActivity::class.java).putExtra(EXTRA_ITEM_ID, item.id),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
            val notification =
                NotificationCompat
                    .Builder(context, CHANNEL)
                    .setSmallIcon(android.R.drawable.stat_notify_more)
                    .setContentTitle("Value alert")
                    .setContentText(text)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .build()
            runCatching { NotificationManagerCompat.from(context).notify(item.id.toInt(), notification) }
        }

        companion object {
            private const val CHANNEL = "value_alerts"
            const val EXTRA_ITEM_ID = "hoardr.item_id"
        }
    }
