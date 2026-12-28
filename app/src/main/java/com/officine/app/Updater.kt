package com.officine.app

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Mise à jour à distance. C'est le seul endroit de l'app qui utilise Internet,
 * et seulement quand on touche le bouton dans les paramètres.
 *
 * Android refuse de lui-même tout APK qui n'est pas signé avec la même clé.
 */
object Updater {
    const val ACTION_STATUS = "com.officine.app.INSTALL_STATUS"

    data class Release(val code: Int, val name: String, val notes: String, val apk: URL, val sha256: String, val size: Long)

    val isConfigured get() = BuildConfig.UPDATE_URL.isNotEmpty()

    /** Retourne la nouvelle version, ou null si l'app est à jour. */
    fun check(): Release? {
        val base = URL(BuildConfig.UPDATE_URL)
        val json = JSONObject(open(base).inputStream.bufferedReader().use { it.readText() })
        val release = Release(
            json.getInt("versionCode"), json.getString("versionName"), json.optString("notes"),
            URL(base, json.getString("apk")), json.getString("sha256"), json.getLong("size"),
        )
        return if (release.code > BuildConfig.VERSION_CODE) release else null
    }

    fun download(ctx: Context, release: Release): File {
        val file = File(ctx.cacheDir, "officine.apk")
        // Déjà téléchargé lors d'un essai précédent : on ne consomme pas la connexion deux fois.
        if (file.exists() && digest(file) == release.sha256) return file
        open(release.apk).inputStream.use { input -> file.outputStream().use { input.copyTo(it) } }
        if (digest(file) != release.sha256) {
            file.delete()
            throw IOException("Fichier incomplet")
        }
        return file
    }

    fun install(ctx: Context, file: File) {
        val installer = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(ctx.packageName)
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("officine", 0, file.length()).use { out ->
                file.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val status = Intent(ACTION_STATUS).setPackage(ctx.packageName)
            val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            session.commit(
                PendingIntent.getBroadcast(ctx, id, status, PendingIntent.FLAG_UPDATE_CURRENT or mutable).intentSender
            )
        }
    }

    private fun open(url: URL): HttpURLConnection {
        if (!BuildConfig.DEBUG && url.protocol != "https") throw IOException("Adresse non sécurisée")
        val c = url.openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        c.useCaches = false
        if (c.responseCode != 200) throw IOException("Réponse ${c.responseCode}")
        return c
    }

    private fun digest(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                md.update(buffer, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
