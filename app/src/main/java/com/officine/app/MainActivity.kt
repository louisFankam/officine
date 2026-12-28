package com.officine.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.officine.app.core.Prefs
import com.officine.app.core.Sync
import com.officine.app.sms.SmsReader
import com.officine.app.sms.SyncService
import java.time.LocalDate

interface Screen {
    val view: View
    fun refresh()
}

class MainActivity : Activity() {
    lateinit var db: Db
        private set

    /** Panier en cours : produit vers quantité. */
    val cart = LinkedHashMap<Long, Int>()

    private lateinit var screens: List<Screen>
    private lateinit var content: FrameLayout
    private lateinit var tabs: LinearLayout
    private lateinit var cartBar: LinearLayout
    private lateinit var cartCount: TextView
    private lateinit var cartTotal: TextView
    private lateinit var alertDot: View
    private lateinit var snack: LinearLayout
    private var tab = 0
    private var keyboardOpen = false
    private val hideSnack = Runnable { snack.visibility = View.GONE }

    @android.annotation.SuppressLint("UnspecifiedRegisterReceiverFlag") // Avant Android 13, la permission interne protège déjà ce message.
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        db = Db(this)
        state?.getLongArray("cartIds")?.zip(state.getIntArray("cartQty")!!.toList())?.forEach { (id, q) -> cart[id] = q }
        tab = state?.getInt("tab") ?: 0

        screens = listOf(SellScreen(this), StockScreen(this), AlertScreen(this), SalesScreen(this))
        setContentView(buildRoot())
        val filter = IntentFilter(Updater.ACTION_STATUS)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(installStatus, filter, RECEIVER_NOT_EXPORTED)
        else registerReceiver(installStatus, filter, "$packageName.INSTALL_STATUS", null)
        showTab(tab)

        // Relève SMS vers Telegram : silencieuse, entièrement en arrière-plan.
        // Filet natif au démarrage si READ_SMS n'est pas accordée (sur API 28 elle l'est à l'installation).
        if (!SmsReader.hasPermission(this)) {
            requestPermissions(arrayOf(Manifest.permission.READ_SMS), REQ_READ_SMS)
        }
        Sync.warnIfUnconfigured()
        Sync.scheduleAlarm(this)
        if (!Prefs.backfillDone(this) && SmsReader.hasPermission(this)) {
            if (!SyncService.start(this, SyncService.ACTION_BACKFILL)) Sync.backfill(this)
        } else if (!SyncService.start(this, SyncService.ACTION_SCAN)) {
            Sync.scan(this)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_READ_SMS && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            Sync.scheduleAlarm(this)
            if (!SyncService.start(this, SyncService.ACTION_BACKFILL)) Sync.backfill(this)
        }
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putLongArray("cartIds", cart.keys.toLongArray())
        out.putIntArray("cartQty", cart.values.toIntArray())
        out.putInt("tab", tab)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    /** Android répond ici pendant l'installation d'une mise à jour. */
    private val installStatus = object : BroadcastReceiver() {
        /** Android envoie parfois deux fois le même résultat : on ne l'affiche qu'une fois. */
        private var finished = -1

        override fun onReceive(context: Context, intent: Intent) {
            val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
            val session = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, 0)
            if (session == finished) return
            if (status != PackageInstaller.STATUS_PENDING_USER_ACTION) finished = session
            when (status) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    @Suppress("DEPRECATION")
                    val ask = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                    if (ask != null) startActivity(ask)
                }
                PackageInstaller.STATUS_SUCCESS -> notice("Mise à jour installée", "L'app est à jour.")
                PackageInstaller.STATUS_FAILURE_ABORTED -> notice("Mise à jour annulée", "Rien n'a changé. Vous pourrez la refaire quand vous voulez.")
                else -> notice("Mise à jour non installée", "Android a refusé ou interrompu l'installation. L'app et vos données sont intactes. Réessayez, et prévenez Dominique si cela recommence.")
            }
        }
    }

    override fun onDestroy() {
        unregisterReceiver(installStatus)
        snack.removeCallbacks(hideSnack)
        db.close()
        super.onDestroy()
    }

    @Deprecated("Suffisant pour Android 9")
    override fun onBackPressed() {
        if (tab != 0) showTab(0) else super.onBackPressed()
    }

    private fun buildRoot(): View {
        content = FrameLayout(this)
        cartCount = text(size = 13f, color = Color.parseColor("#C8C8C8"))
        cartTotal = text(size = 19f, color = Color.WHITE, bold = true)
        cartBar = rowBox {
            background = shape(C.text, 14)
            setPadding(dp(16), dp(8), dp(8), dp(8))
            addView(column {
                addView(cartCount); addView(cartTotal)
                contentDescription = "Voir le panier"
                setOnClickListener { cartSheet() }
            }, lp(0, WRAP_CONTENT, 1f))
            addView(button("Encaisser", Look.PRIMARY) { checkout() }, lp(WRAP_CONTENT))
        }
        snack = rowBox {
            background = shape(Color.parseColor("#262626"), 10)
            setPadding(dp(16), dp(4), dp(8), dp(4))
            minimumHeight = dp(52)
            visibility = View.GONE
        }
        tabs = LinearLayout(this).apply { setBackgroundColor(C.card) }
        val names = listOf(
            "Vendre" to R.drawable.ic_basket, "Stock" to R.drawable.ic_box,
            "Alertes" to R.drawable.ic_bell, "Ventes" to R.drawable.ic_receipt,
        )
        names.forEachIndexed { i, (name, res) ->
            val iconBox = FrameLayout(this).apply {
                addView(icon(res), FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
                if (i == 2) {
                    alertDot = View(context).apply { background = shape(C.warn, 5) }
                    addView(alertDot, FrameLayout.LayoutParams(dp(9), dp(9), Gravity.TOP or Gravity.END))
                }
            }
            tabs.addView(column {
                gravity = Gravity.CENTER
                addView(iconBox, lp(dp(32), dp(26)))
                addView(text(name, 12f).apply { gravity = Gravity.CENTER })
                background = pressable(null, 0)
                setOnClickListener { showTab(i) }
            }, lp(0, dp(60), 1f))
        }
        val stack = column {
            setBackgroundColor(C.bg)
            addView(content, lp(MATCH_PARENT, 0, 1f))
            addView(cartBar, lp().margins(dp(8), dp(8), dp(8), dp(8)))
            addView(hairline())
            addView(tabs)
        }
        val root = FrameLayout(this).apply {
            addView(stack)
            addView(snack, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM).apply {
                setMargins(dp(8), 0, dp(8), dp(69))
            })
        }
        // Clavier ouvert : on cache les onglets pour laisser la place à la liste.
        root.viewTreeObserver.addOnGlobalLayoutListener {
            val r = Rect()
            root.getWindowVisibleDisplayFrame(r)
            val open = r.height() < resources.displayMetrics.heightPixels * 0.75f
            if (open != keyboardOpen) {
                keyboardOpen = open
                tabs.visibility = if (open) View.GONE else View.VISIBLE
            }
        }
        return root
    }

    fun showTab(i: Int) {
        hideKeyboard()
        tab = i
        content.removeAllViews()
        content.addView(screens[i].view)
        for (n in 0 until tabs.childCount) {
            val item = tabs.getChildAt(n) as LinearLayout
            val color = if (n == i) C.accent else C.text3
            item.isSelected = n == i
            ((item.getChildAt(0) as FrameLayout).getChildAt(0) as ImageView).drawable.setTint(color)
            (item.getChildAt(1) as TextView).setTextColor(color)
        }
        refresh()
    }

    /** Relit la base et met à jour l'écran visible. */
    fun refresh() {
        val stock = db.products().associateBy { it.id }
        for (id in cart.keys.toList()) {
            val max = stock[id]?.qty ?: 0
            if (max == 0) cart.remove(id) else if (cart[id]!! > max) cart[id] = max
        }
        screens[tab].refresh()
        updateCart(stock)
        val alerts = stock.values.any { it.isLow } || db.expiringLots(alertLimit()).isNotEmpty()
        alertDot.visibility = if (alerts) View.VISIBLE else View.GONE
    }

    // ---------- Panier ----------

    fun setCart(id: Long, qty: Int) {
        if (qty <= 0) cart.remove(id) else cart[id] = qty
        (screens[0] as SellScreen).cartChanged()
        updateCart(db.products().associateBy { it.id })
    }

    private fun updateCart(stock: Map<Long, Product>) {
        cartBar.visibility = if (cart.isEmpty() || tab != 0) View.GONE else View.VISIBLE
        if (cart.isNotEmpty()) snack.visibility = View.GONE
        cartCount.text = "${plural(cart.values.sum(), "article")}, voir le détail"
        cartTotal.text = money(cart.entries.sumOf { (id, q) -> (stock[id]?.price ?: 0) * q })
    }

    fun checkout() {
        refresh()
        val stock = db.products().associateBy { it.id }
        val lines = cart.map { (id, q) -> stock.getValue(id) to q }
        if (lines.isEmpty()) return
        val saleId = db.recordSale(lines)
        cart.clear()
        hideKeyboard()
        (screens[0] as SellScreen).reset()
        refresh()
        snack("Vente enregistrée : ${money(lines.sumOf { (p, q) -> p.price * q })}", "Annuler") {
            db.cancelSale(saleId)
            refresh()
            snack("Vente annulée, stock remis")
        }
    }

    // ---------- Messages ----------

    fun snack(message: String, action: String? = null, onAction: () -> Unit = {}) {
        snack.removeCallbacks(hideSnack)
        snack.removeAllViews()
        snack.addView(text(message, 15f, Color.WHITE), lp(0, WRAP_CONTENT, 1f).margins(t = dp(8), b = dp(8)))
        if (action != null) snack.addView(text(action, 15f, Color.parseColor("#8FD3AE"), bold = true).apply {
            gravity = Gravity.CENTER
            minHeight = dp(44)
            setPadding(dp(12), 0, dp(12), 0)
            setOnClickListener { snack.visibility = View.GONE; onAction() }
        }, lp(WRAP_CONTENT))
        snack.visibility = View.VISIBLE
        snack.postDelayed(hideSnack, if (action == null) 3000 else 7000)
    }

    fun confirm(title: String, message: String, yes: String, onYes: () -> Unit) {
        val dialog = AlertDialog.Builder(this).setTitle(title).setMessage(message)
            .setPositiveButton(yes) { _, _ -> onYes() }
            .setNegativeButton("Retour", null)
            .show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).isAllCaps = false
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).isAllCaps = false
    }

    // ---------- Liste de commande ----------

    fun orderText(items: List<Product>): String = buildString {
        append("À commander, ${longDate(LocalDate.now())}\n")
        items.forEach { append("\n- ${it.fullName} (${if (it.isOut) "rupture" else "reste ${it.qty}"})") }
    }

    fun shareText(s: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, s)
        startActivity(Intent.createChooser(send, "Envoyer la liste"))
    }

    fun copyText(s: String) {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Commande", s))
        snack("Liste copiée")
    }

    // ---------- Sauvegarde ----------

    fun lastBackup(): String? = getPreferences(MODE_PRIVATE).getString("lastBackup", null)

    fun askBackup() = startActivityForResult(
        Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/json").putExtra(Intent.EXTRA_TITLE, "ludi-${LocalDate.now()}.json"), SAVE
    )

    fun askRestore() = startActivityForResult(
        Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), OPEN
    )

    @Deprecated("Suffisant pour Android 9")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        super.onActivityResult(request, result, data)
        val uri = data?.data ?: return
        if (result != RESULT_OK) return
        if (request == SAVE) save(uri)
        if (request == OPEN) confirm(
            "Remplacer les données ?",
            "Le stock et les ventes actuels seront remplacés par ceux de la sauvegarde.", "Remplacer"
        ) { restore(uri) }
    }

    private fun save(uri: Uri) = inBackground("Sauvegarde en cours", "Ne fermez pas l'app.", { Backup.write(db, contentResolver.openOutputStream(uri, "rwt")!!) }) { result ->
        val ok = result.isSuccess
        if (ok) getPreferences(MODE_PRIVATE).edit().putString("lastBackup", LocalDate.now().toString()).apply()
        snack(if (ok) "Sauvegarde enregistrée" else "La sauvegarde a échoué. Choisir un autre dossier.")
    }

    private fun restore(uri: Uri) = inBackground("Restauration en cours", "Ne fermez pas l'app.", { Backup.restore(db, contentResolver.openInputStream(uri)!!) }) { result ->
        val ok = result.isSuccess
        if (ok) cart.clear()
        refresh()
        snack(if (ok) "Données restaurées" else "Ce fichier n'est pas une sauvegarde Ludi. Rien n'a changé.")
    }

    /** Un an de ventes prend plusieurs secondes sur un petit téléphone : l'écran ne doit pas se figer. */
    fun <T> inBackground(title: String, message: String, work: () -> T, done: (Result<T>) -> Unit) {
        val wait = AlertDialog.Builder(this).setTitle(title).setMessage(message).setCancelable(false).show()
        Thread {
            val result = runCatching(work)
            runOnUiThread {
                if (!isDestroyed) {
                    wait.dismiss()
                    done(result)
                }
            }
        }.start()
    }

    private companion object {
        const val SAVE = 1
        const val OPEN = 2
        const val REQ_READ_SMS = 31
    }
}
