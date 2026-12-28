package com.officine.app

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId

/*
 * Toutes les données vivent dans une base SQLite sur le téléphone.
 *
 * product   : un médicament ou article (nom, dosage, prix, seuil de commande)
 * lot       : une quantité reçue avec sa date de péremption (mois/année, comme sur la boîte)
 * sale      : une vente encaissée, avec son total
 * sale_line : les produits d'une vente, au prix du moment
 * sale_lot  : de quels lots la vente a pris, pour pouvoir l'annuler proprement
 */

data class Product(
    val id: Long,
    val name: String,
    val detail: String,
    val price: Long,
    val minQty: Int,
    /** Quantité vendable : les lots périmés n'y sont pas comptés. */
    val qty: Int,
    val expiredQty: Int,
    val nearestExp: String?,
) {
    val fullName get() = if (detail.isEmpty()) name else "$name $detail"
    val isOut get() = qty <= 0
    val isLow get() = qty <= minQty
}

data class Lot(val id: Long, val productId: Long, val qty: Int, val exp: String?)

data class ExpiringLot(val lot: Lot, val productName: String, val productDetail: String)

data class SaleLine(val productId: Long, val name: String, val qty: Int, val price: Long) {
    val amount get() = qty * price
}

data class Sale(val id: Long, val time: Long, val day: String, val total: Long, val lines: List<SaleLine>)

data class ProductSold(val name: String, val qty: Int, val amount: Long)

data class OutboxItem(val id: Long, val text: String, val attempts: Int)

class Db(context: Context) : SQLiteOpenHelper(context, "officine.db", null, DATABASE_VERSION) {

    override fun onConfigure(db: SQLiteDatabase) {
        db.setForeignKeyConstraintsEnabled(true)
        db.enableWriteAheadLogging()
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE product(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                detail TEXT NOT NULL DEFAULT '',
                price INTEGER NOT NULL DEFAULT 0,
                min_qty INTEGER NOT NULL DEFAULT 0)"""
        )
        db.execSQL(
            """CREATE TABLE lot(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                product_id INTEGER NOT NULL REFERENCES product(id) ON DELETE CASCADE,
                qty INTEGER NOT NULL,
                exp TEXT)"""
        )
        db.execSQL(
            """CREATE TABLE sale(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                time INTEGER NOT NULL,
                day TEXT NOT NULL,
                total INTEGER NOT NULL)"""
        )
        db.execSQL(
            """CREATE TABLE sale_line(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                sale_id INTEGER NOT NULL REFERENCES sale(id) ON DELETE CASCADE,
                product_id INTEGER NOT NULL,
                name TEXT NOT NULL,
                qty INTEGER NOT NULL,
                price INTEGER NOT NULL)"""
        )
        db.execSQL(
            """CREATE TABLE sale_lot(
                sale_id INTEGER NOT NULL REFERENCES sale(id) ON DELETE CASCADE,
                product_id INTEGER NOT NULL,
                lot_id INTEGER NOT NULL,
                exp TEXT,
                qty INTEGER NOT NULL)"""
        )
        db.execSQL("CREATE INDEX lot_product ON lot(product_id)")
        db.execSQL("CREATE INDEX sale_day ON sale(day)")
        db.execSQL("CREATE INDEX line_sale ON sale_line(sale_id)")
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS outbox(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                texte TEXT NOT NULL,
                created_at INTEGER NOT NULL,
                attempts INTEGER NOT NULL DEFAULT 0)"""
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Ajout non destructif : aucune table ni donnée existante n'est touchée.
        if (oldVersion < 2) {
            db.execSQL(
                """CREATE TABLE IF NOT EXISTS outbox(
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    texte TEXT NOT NULL,
                    created_at INTEGER NOT NULL,
                    attempts INTEGER NOT NULL DEFAULT 0)"""
            )
        }
    }

    // ---------- File d'envoi SMS (outbox) ----------

    fun enqueue(text: String) = enqueueAll(listOf(text))

    fun enqueueAll(texts: List<String>) {
        if (texts.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            val now = System.currentTimeMillis()
            for (text in texts) {
                db.insert("outbox", null, ContentValues().apply {
                    put("texte", text); put("created_at", now)
                })
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Lot d'envoi, du plus ancien au plus récent. */
    fun nextBatch(limit: Int = 8): List<OutboxItem> {
        val out = ArrayList<OutboxItem>()
        readableDatabase.rawQuery(
            "SELECT id, texte, attempts FROM outbox ORDER BY id LIMIT ?", arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) out += OutboxItem(c.getLong(0), c.getString(1), c.getInt(2))
        }
        return out
    }

    fun setAttempts(id: Long, attempts: Int) {
        writableDatabase.execSQL("UPDATE outbox SET attempts = ? WHERE id = ?", arrayOf<Any>(attempts, id))
    }

    fun delete(id: Long) {
        writableDatabase.delete("outbox", "id = ?", arrayOf(id.toString()))
    }

    /** Nettoie les messages non envoyés plus vieux que [days] jours. */
    fun purge(days: Int = 7) {
        val before = System.currentTimeMillis() - days * 24L * 60 * 60 * 1000
        writableDatabase.delete("outbox", "created_at < ?", arrayOf(before.toString()))
    }

    // ---------- Produits ----------

    fun products(): List<Product> {
        val out = ArrayList<Product>()
        readableDatabase.rawQuery(
            """SELECT p.id, p.name, p.detail, p.price, p.min_qty,
                      COALESCE(SUM(CASE WHEN l.exp IS NULL OR l.exp >= ?1 THEN l.qty END), 0),
                      COALESCE(SUM(CASE WHEN l.exp < ?1 THEN l.qty END), 0),
                      MIN(CASE WHEN l.qty > 0 THEN l.exp END)
               FROM product p LEFT JOIN lot l ON l.product_id = p.id
               GROUP BY p.id""", arrayOf(YearMonth.now().toString())
        ).use { c ->
            while (c.moveToNext()) {
                out += Product(
                    c.getLong(0), c.getString(1), c.getString(2), c.getLong(3),
                    c.getInt(4), c.getInt(5), c.getInt(6), c.getString(7)
                )
            }
        }
        // Tri en Kotlin : SQLite rangerait « Éosine » après « Zinc ».
        return out.sortedBy { fold(it.fullName) }
    }

    fun product(id: Long): Product? = products().firstOrNull { it.id == id }

    fun addProduct(name: String, detail: String, price: Long, minQty: Int, lots: List<Pair<Int, String?>>): Long {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val id = db.insert("product", null, ContentValues().apply {
                put("name", name); put("detail", detail); put("price", price); put("min_qty", minQty)
            })
            for ((qty, exp) in lots) insertLot(db, id, qty, exp)
            db.setTransactionSuccessful()
            return id
        } finally {
            db.endTransaction()
        }
    }

    fun updateProduct(id: Long, name: String, detail: String, price: Long, minQty: Int) {
        writableDatabase.update("product", ContentValues().apply {
            put("name", name); put("detail", detail); put("price", price); put("min_qty", minQty)
        }, "id = ?", arrayOf(id.toString()))
    }

    fun deleteProduct(id: Long) {
        writableDatabase.delete("product", "id = ?", arrayOf(id.toString()))
    }

    // ---------- Lots ----------

    fun lots(productId: Long): List<Lot> {
        val out = ArrayList<Lot>()
        readableDatabase.rawQuery(
            "SELECT id, product_id, qty, exp FROM lot WHERE product_id = ? AND qty > 0 ORDER BY exp IS NULL, exp",
            arrayOf(productId.toString())
        ).use { c -> while (c.moveToNext()) out += Lot(c.getLong(0), c.getLong(1), c.getInt(2), c.getString(3)) }
        return out
    }

    /** Une réception : si un lot avec la même date existe déjà, on l'augmente. */
    fun receive(productId: Long, lots: List<Pair<Int, String?>>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            for ((qty, exp) in lots) insertLot(db, productId, qty, exp)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun insertLot(db: SQLiteDatabase, productId: Long, qty: Int, exp: String?) {
        val existing = db.rawQuery(
            "SELECT id FROM lot WHERE product_id = ? AND " + (if (exp == null) "exp IS NULL" else "exp = ?"),
            if (exp == null) arrayOf(productId.toString()) else arrayOf(productId.toString(), exp)
        ).use { c -> if (c.moveToFirst()) c.getLong(0) else null }
        if (existing != null) {
            db.execSQL("UPDATE lot SET qty = qty + ? WHERE id = ?", arrayOf<Any>(qty, existing))
        } else {
            db.insert("lot", null, ContentValues().apply {
                put("product_id", productId); put("qty", qty); put("exp", exp)
            })
        }
    }

    fun updateLot(lotId: Long, qty: Int, exp: String?) {
        if (qty <= 0) {
            writableDatabase.delete("lot", "id = ?", arrayOf(lotId.toString()))
        } else {
            val db = writableDatabase
            db.beginTransaction()
            try {
                val productId = db.rawQuery("SELECT product_id FROM lot WHERE id = ?", arrayOf(lotId.toString()))
                    .use { c -> if (c.moveToFirst()) c.getLong(0) else null }
                if (productId != null) {
                    // On repasse par insertLot : deux lots de même date n'en font qu'un.
                    db.delete("lot", "id = ?", arrayOf(lotId.toString()))
                    insertLot(db, productId, qty, exp)
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }

    fun deleteLot(lotId: Long) {
        writableDatabase.delete("lot", "id = ?", arrayOf(lotId.toString()))
    }

    /** Lots encore en stock qui périment au plus tard en [limit] (mois inclus). */
    fun expiringLots(limit: YearMonth): List<ExpiringLot> {
        val out = ArrayList<ExpiringLot>()
        readableDatabase.rawQuery(
            """SELECT l.id, l.product_id, l.qty, l.exp, p.name, p.detail
               FROM lot l JOIN product p ON p.id = l.product_id
               WHERE l.qty > 0 AND l.exp IS NOT NULL AND l.exp <= ?
               ORDER BY l.exp, p.name COLLATE NOCASE""",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out += ExpiringLot(Lot(c.getLong(0), c.getLong(1), c.getInt(2), c.getString(3)), c.getString(4), c.getString(5))
            }
        }
        return out
    }

    // ---------- Ventes ----------

    /**
     * Enregistre une vente. Le stock est pris dans les lots qui périment
     * en premier, jamais dans un lot périmé. Retourne l'identifiant de la vente.
     */
    fun recordSale(cart: List<Pair<Product, Int>>): Long {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val now = System.currentTimeMillis()
            val day = LocalDate.now().toString()
            val total = cart.sumOf { (p, q) -> p.price * q }
            val saleId = db.insert("sale", null, ContentValues().apply {
                put("time", now); put("day", day); put("total", total)
            })
            for ((p, qty) in cart) {
                db.insert("sale_line", null, ContentValues().apply {
                    put("sale_id", saleId); put("product_id", p.id); put("name", p.fullName)
                    put("qty", qty); put("price", p.price)
                })
                var left = qty
                val lots = db.rawQuery(
                    """SELECT id, qty, exp FROM lot
                       WHERE product_id = ? AND qty > 0 AND (exp IS NULL OR exp >= ?)
                       ORDER BY exp IS NULL, exp""",
                    arrayOf(p.id.toString(), YearMonth.now().toString())
                ).use { c ->
                    val l = ArrayList<Triple<Long, Int, String?>>()
                    while (c.moveToNext()) l += Triple(c.getLong(0), c.getInt(1), c.getString(2))
                    l
                }
                for ((lotId, lotQty, exp) in lots) {
                    if (left == 0) break
                    val take = minOf(left, lotQty)
                    if (take == lotQty) db.delete("lot", "id = ?", arrayOf(lotId.toString()))
                    else db.execSQL("UPDATE lot SET qty = qty - ? WHERE id = ?", arrayOf<Any>(take, lotId))
                    db.insert("sale_lot", null, ContentValues().apply {
                        put("sale_id", saleId); put("product_id", p.id); put("lot_id", lotId)
                        put("exp", exp); put("qty", take)
                    })
                    left -= take
                }
                check(left == 0) { "Stock insuffisant pour ${p.fullName}" }
            }
            db.setTransactionSuccessful()
            return saleId
        } finally {
            db.endTransaction()
        }
    }

    /** Annule une vente et remet les quantités dans leurs lots. */
    fun cancelSale(saleId: Long) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.rawQuery("SELECT product_id, exp, qty FROM sale_lot WHERE sale_id = ?", arrayOf(saleId.toString())).use { c ->
                while (c.moveToNext()) {
                    val productId = c.getLong(0)
                    val stillExists = db.rawQuery("SELECT 1 FROM product WHERE id = ?", arrayOf(productId.toString()))
                        .use { it.moveToFirst() }
                    if (stillExists) insertLot(db, productId, c.getInt(2), c.getString(1))
                }
            }
            db.delete("sale", "id = ?", arrayOf(saleId.toString()))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun salesOfDay(day: LocalDate): List<Sale> {
        val sales = ArrayList<Sale>()
        val db = readableDatabase
        db.rawQuery("SELECT id, time, day, total FROM sale WHERE day = ? ORDER BY time DESC", arrayOf(day.toString())).use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val lines = ArrayList<SaleLine>()
                db.rawQuery("SELECT product_id, name, qty, price FROM sale_line WHERE sale_id = ? ORDER BY id", arrayOf(id.toString())).use { l ->
                    while (l.moveToNext()) lines += SaleLine(l.getLong(0), l.getString(1), l.getInt(2), l.getLong(3))
                }
                sales += Sale(id, c.getLong(1), c.getString(2), c.getLong(3), lines)
            }
        }
        return sales
    }

    fun soldByProduct(day: LocalDate): List<ProductSold> {
        val out = ArrayList<ProductSold>()
        readableDatabase.rawQuery(
            """SELECT l.name, SUM(l.qty), SUM(l.qty * l.price)
               FROM sale_line l JOIN sale s ON s.id = l.sale_id
               WHERE s.day = ? GROUP BY l.product_id, l.name
               ORDER BY SUM(l.qty) DESC, l.name COLLATE NOCASE""",
            arrayOf(day.toString())
        ).use { c -> while (c.moveToNext()) out += ProductSold(c.getString(0), c.getInt(1), c.getLong(2)) }
        return out
    }

    fun totalOfDay(day: LocalDate): Long = scalar("SELECT COALESCE(SUM(total), 0) FROM sale WHERE day = ?", day.toString())

    fun totalOfMonth(month: YearMonth): Long =
        scalar("SELECT COALESCE(SUM(total), 0) FROM sale WHERE day BETWEEN ? AND ?", "$month-01", "$month-31")

    /** Quantités vendues par produit depuis [since], pour mettre les habituels en haut. */
    fun soldSince(since: LocalDate): Map<Long, Int> {
        val out = HashMap<Long, Int>()
        readableDatabase.rawQuery(
            """SELECT l.product_id, SUM(l.qty) FROM sale_line l JOIN sale s ON s.id = l.sale_id
               WHERE s.day >= ? GROUP BY l.product_id""", arrayOf(since.toString())
        ).use { c -> while (c.moveToNext()) out[c.getLong(0)] = c.getInt(1) }
        return out
    }

    private fun scalar(sql: String, vararg args: String): Long =
        readableDatabase.rawQuery(sql, args).use { c -> if (c.moveToFirst()) c.getLong(0) else 0 }

    // ---------- Sauvegarde ----------

    fun wipe(db: SQLiteDatabase) {
        for (t in listOf("sale_lot", "sale_line", "sale", "lot", "product")) db.delete(t, null, null)
        db.delete("sqlite_sequence", null, null)
    }

    companion object {
        const val DATABASE_VERSION = 2

        fun timeOf(millis: Long): LocalDateTime =
            LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(millis), ZoneId.systemDefault())
    }
}
