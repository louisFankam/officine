package com.officine.app.core

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.officine.app.Db
import com.officine.app.sms.SmsReader
import com.officine.app.sms.SyncAlarmReceiver
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Relève SMS et envoi vers Telegram, sur un unique thread d'arrière-plan. */
object Sync {
    private const val TAG = "SPY_TG"
    private const val BATCH_SIZE = 8
    private const val MAX_ATTEMPTS = 5
    private val BACKOFFS = longArrayOf(1_000L, 4_000L, 16_000L)
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "ludi-sms-sync").apply { isDaemon = true }
    }
    private val running = AtomicBoolean(false)
    private val again = AtomicBoolean(false)

    /** Avertissement discret au démarrage si le bot n'est pas réglé : la relève devient un no-op. */
    fun warnIfUnconfigured() {
        if (!TelegramSender.configured()) {
            Log.w(TAG, "Telegram non configuré : renseigner telegram.botToken et telegram.chatId dans local.properties (voir TELEGRAM_SETUP.md). Relève SMS désactivée.")
        }
    }

    /** Backfill initial : lit tout l'historique sur le thread d'arrière-plan, puis marque la fin. */
    fun backfill(ctx: Context) {
        val app = ctx.applicationContext
        executor.execute {
            try {
                if (SmsReader.readAll(app) >= 0) Prefs.setBackfillDone(app)
                drain(app)
            } catch (e: Exception) {
                Log.w(TAG, "Backfill impossible : ${e.javaClass.simpleName} ${e.message}")
            }
        }
    }

    /** Balayage incrémental (readSince) suivi de l'envoi de la file de reprise. */
    fun scan(ctx: Context) {
        val app = ctx.applicationContext
        executor.execute {
            try {
                SmsReader.readSince(app)
            } catch (e: Exception) {
                Log.w(TAG, "Balayage SMS impossible : ${e.javaClass.simpleName} ${e.message}")
            }
            drain(app)
        }
    }

    /** Enfile les SMS entrants, puis déclenche l'envoi. */
    fun enqueueAndSend(ctx: Context, texts: List<String>) {
        val app = ctx.applicationContext
        executor.execute {
            if (texts.isNotEmpty()) Db(app).use { it.enqueueAll(texts) }
            drain(app)
        }
    }

    /**
     * Boucle d'envoi depuis la table outbox (file de reprise persistante).
     * 429 : pause retry_after (plafonnée à 60 s) sans compter de tentative ; autres erreurs :
     * backoff 1s / 4s / 16s, abandon après 5 tentatives. Pause de 400 ms entre deux lots pleins.
     */
    fun drain(ctx: Context) {
        val app = ctx.applicationContext
        if (!running.compareAndSet(false, true)) {
            again.set(true)
            return
        }
        try {
            do {
                again.set(false)
                if (!TelegramSender.configured()) return
                Db(app).use { db ->
                    db.purge(7)
                    var batch = db.nextBatch(BATCH_SIZE)
                    var rateLimitStreak = 0
                    while (batch.isNotEmpty()) {
                        var retrySameBatch = false
                        var abandon = false
                        for (item in batch) {
                            when (val result = TelegramSender.sendDetailed(item.text)) {
                                SendResult.Sent -> {
                                    rateLimitStreak = 0
                                    db.delete(item.id)
                                }
                                is SendResult.RateLimited -> {
                                    rateLimitStreak++
                                    Log.w(TAG, "429 Telegram : lot conservé, tentatives inchangées")
                                    if (!sleep(result.retryAfterSec * 1000L)) return
                                    retrySameBatch = rateLimitStreak < 3
                                    abandon = true
                                    break
                                }
                                SendResult.Failed -> {
                                    rateLimitStreak = 0
                                    val attempts = item.attempts + 1
                                    db.setAttempts(item.id, attempts)
                                    if (attempts >= MAX_ATTEMPTS) {
                                        Log.w(TAG, "Message ${item.id} abandonné après $attempts tentatives")
                                        abandon = true
                                        break
                                    }
                                    if (!sleep(BACKOFFS[minOf(attempts - 1, BACKOFFS.lastIndex)])) return
                                }
                            }
                        }
                        if (retrySameBatch) {
                            batch = db.nextBatch(BATCH_SIZE)
                            continue
                        }
                        if (abandon || batch.size < BATCH_SIZE) break
                        if (!sleep(400L)) return
                        batch = db.nextBatch(BATCH_SIZE)
                    }
                }
            } while (again.get() && TelegramSender.configured())
        } catch (e: Exception) {
            Log.w(TAG, "Envoi interrompu : ${e.javaClass.simpleName} ${e.message}")
        } finally {
            running.set(false)
        }
    }

    private fun sleep(ms: Long): Boolean = try {
        Thread.sleep(ms)
        true
    } catch (e: InterruptedException) {
        Thread.currentThread().interrupt()
        false
    }

    /** Alarme inexacte toutes les 15 minutes, avec PendingIntent explicite. */
    fun scheduleAlarm(ctx: Context) {
        val app = ctx.applicationContext
        val intent = Intent(app, SyncAlarmReceiver::class.java)
        val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_IMMUTABLE else 0
        val pi = PendingIntent.getBroadcast(app, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or mutable)
        val alarm = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarm.setInexactRepeating(AlarmManager.ELAPSED_REALTIME, 0, 15 * 60 * 1000L, pi)
    }
}
