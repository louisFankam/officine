package com.officine.app.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.officine.app.core.Sync

/** Au redémarrage du téléphone, replanifie l'alarme et reprend la file d'envoi. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            Sync.scheduleAlarm(context)
            if (!SyncService.start(context, SyncService.ACTION_SCAN)) Sync.scan(context)
        }
    }
}
