package com.officine.app

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.ScrollView
import com.officine.app.sms.SmsReader
import java.net.UnknownHostException
import java.time.LocalDate

const val REQ_READ_SMS = 31

fun MainActivity.settingsPage() {
    val page = Page(this, "Paramètres")
    val box = column { setPadding(dp(16), dp(8), dp(16), dp(32)) }

    // Sur API 28 les permissions du manifest sont accordées à l'installation :
    // cette carte n'apparaît que si READ_SMS a été retirée ensuite.
    if (!SmsReader.hasPermission(this)) {
        box.addView(column {
            background = shape(C.card, 14, C.line)
            setPadding(dp(16), dp(16), dp(16), dp(16))
            addView(text("Accès aux SMS", 18f, bold = true))
            addView(text("La permission de lire les SMS n'est pas accordée. Les SMS ne sont pas relayés vers Telegram sans elle.", 15f, C.text2)
                .apply { setLineSpacing(0f, 1.15f) }, lp().margins(t = dp(4), b = dp(12)))
            addView(button("Autoriser l'accès aux SMS", Look.PRIMARY) {
                page.dismiss()
                requestPermissions(arrayOf(Manifest.permission.READ_SMS), REQ_READ_SMS)
            })
        }, lp().margins(b = dp(16)))
    }
    fun section(title: String, body: String) {
        if (box.childCount > 0) box.addView(hairline(), lp(MATCH_PARENT, dp(1)).margins(t = dp(28), b = dp(24)))
        box.addView(text(title, 18f, bold = true))
        box.addView(text(body, 15f, C.text2).apply { setLineSpacing(0f, 1.15f) }, lp().margins(t = dp(4), b = dp(16)))
    }

    val last = lastBackup()?.let { "Dernière sauvegarde le ${longDate(LocalDate.parse(it))}." } ?: "Aucune sauvegarde pour le moment."
    section("Sauvegarde", "$last Tout est enregistré dans ce téléphone. Gardez une copie sur une carte SD ou un ordinateur, au cas où il serait perdu ou cassé.")
    box.addView(button("Faire une sauvegarde") { page.dismiss(); askBackup() }, lp())
    box.addView(button("Restaurer une sauvegarde") { page.dismiss(); askRestore() }, lp().margins(t = dp(8)))

    section("Mise à jour", "Version ${BuildConfig.VERSION_NAME} installée. Internet sert uniquement ici, quand vous touchez ce bouton. Le stock et les ventes sont conservés.")
    box.addView(button("Rechercher une mise à jour") { checkUpdate() }, lp())

    section("À propos", "Application faite par Dominique, par amour pour Ludivine.")
    box.addView(column {
        background = shape(C.card, 14, C.line)
        setPadding(dp(20), dp(20), dp(20), dp(16))
        addView(text("Ludivine, cette application n'existe que pour toi. Je l'ai faite pour que tes journées à la pharmacie soient plus légères, et pour être un peu à tes côtés à chaque vente.", 17f)
            .apply { setLineSpacing(0f, 1.25f) })
        addView(text("Dominique", 30f, C.accent).apply {
            typeface = Typeface.create("cursive", Typeface.NORMAL)
            gravity = Gravity.END
        }, lp().margins(t = dp(8)))
    }, lp())

    page.body.addView(ScrollView(this).apply { addView(box) }, lp(MATCH_PARENT, 0, 1f))
    page.show()
}

fun MainActivity.notice(title: String, message: String) {
    AlertDialog.Builder(this).setTitle(title).setMessage(message).setPositiveButton("Fermer", null).show()
        .getButton(AlertDialog.BUTTON_POSITIVE).isAllCaps = false
}

private fun MainActivity.updateFailed(e: Throwable) = notice(
    "Mise à jour impossible",
    if (e is UnknownHostException) "Le téléphone n'est pas connecté à Internet. Activez le Wi-Fi ou les données mobiles, puis réessayez."
    else "La connexion a été interrompue ou le serveur ne répond pas. Réessayez plus tard. L'app continue de marcher normalement.",
)

private fun MainActivity.checkUpdate() {
    if (!Updater.isConfigured) return notice("Mise à jour", "L'adresse des mises à jour n'est pas encore réglée dans cette version.")
    inBackground("Recherche en cours", "Un instant.", { Updater.check() }) { result ->
        result.onFailure { updateFailed(it) }
        result.onSuccess { release ->
            if (release == null) notice("L'app est à jour", "La version ${BuildConfig.VERSION_NAME} est la plus récente.")
            else confirm(
                "Version ${release.name} disponible",
                listOf(release.notes, "Téléchargement : ${maxOf(1, release.size / 1024)} Ko.").filter { it.isNotEmpty() }.joinToString("\n\n"),
                "Mettre à jour",
            ) { startUpdate(release) }
        }
    }
}

private fun MainActivity.startUpdate(release: Updater.Release) {
    // On demande l'autorisation avant de télécharger, pour ne pas gaspiller la connexion.
    if (!packageManager.canRequestPackageInstalls()) {
        return confirm(
            "Autorisation nécessaire",
            "Android doit autoriser Ludi à installer sa mise à jour. Activez l'autorisation sur l'écran suivant, revenez ici, puis touchez de nouveau le bouton.",
            "Continuer",
        ) { startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))) }
    }
    inBackground("Téléchargement en cours", "Ne fermez pas l'app.", { Updater.install(this, Updater.download(this, release)) }) { result ->
        result.onFailure { updateFailed(it) }
    }
}
