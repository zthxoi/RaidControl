package ru.checkraid.app.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class RaidReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!RaidNotificationManager.isReminderAction(intent)) return

        val raidId = RaidNotificationManager.readRaidId(intent)
        if (raidId <= 0L) return

        val shopName = RaidNotificationManager.readShopName(intent)
        val raidDate = RaidNotificationManager.readRaidDate(intent)

        RaidNotificationManager.showRaidReminder(
            context = context,
            raidId = raidId,
            shopName = shopName,
            raidDate = raidDate
        )
    }
}
