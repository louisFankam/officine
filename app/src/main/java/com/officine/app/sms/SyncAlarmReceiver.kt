package com.officine.app.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.officine.app.core.Sync

/** Réveil périodique : lit les nouveaux SMS puis vide la file d'envoi, même hors de l'app. */
class SyncAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Log.d("SPY_SMS", "Alarme de synchronisation")
        if (!SyncService.start(context, SyncService.ACTION_SCAN)) Sync.scan(context)
    }
}
