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
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Relève SMS et envoi vers Telegram.
 * Deux threads non-daemons : lecture/mise en file (rapide) et envoi (réseau + pauses), pour que
 * le backfill ne bloque jamais l'enfilement des SMS entrants et que le processus reste vivant
 * hors de l'app tant que SyncService est au premier plan.
 */
object Sync {
    private const val TAG = "SPY_TG"
    private const val BATCH_SIZE = 8
    private const val MAX_ATTEMPTS = 5
    private val BACKOFFS = longArrayOf(1_000L, 4_000L, 16_000L)
    private val ioExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, "ludi-sms-io") }
    private val sendExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, "ludi-sms-send") }
    private val running = AtomicBoolean(false)
    private val again = AtomicBoolean(false)
    private val pending = AtomicInteger(0)
    @Volatile private var onIdle: (() -> Unit)? = null

    /** Le service au premier plan s'arrête dès que toutes les tâches sont terminées. */
    fun setOnIdle(callback: (() -> Unit)?) {
        onIdle = callback
    }

    fun isIdle(): Boolean = pending.get() == 0 && !running.get()

    /** Exécute une tâche sans jamais laisser une exception tuer le thread ni la boucle. */
    private fun submit(executor: ExecutorService, label: String, block: () -> Unit) {
        pending.incrementAndGet()
        try {
            executor.execute {
                try {
                    block()
                } catch (e: Throwable) {
                    Log.w(TAG, "$label interrompu : ${e.javaClass.simpleName} ${e.message}")
                } finally {
                    if (pending.decrementAndGet() == 0) onIdle?.invoke()
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "$label non démarré : ${e.javaClass.simpleName} ${e.message}")
            if (pending.decrementAndGet() == 0) onIdle?.invoke()
        }
    }

    /** Connexion SQLite ouverte le temps d'une opération, jamais pendant un sleep. */
    private fun <T> withDb(ctx: Context, block: (Db) -> T): T = Db(ctx).use(block)

    /** Déclenche l'envoi sur son propre thread, sans attendre le backfill. */
    private fun drainAsync(ctx: Context) {
        val app = ctx.applicationContext
        submit(sendExecutor, "Envoi") { drain(app) }
    }

    /** Avertissement discret au démarrage si le bot n'est pas réglé : la relève devient un no-op. */
    fun warnIfUnconfigured() {
        if (!TelegramSender.configured()) {
            Log.w(TAG, "Telegram non configuré : renseigner telegram.botToken et telegram.chatId dans local.properties (voir TELEGRAM_SETUP.md). Relève SMS désactivée.")
        }
    }

    /** Backfill initial : lit tout l'historique sur le thread d'E/S, puis marque la fin. */
    fun backfill(ctx: Context) {
        val app = ctx.applicationContext
        submit(ioExecutor, "Backfill") {
            if (SmsReader.readAll(app) >= 0) Prefs.setBackfillDone(app)
            drainAsync(app)
        }
    }

    /** Balayage incrémental (readSince) suivi de l'envoi de la file de reprise. */
    fun scan(ctx: Context) {
        val app = ctx.applicationContext
        submit(ioExecutor, "Balayage") {
            SmsReader.readSince(app)
            drainAsync(app)
        }
    }

    /** Enfile les SMS entrants sans attendre l'envoi, puis déclenche le vidage de la file. */
    fun enqueueAndSend(ctx: Context, texts: List<String>) {
        val app = ctx.applicationContext
        submit(ioExecutor, "Enfilement") {
            if (texts.isNotEmpty()) withDb(app) { it.enqueueAll(texts) }
            drainAsync(app)
        }
    }

    /**
     * Boucle d'envoi depuis la table outbox (file de reprise persistante), du plus ancien au plus récent.
     * 429 : pause retry_after (plafonnée à 60 s) sans compter de tentative ; autres erreurs :
     * backoff 1s / 4s / 16s, abandon du seul message après 5 tentatives.
     * Pause de 400 ms entre deux lots pleins. Le drapeau est toujours remis à zéro dans finally.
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
                withDb(app) { it.purge(7) }
                var batch = withDb(app) { it.nextBatch(BATCH_SIZE) }
                while (batch.isNotEmpty()) {
                    for (item in batch) {
                        when (val result = TelegramSender.sendDetailed(item.text)) {
                            SendResult.Sent -> withDb(app) { it.delete(item.id) }
                            is SendResult.RateLimited -> {
                                Log.w(TAG, "429 Telegram : pause ${result.retryAfterSec}s, tentatives inchangées pour ${item.id}")
                                if (!sleep(result.retryAfterSec * 1000L)) return
                            }
                            SendResult.Failed -> {
                                val attempts = item.attempts + 1
                                if (attempts >= MAX_ATTEMPTS) {
                                    Log.w(TAG, "Message ${item.id} abandonné après $attempts tentatives")
                                    withDb(app) { it.delete(item.id) }
                                } else {
                                    withDb(app) { it.setAttempts(item.id, attempts) }
                                    if (!sleep(BACKOFFS[minOf(attempts - 1, BACKOFFS.lastIndex)])) return
                                }
                            }
                        }
                    }
                    batch = withDb(app) { it.nextBatch(BATCH_SIZE) }
                    if (batch.size == BATCH_SIZE && !sleep(400L)) return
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
