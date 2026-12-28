package com.officine.app.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.officine.app.core.Sync

/** Réveil périodique : lit les nouveaux SMS puis vide la file d'envoi. */
class SyncAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Sync.scan(context)
    }
}
