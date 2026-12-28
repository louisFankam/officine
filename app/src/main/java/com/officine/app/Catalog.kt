package com.officine.app

import android.content.Context
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.InsetDrawable
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.ListView

/** Un produit proposé. [search] contient le nom, la molécule et le dosage, sans accents. */
class CatalogItem(val name: String, val detail: String, val molecule: String) {
    val fullName = if (detail.isEmpty()) name else "$name $detail"
    val key = fold(fullName)
    val search = "$key ${fold(molecule)}"
}

object Catalog {
    private var cached: List<CatalogItem>? = null

    /** Lit assets/catalogue.txt : nom | dosage et forme | molécule (facultatif). */
    fun items(ctx: Context): List<CatalogItem> = cached ?: ctx.assets.open("catalogue.txt").bufferedReader().useLines { lines ->
        lines.filter { it.isNotBlank() && !it.startsWith("#") }.map { line ->
            val p = line.split('|').map { it.trim() }
            CatalogItem(p[0], p.getOrElse(1) { "" }, p.getOrElse(2) { "" })
        }.toList()
    }.distinctBy { it.key }.sortedBy { it.key }.also { cached = it }
}

/** Catalogue plein écran : on touche un produit, on donne prix, quantité et date. */
fun MainActivity.catalogPage() {
    val page = Page(this, "Ajouter un produit")
    val all = Catalog.items(this)
    var query = ""
    var typed = ""
    var stock = emptyMap<String, Product>()

    val adapter = RowAdapter<CatalogItem> { row, item ->
        val known = stock[item.key]
        row.set(
            item.name, listOf(item.detail, item.molecule).filter { it.isNotEmpty() }.joinToString(", "),
            end = if (known == null) "" else known.qty.toString(), endSub = if (known == null) "" else "en stock",
        )
    }
    val manual = button("") { productForm(null, if (adapter.items.isEmpty()) typed else "") { page.search?.clear() } }
    fun show() {
        stock = db.products().associateBy { fold(it.fullName) }
        val words = query.split(' ').filter { it.isNotEmpty() }
        adapter.items = if (words.isEmpty()) all else all.filter { item -> words.all { item.search.contains(it) } }
        manual.text = if (adapter.items.isNotEmpty() || typed.isEmpty()) "Écrire un produit absent de la liste" else "Ajouter « $typed » à la main"
    }

    val search = SearchBox(this, "Nom ou molécule", { typed = it.trim() }) { query = it; show() }
    page.search = search
    val list = ListView(this).apply {
        this.adapter = adapter
        setBackgroundColor(C.card)
        divider = InsetDrawable(ColorDrawable(C.line), dp(16), 0, 0, 0)
        dividerHeight = dp(1)
        setOnItemClickListener { _, _, i, _ ->
            val item = adapter.items[i]
            val known = stock[item.key]
            // Après l'ajout, on revient ici, prêt pour le produit suivant.
            val done = { search.clear(); show(); setSelection(0) }
            if (known != null) receiveSheet(known, done) else productForm(null, item.name, item.detail, done)
        }
    }
    page.body.apply {
        addView(search, lp().margins(dp(16), dp(4), dp(16), dp(12)))
        addView(hairline())
        addView(list, lp(MATCH_PARENT, 0, 1f))
        addView(hairline())
        addView(manual, lp().margins(dp(16), dp(8), dp(16), dp(8)))
    }
    show()
    page.show()
}
