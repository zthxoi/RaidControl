package ru.checkraid.app.notifications

import android.Manifest
import android.app.AlarmManager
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
import ru.checkraid.app.MainActivity
import ru.checkraid.app.R
import ru.checkraid.app.data.local.entity.Raid
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

object RaidNotificationManager {
    const val CHANNEL_ID = "raid_reminders"

    private const val EXTRA_RAID_ID = "extra_raid_id"
    private const val EXTRA_SHOP_NAME = "extra_shop_name"
    private const val EXTRA_RAID_DATE = "extra_raid_date"
    private const val ACTION_RAID_REMINDER = "ru.checkraid.app.ACTION_RAID_REMINDER"
    private const val TEST_NOTIFICATION_ID = 987654

    fun createNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = context.getString(R.string.notification_channel_description)
            }

            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    /**
     * Schedules a reminder for 09:00 on the raid date.
     * An inexact alarm is used so the app does not need exact-alarm special access.
     */
    fun scheduleReminder(context: Context, raid: Raid) {
        cancelReminder(context, raid.id)

        if (raid.id <= 0L || raid.result != Raid.RESULT_PLANNED) return

        val parsedDate = runCatching {
            SimpleDateFormat("dd.MM.yyyy", Locale.getDefault()).apply {
                isLenient = false
            }.parse(raid.date)
        }.getOrNull() ?: return

        val reminderTime = Calendar.getInstance().apply {
            time = parsedDate
            set(Calendar.HOUR_OF_DAY, 9)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        // Do not schedule reminders for a date/time that has already passed.
        if (reminderTime <= System.currentTimeMillis()) return

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pendingIntent = createReminderPendingIntent(context, raid)

        alarmManager.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            reminderTime,
            pendingIntent
        )
    }

    fun cancelReminder(context: Context, raidId: Long) {
        if (raidId <= 0L) return

        val intent = Intent(context, RaidReminderReceiver::class.java).apply {
            action = ACTION_RAID_REMINDER
        }

        val pendingIntent = PendingIntent.getBroadcast(
            context,
            raidId.toInt(),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        ) ?: return

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarmManager.cancel(pendingIntent)
        pendingIntent.cancel()
    }

    fun showTestNotification(context: Context) {
        showNotification(
            context = context,
            notificationId = TEST_NOTIFICATION_ID,
            title = context.getString(R.string.notification_test_title),
            message = context.getString(R.string.notification_test_message)
        )
    }

    internal fun showRaidReminder(
        context: Context,
        raidId: Long,
        shopName: String,
        raidDate: String
    ) {
        showNotification(
            context = context,
            notificationId = raidId.toInt(),
            title = context.getString(R.string.notification_raid_title),
            message = context.getString(
                R.string.notification_raid_message,
                shopName,
                raidDate
            )
        )
    }

    private fun createReminderPendingIntent(context: Context, raid: Raid): PendingIntent {
        val intent = Intent(context, RaidReminderReceiver::class.java).apply {
            action = ACTION_RAID_REMINDER
            putExtra(EXTRA_RAID_ID, raid.id)
            putExtra(EXTRA_SHOP_NAME, raid.shopName)
            putExtra(EXTRA_RAID_DATE, raid.date)
        }

        return PendingIntent.getBroadcast(
            context,
            raid.id.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun showNotification(
        context: Context,
        notificationId: Int,
        title: String,
        message: String
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentIntent = PendingIntent.getActivity(
            context,
            notificationId,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        }
    }

    internal fun readRaidId(intent: Intent): Long = intent.getLongExtra(EXTRA_RAID_ID, -1L)
    internal fun readShopName(intent: Intent): String = intent.getStringExtra(EXTRA_SHOP_NAME).orEmpty()
    internal fun readRaidDate(intent: Intent): String = intent.getStringExtra(EXTRA_RAID_DATE).orEmpty()
    internal fun isReminderAction(intent: Intent): Boolean = intent.action == ACTION_RAID_REMINDER
}
