package com.officine.app.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.officine.app.core.Sync

/** Au redémarrage du téléphone, replanifie l'alarme de synchronisation. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) Sync.scheduleAlarm(context)
    }
}
