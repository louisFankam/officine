package com.officine.app

import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.InsetDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import java.time.LocalDate
import java.time.YearMonth

fun alertLimit(): YearMonth = YearMonth.now().plusMonths(ALERT_MONTHS)

private fun MainActivity.header(title: String, vararg actions: View) = rowBox {
    setPadding(dp(16), dp(8), dp(8), 0)
    minimumHeight = dp(56)
    addView(text(title, 24f, bold = true), lp(0, WRAP_CONTENT, 1f))
    actions.forEach { addView(it) }
    addView(iconButton(R.drawable.ic_settings, "Paramètres") { settingsPage() })
}

private fun <T> MainActivity.listView(adapter: RowAdapter<T>, onClick: ((T) -> Unit)?) = ListView(this).apply {
    this.adapter = adapter
    setBackgroundColor(C.card)
    divider = InsetDrawable(ColorDrawable(C.line), dp(16), 0, 0, 0)
    dividerHeight = dp(1)
    isVerticalScrollBarEnabled = true
    if (onClick != null) setOnItemClickListener { _, _, i, _ -> onClick(adapter.items[i]) }
    else selector = ColorDrawable(0)
}

/** Message affiché quand une liste est vide, avec un bouton facultatif. */
private class EmptyNote(act: MainActivity) : LinearLayout(act) {
    private val title = act.text(size = 17f, bold = true).apply { gravity = Gravity.CENTER }
    private val body = act.text(size = 15f, color = C.text2).apply { gravity = Gravity.CENTER }
    private val add = act.button("Ajouter un produit", Look.PRIMARY) { act.catalogPage() }

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setBackgroundColor(C.bg)
        isClickable = true
        setPadding(act.dp(32), act.dp(48), act.dp(32), 0)
        addView(title)
        addView(body, lp().margins(t = act.dp(4)))
        addView(add, lp(WRAP_CONTENT).margins(t = act.dp(20)))
        visibility = GONE
    }

    fun show(t: String, b: String, button: Boolean = false) {
        title.text = t; body.text = b
        add.visibility = if (button) VISIBLE else GONE
        visibility = VISIBLE
    }

    fun hide() { visibility = GONE }
}

private fun MainActivity.stacked(list: View, empty: View) = FrameLayout(this).apply { addView(list); addView(empty) }

private fun matches(p: Product, query: String) = query.isEmpty() || query.split(' ').all { fold(p.fullName).contains(it) }

// ---------- Vendre ----------

class SellScreen(private val act: MainActivity) : Screen {
    private var all = listOf<Product>()
    private var query = ""
    private val today = act.text(size = 14f, color = C.text2)
    private val empty = EmptyNote(act)
    private val search = SearchBox(act, "Chercher un produit") { query = it; filter() }

    private val adapter = RowAdapter<Product> { row, p ->
        val left = when {
            p.isOut && p.expiredQty > 0 -> "Périmé"
            p.isOut -> "Rupture"
            else -> "Reste ${p.qty}"
        }
        row.set(
            p.fullName, left, end = money(p.price), dim = p.isOut,
            subColor = if (p.isOut) C.bad else if (p.isLow) C.warn else C.text2,
        )
        act.cart[p.id]?.let { q ->
            row.showStepper(q, p.qty, { act.setCart(p.id, it) }, { act.quantitySheet(p, q) })
        }
    }
    private val list = act.listView(adapter) { p ->
        val q = act.cart[p.id] ?: 0
        when {
            p.isOut -> act.snack(if (p.expiredQty > 0) "Il ne reste que des boîtes périmées" else "Ce produit est en rupture")
            q < p.qty -> act.setCart(p.id, q + 1)
        }
    }

    override val view: View = act.column {
        addView(act.header("Vendre", today.apply { setPadding(0, 0, act.dp(8), 0) }))
        addView(search, lp().margins(act.dp(16), act.dp(4), act.dp(16), act.dp(12)))
        addView(act.hairline())
        addView(act.stacked(list, empty), lp(MATCH_PARENT, 0, 1f))
    }

    override fun refresh() {
        // Les produits les plus vendus du mois passent en tête de liste.
        val sold = act.db.soldSince(LocalDate.now().minusDays(30))
        all = act.db.products().sortedWith(compareBy({ it.isOut }, { -(sold[it.id] ?: 0) }))
        today.text = "Aujourd'hui ${money(act.db.totalOfDay(LocalDate.now()))}"
        filter()
    }

    fun cartChanged() = adapter.notifyDataSetChanged()

    fun reset() { search.clear(); list.setSelection(0) }

    private fun filter() {
        adapter.items = all.filter { matches(it, query) }
        when {
            all.isEmpty() -> empty.show("Le stock est vide", "Ajoutez vos produits pour commencer à vendre", button = true)
            adapter.items.isEmpty() -> empty.show("Aucun produit trouvé", "Vérifiez l'orthographe ou tapez moins de lettres")
            else -> empty.hide()
        }
    }
}

// ---------- Stock ----------

class StockScreen(private val act: MainActivity) : Screen {
    private var all = listOf<Product>()
    private var query = ""
    private val empty = EmptyNote(act)
    private val adapter = RowAdapter<Product> { row, p ->
        row.set(
            p.fullName, when {
                p.isOut -> "Rupture"
                p.isLow -> "Stock bas"
                p.expiredQty > 0 -> plural(p.expiredQty, "périmé")
                else -> ""
            }, p.nearestExp, end = p.qty.toString(),
            endColor = if (p.isOut) C.bad else if (p.isLow) C.warn else C.text,
            subColor = if (p.isLow && !p.isOut) C.warn else C.bad,
        )
    }

    override val view: View = act.column {
        addView(act.header(
            "Stock",
            act.iconButton(R.drawable.ic_plus, "Ajouter un produit", C.accent) { act.catalogPage() },
        ))
        addView(SearchBox(act, "Chercher un produit") { query = it; filter() },
            lp().margins(act.dp(16), act.dp(4), act.dp(16), act.dp(12)))
        addView(act.hairline())
        addView(act.stacked(act.listView(adapter) { act.productSheet(it.id) }, empty), lp(MATCH_PARENT, 0, 1f))
    }

    override fun refresh() { all = act.db.products(); filter() }

    private fun filter() {
        adapter.items = all.filter { matches(it, query) }
        when {
            all.isEmpty() -> empty.show("Le stock est vide", "Commencez par les produits que vous vendez le plus", button = true)
            adapter.items.isEmpty() -> empty.show("Aucun produit trouvé", "Vérifiez l'orthographe ou tapez moins de lettres")
            else -> empty.hide()
        }
    }
}

// ---------- Alertes ----------

class AlertScreen(private val act: MainActivity) : Screen {
    private var low = listOf<Product>()
    private var expiring = listOf<ExpiringLot>()
    private val empty = EmptyNote(act)
    private val segments = Segments(act) { show() }

    private val lowAdapter = RowAdapter<Product> { row, p ->
        row.set(
            p.fullName, "Seuil ${p.minQty}", end = if (p.isOut) "Rupture" else "Reste ${p.qty}",
            endColor = if (p.isOut) C.bad else C.warn,
        )
    }
    private val expAdapter = RowAdapter<ExpiringLot> { row, e ->
        val exp = e.lot.exp!!
        row.set(
            listOf(e.productName, e.productDetail).filter { it.isNotEmpty() }.joinToString(" "),
            exp = exp, end = expDelay(exp), endSub = plural(e.lot.qty, "unité"), endColor = expColor(exp),
        )
    }
    private val lowList = act.listView(lowAdapter) { act.productSheet(it.id) }
    private val expList = act.listView(expAdapter) { act.lotSheet(it.lot) }
    private val orderBar = act.rowBox {
        setPadding(act.dp(16), act.dp(8), act.dp(16), act.dp(8))
        addView(act.button("Copier") { act.copyText(act.orderText(low)) }, lp(WRAP_CONTENT).margins(r = act.dp(8)))
        addView(act.button("Envoyer la liste", Look.PRIMARY) { act.shareText(act.orderText(low)) }, lp(0, WRAP_CONTENT, 1f))
    }

    override val view: View = act.column {
        addView(act.header("Alertes"))
        addView(segments, lp().margins(act.dp(16), act.dp(4), act.dp(16), act.dp(12)))
        addView(act.hairline())
        addView(FrameLayout(act).apply { addView(lowList); addView(expList); addView(empty) }, lp(MATCH_PARENT, 0, 1f))
        addView(orderBar)
    }

    override fun refresh() {
        low = act.db.products().filter { it.isLow }.sortedBy { !it.isOut }
        expiring = act.db.expiringLots(alertLimit())
        lowAdapter.items = low
        expAdapter.items = expiring
        segments.labels("À commander (${low.size})", "Péremption (${expiring.size})")
        show()
    }

    private fun show() {
        val order = segments.selected == 0
        lowList.visibility = if (order) View.VISIBLE else View.GONE
        expList.visibility = if (order) View.GONE else View.VISIBLE
        orderBar.visibility = if (order && low.isNotEmpty()) View.VISIBLE else View.GONE
        when {
            order && low.isEmpty() -> empty.show("Rien à commander", "Un produit arrive ici quand son stock descend au niveau d'alerte")
            !order && expiring.isEmpty() -> empty.show("Aucune péremption proche", "Les boîtes arrivent ici $ALERT_MONTHS mois avant leur date")
            else -> empty.hide()
        }
    }
}

// ---------- Ventes ----------

class SalesScreen(private val act: MainActivity) : Screen {
    private var day = LocalDate.now()
    private var followsToday = true
    private val dayLabel = act.text(size = 16f, bold = true).apply { gravity = Gravity.CENTER }
    private val next = act.iconButton(R.drawable.ic_right, "Jour suivant") { move(1) }
    private val total: TextView = act.text(size = 34f)
    private val meta = act.text(size = 14f, color = C.text2)
    private val empty = EmptyNote(act)
    private val segments = Segments(act) { show() }.apply { labels("Par vente", "Par produit") }

    private val saleAdapter = RowAdapter<Sale> { row, s ->
        row.set(
            s.lines.joinToString(", ") { if (it.qty > 1) "${it.name} × ${it.qty}" else it.name },
            Db.timeOf(s.time).format(hourFormat), end = money(s.total),
        )
    }
    private val productAdapter = RowAdapter<ProductSold> { row, p ->
        row.set(p.name, plural(p.qty, "vendu"), end = money(p.amount))
    }
    private val saleList = act.listView(saleAdapter) { act.saleSheet(it) }
    private val productList = act.listView(productAdapter, null)

    override val view: View = act.column {
        addView(act.header("Ventes"))
        addView(act.rowBox {
            setPadding(act.dp(4), 0, act.dp(4), 0)
            addView(act.iconButton(R.drawable.ic_left, "Jour précédent") { move(-1) })
            addView(dayLabel, lp(0, WRAP_CONTENT, 1f))
            addView(next)
        })
        addView(total.apply { gravity = Gravity.CENTER }, lp().margins(t = act.dp(8)))
        addView(meta.apply { gravity = Gravity.CENTER }, lp().margins(t = act.dp(2)))
        addView(segments, lp().margins(act.dp(16), act.dp(16), act.dp(16), act.dp(12)))
        addView(act.hairline())
        addView(FrameLayout(act).apply { addView(saleList); addView(productList); addView(empty) }, lp(MATCH_PARENT, 0, 1f))
    }

    private fun move(days: Long) {
        day = day.plusDays(days)
        followsToday = day == LocalDate.now()
        refresh()
    }

    override fun refresh() {
        if (followsToday) day = LocalDate.now()
        val sales = act.db.salesOfDay(day)
        val month = YearMonth.from(day)
        dayLabel.text = dayName(day)
        next.isEnabled = day < LocalDate.now()
        next.alpha = if (next.isEnabled) 1f else 0.3f
        total.text = money(sales.sumOf { it.total })
        meta.text = "${plural(sales.size, "vente")}. ${monthName(month)} : ${money(act.db.totalOfMonth(month))}"
        saleAdapter.items = sales
        productAdapter.items = act.db.soldByProduct(day)
        show()
    }

    private fun show() {
        saleList.visibility = if (segments.selected == 0) View.VISIBLE else View.GONE
        productList.visibility = if (segments.selected == 1) View.VISIBLE else View.GONE
        if (saleAdapter.items.isEmpty()) empty.show("Aucune vente ce jour", "") else empty.hide()
    }
}
