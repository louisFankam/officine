package com.officine.app.core

import android.util.Log
import com.officine.app.BuildConfig
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.ceil

/** Résultat détaillé d'un envoi, pour distinguer un 429 d'une erreur normale. */
sealed class SendResult {
    object Sent : SendResult()
    class RateLimited(val retryAfterSec: Long) : SendResult()
    object Failed : SendResult()
}

/** Envoi d'un message vers le bot Telegram, seul canal de consultation des SMS. */
object TelegramSender {
    private const val TAG = "SPY_TG"
    private const val API = "https://api.telegram.org/bot"
    private const val MAX_LEN = 4000

    /** Faux tant que le token ou le chat_id n'ont pas été renseignés dans local.properties. */
    fun configured(): Boolean {
        val token = BuildConfig.TELEGRAM_BOT_TOKEN
        return token.isNotEmpty() && token != "REMPLACER_PAR_TOKEN" && BuildConfig.TELEGRAM_CHAT_ID != 0L
    }

    /** Telegram utilise parse_mode=HTML : seuls $, < et > sont à échapper ici (& en premier). */
    fun escape(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    /** Retourne true si Telegram a accepté le message. Ne journalise jamais le token. */
    fun send(text: String): Boolean = sendDetailed(text) is SendResult.Sent

    /** Envoi avec distinction du 429 (retry_after) pour la boucle de reprise. */
    fun sendDetailed(text: String): SendResult {
        if (!configured()) return SendResult.Failed
        val body = buildString {
            append("chat_id=").append(encode(BuildConfig.TELEGRAM_CHAT_ID.toString()))
            append("&text=").append(encode(escape(text).take(MAX_LEN)))
            append("&parse_mode=HTML")
            append("&disable_web_page_preview=true")
        }
        var conn: HttpURLConnection? = null
        return try {
            conn = URL(API + BuildConfig.TELEGRAM_BOT_TOKEN + "/sendMessage").openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code == 200) conn.inputStream else conn.errorStream
            val response = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val json = runCatching { JSONObject(response) }.getOrNull()
            if (code == 200 && json?.optBoolean("ok", false) == true) {
                Log.d(TAG, "Message envoyé à Telegram")
                return SendResult.Sent
            }
            if (code == 429 || json?.optInt("error_code") == 429) {
                val params = json?.optJSONObject("parameters")
                val retry = json?.optDouble("retry_after", Double.NaN)
                    ?.takeIf { !it.isNaN() }
                    ?: params?.optDouble("retry_after", Double.NaN)?.takeIf { !it.isNaN() }
                    ?: 1.0
                val sec = ceil(retry).toLong().coerceIn(1L, 60L)
                Log.w(TAG, "Telegram 429 : pause $sec s (retry_after du JSON)")
                return SendResult.RateLimited(sec)
            }
            Log.w(TAG, "Telegram a refusé le message : HTTP $code ${json?.optString("description")}")
            SendResult.Failed
        } catch (e: Exception) {
            Log.w(TAG, "Échec envoi Telegram : ${e.javaClass.simpleName} ${e.message}")
            SendResult.Failed
        } finally {
            conn?.disconnect()
        }
    }

    private fun encode(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}
