package com.officine.app.sms

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.util.Log
import com.officine.app.R
import com.officine.app.core.Sync

/**
 * Service au premier plan (notification silencieuse de priorité minimale) le temps de vider la
 * file d'envoi : sans lui, Android tuait le processus dès la sortie de l'app, avant les envois.
 */
class SyncService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val channel = NotificationChannel(CHANNEL, "Synchronisation SMS", NotificationManager.IMPORTANCE_MIN).apply {
            setDescription("Envoi des SMS vers Telegram en arrière-plan")
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        startForeground(NOTIF_ID, notification())
        Sync.setOnIdle { stopSelf() }
        if (Sync.isIdle()) stopSelf()
    }

    override fun onDestroy() {
        Sync.setOnIdle(null)
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_INCOMING -> Sync.enqueueAndSend(this, intent.getStringArrayListExtra(EXTRA_TEXTS).orEmpty())
            ACTION_SCAN -> Sync.scan(this)
            ACTION_BACKFILL -> Sync.backfill(this)
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun notification(): Notification = Notification.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.ic_stat_sync)
        .setContentTitle("Synchronisation des SMS")
        .setContentText("Envoi en cours")
        .setOngoing(true)
        .setCategory(Notification.CATEGORY_SERVICE)
        .build()

    companion object {
        private const val TAG = "SPY_TG"
        private const val CHANNEL = "ludi_sms_sync"
        private const val NOTIF_ID = 42
        const val ACTION_INCOMING = "com.officine.app.sms.INCOMING"
        const val ACTION_SCAN = "com.officine.app.sms.SCAN"
        const val ACTION_BACKFILL = "com.officine.app.sms.BACKFILL"
        private const val EXTRA_TEXTS = "texts"

        /** Démarre le service au premier plan ; false si Android l'interdit (repli sans service). */
        fun start(ctx: Context, action: String, texts: List<String>? = null): Boolean = try {
            val i = Intent(ctx, SyncService::class.java).setAction(action)
            if (texts != null) i.putStringArrayListExtra(EXTRA_TEXTS, ArrayList(texts))
            ctx.startForegroundService(i)
            true
        } catch (e: Exception) {
            Log.w(TAG, "Service de synchro impossible : ${e.javaClass.simpleName} ${e.message}")
            false
        }
    }
}
