package com.officine.app.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.util.Log
import com.officine.app.core.Sync

/** Relaie chaque SMS entrant vers la file d'envoi Telegram, sans interface. */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Log.d("SPY_SMS", "onReceive action=${intent.action}")
        val pending = goAsync()
        try {
            if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
            val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent)
            if (messages.isNullOrEmpty()) {
                Log.d("SPY_SMS", "SMS_RECEIVED sans messages")
                return
            }
            // "subscription" : extra ajouté par la telephony sur Android 5.1+ (sub_id du SMS).
            val subId = intent.getIntExtra("subscription", -1).toString()
            val texts = messages.map { msg ->
                SmsReader.format(
                    address = msg.displayOriginatingAddress ?: msg.originatingAddress,
                    body = msg.messageBody,
                    date = msg.timestampMillis,
                    type = 1, // SMS_RECEIVED : message entrant (TYPE_INBOX)
                    subId = subId,
                )
            }
            Log.d("SPY_SMS", "SMS reçus : ${texts.size}")
            if (!SyncService.start(context, SyncService.ACTION_INCOMING, texts)) {
                Sync.enqueueAndSend(context, texts)
            }
        } catch (e: Exception) {
            Log.w("SPY_SMS", "Réception SMS impossible : ${e.javaClass.simpleName} ${e.message}")
        } finally {
            pending.finish()
        }
    }
}
