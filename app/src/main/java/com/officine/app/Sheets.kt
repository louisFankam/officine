package com.officine.app

import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout

private fun MainActivity.sheetRow(build: RowView.() -> Unit, onClick: (() -> Unit)? = null) = RowView(this).apply {
    build()
    if (onClick != null) {
        background = pressable(null, 0)
        setOnClickListener { onClick() }
    }
}

private fun MainActivity.card(rows: List<View>) = column {
    background = shape(C.card, 14, C.line)
    clipToOutline = true
    rows.forEachIndexed { i, r ->
        if (i > 0) addView(hairline())
        addView(r, lp())
    }
}

private fun MainActivity.sideBySide(left: View, right: View) = LinearLayout(this).apply {
    addView(left, lp(0, WRAP_CONTENT, 1f).margins(r = dp(6), b = (left as? Field)?.let { dp(16) } ?: 0))
    addView(right, lp(0, WRAP_CONTENT, 1f).margins(l = dp(6), b = (right as? Field)?.let { dp(16) } ?: 0))
}

// ---------- Vente en cours ----------

fun MainActivity.cartSheet() {
    val sheet = Sheet(this, "Vente en cours")
    fun fill() {
        sheet.body.removeAllViews()
        val stock = db.products().associateBy { it.id }
        val lines = cart.mapNotNull { (id, q) -> stock[id]?.let { it to q } }
        if (lines.isEmpty()) return sheet.dismiss()
        sheet.add(card(lines.map { (p, q) ->
            sheetRow({
                set(p.fullName, money(p.price * q))
                showStepper(q, p.qty, { setCart(p.id, it); fill() }, { sheet.dismiss(); quantitySheet(p, q) })
            })
        }))
        sheet.add(rowBox {
            addView(text("Total", 16f, C.text2), lp(0, WRAP_CONTENT, 1f))
            addView(text(money(lines.sumOf { (p, q) -> p.price * q }), 24f, bold = true))
        }, 16)
        sheet.add(button("Encaisser", Look.PRIMARY) { sheet.dismiss(); checkout() }, 16)
        sheet.add(button("Vider le panier", Look.DANGER) {
            sheet.dismiss(); cart.clear(); refresh()
        }, 8)
    }
    fill()
    if (cart.isNotEmpty()) sheet.open()
}

fun MainActivity.quantitySheet(p: Product, current: Int) {
    val sheet = Sheet(this, p.fullName)
    val qty = numberField("Quantité", "Reste ${p.qty} en stock")
    qty.value = current.toString()
    qty.input.selectAll()
    sheet.add(qty)
    sheet.add(button("Valider", Look.PRIMARY) {
        val n = qty.readInt("Écrire une quantité") ?: return@button
        if (n > p.qty) { qty.error("Il n'en reste que ${p.qty}"); return@button }
        setCart(p.id, n)
        sheet.dismiss()
    })
    sheet.open(qty)
}

// ---------- Produit ----------

fun MainActivity.productSheet(id: Long) {
    val p = db.product(id) ?: return
    val sheet = Sheet(this, p.fullName)
    fun fact(label: String, value: String, weight: Float) = column {
        setPadding(dp(12), dp(12), dp(8), dp(12))
        addView(text(label, 13f, C.text3))
        addView(text(value, 17f, bold = true).apply { maxLines = 1 })
        layoutParams = lp(0, WRAP_CONTENT, weight)
    }
    sheet.add(LinearLayout(this).apply {
        background = shape(C.card, 14, C.line)
        addView(fact("En stock", p.qty.toString(), 1f))
        addView(fact("Prix", money(p.price), 1.5f))
        addView(fact("Seuil", p.minQty.toString(), 1f))
    })
    val lots = db.lots(id)
    if (lots.isNotEmpty()) {
        sheet.add(text("Boîtes par date, toucher pour corriger", 14f, C.text3), 20)
        sheet.add(card(lots.map { lot ->
            sheetRow({
                set(plural(lot.qty, "unité"), if (lot.exp == null) "Sans date" else "", lot.exp,
                    end = lot.exp?.let { expDelay(it) } ?: "", endColor = lot.exp?.let { expColor(it) } ?: C.text2)
            }) { sheet.dismiss(); lotSheet(lot) }
        }), 8)
    }
    sheet.add(button("Ajouter du stock", Look.PRIMARY) { sheet.dismiss(); receiveSheet(p) }, 20)
    sheet.add(button("Modifier le produit") { sheet.dismiss(); productForm(p) }, 8)
    sheet.open()
}

fun MainActivity.receiveSheet(p: Product, onDone: () -> Unit = {}) {
    val sheet = Sheet(this, "Ajouter du stock")
    val lots = LotsEditor(this, "Quantité reçue")
    sheet.add(text(p.fullName, 15f, C.text2), 0)
    sheet.add(lots, 12)
    sheet.add(button("Ajouter au stock", Look.PRIMARY) {
        val entries = lots.read() ?: return@button
        if (entries.isEmpty()) { lots.first.error("Écrire la quantité"); return@button }
        db.receive(p.id, entries)
        sheet.dismiss()
        refresh()
        onDone()
        snack("${p.fullName} : ${entries.sumOf { it.first }} de plus en stock")
    })
    sheet.open(lots.first)
}

fun MainActivity.lotSheet(lot: Lot) {
    val p = db.product(lot.productId) ?: return
    val sheet = Sheet(this, p.fullName)
    val qty = numberField("Quantité")
    val exp = expField()
    qty.value = lot.qty.toString()
    lot.exp?.let { exp.value = it.substring(5) + "/" + it.substring(0, 4) }
    sheet.add(sideBySide(qty, exp))
    sheet.add(button("Enregistrer", Look.PRIMARY) {
        val n = qty.readInt("Écrire la quantité") ?: return@button
        val (ok, date) = exp.readExp()
        if (!ok) return@button
        db.updateLot(lot.id, n, date)
        sheet.dismiss()
        refresh()
    })
    sheet.add(button("Retirer ces boîtes du stock", Look.DANGER) {
        confirm("Retirer ${plural(lot.qty, "unité")} ?", "À faire quand les boîtes sont périmées, abîmées ou rendues.", "Retirer") {
            db.deleteLot(lot.id)
            sheet.dismiss()
            refresh()
            snack("${plural(lot.qty, "unité")} en moins")
        }
    }, 8)
    sheet.open()
}

/** [startName] et [startDetail] viennent du catalogue. [onSaved] est appelé après un ajout. */
fun MainActivity.productForm(p: Product?, startName: String = "", startDetail: String = "", onSaved: () -> Unit = {}) {
    val sheet = Sheet(this, if (p == null) "Nouveau produit" else "Modifier le produit")
    val name = textField("Nom")
    val detail = textField("Dosage ou format", "Par exemple 500 mg, sirop 125 ml")
    val price = numberField("Prix (FCFA)", max = 9)
    val min = numberField("Seuil d'alerte", "Prévenir à ce stock")
    val lots = LotsEditor(this, "Quantité")
    min.value = "5"
    name.value = startName
    detail.value = startDetail
    if (p != null) {
        name.value = p.name; detail.value = p.detail
        price.value = p.price.toString(); min.value = p.minQty.toString()
    }
    sheet.add(name)
    sheet.add(detail)
    sheet.add(sideBySide(price, min))
    if (p == null) sheet.add(lots)

    fun save(): Boolean {
        if (name.value.isEmpty()) { name.error("Écrire le nom du produit"); return false }
        val twin = db.products().any {
            it.id != p?.id && fold(it.fullName) == fold("${name.value} ${detail.value}".trim())
        }
        if (twin) { name.error("Ce produit est déjà dans le stock"); return false }
        val amount = price.readInt("Écrire le prix") ?: return false
        val threshold = min.value.toIntOrNull() ?: 0
        if (p != null) {
            db.updateProduct(p.id, name.value, detail.value, amount.toLong(), threshold)
        } else {
            val entries = lots.read() ?: return false
            db.addProduct(name.value, detail.value, amount.toLong(), threshold, entries)
        }
        refresh()
        return true
    }
    sheet.add(button("Enregistrer", Look.PRIMARY) {
        if (save()) {
            sheet.dismiss()
            if (p == null) onSaved()
        }
    })
    if (p == null && startDetail.isEmpty()) {
        sheet.add(button("Enregistrer et ajouter un autre") {
            if (save()) {
                listOf(name, detail, price).forEach { it.value = "" }
                lots.reset()
                onSaved()
                name.note("Enregistré", C.accent)
                name.input.requestFocus()
            }
        }, 8)
    } else if (p != null) {
        sheet.add(button("Supprimer le produit", Look.DANGER) {
            confirm("Supprimer ${p.fullName} ?", "Son stock sera effacé. Les ventes déjà faites restent dans l'historique.", "Supprimer") {
                db.deleteProduct(p.id)
                sheet.dismiss()
                refresh()
            }
        }, 8)
    }
    sheet.open(if (p != null) null else if (startName.isEmpty()) name else if (startDetail.isEmpty()) detail else price)
}

// ---------- Vente passée ----------

fun MainActivity.saleSheet(s: Sale) {
    val sheet = Sheet(this, "Vente de ${Db.timeOf(s.time).format(hourFormat)}")
    sheet.add(card(s.lines.map { l ->
        sheetRow({ set(l.name, "${l.qty} × ${money(l.price)}", end = money(l.amount)) })
    }))
    sheet.add(rowBox {
        addView(text("Total", 16f, C.text2), lp(0, WRAP_CONTENT, 1f))
        addView(text(money(s.total), 24f, bold = true))
    }, 16)
    sheet.add(button("Annuler cette vente", Look.DANGER) {
        confirm("Annuler cette vente ?", "Les produits reviennent dans le stock et le total du jour est corrigé.", "Annuler la vente") {
            db.cancelSale(s.id)
            sheet.dismiss()
            refresh()
            snack("Vente annulée, stock remis")
        }
    }, 16)
    sheet.open()
}
