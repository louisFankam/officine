package com.officine.app

import android.content.ContentValues
import android.database.Cursor
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.io.OutputStream

/**
 * Sauvegarde complète en un seul fichier JSON, écrit là où elle choisit
 * (mémoire du téléphone, carte SD). Aucune connexion nécessaire.
 */
object Backup {
    private val tables = listOf("product", "lot", "sale", "sale_line", "sale_lot")

    fun write(db: Db, out: OutputStream) {
        val root = JSONObject()
        root.put("app", "officine")
        root.put("version", 1)
        root.put("date", System.currentTimeMillis())
        val r = db.readableDatabase
        for (t in tables) {
            val arr = JSONArray()
            r.rawQuery("SELECT * FROM $t", null).use { c ->
                while (c.moveToNext()) {
                    val o = JSONObject()
                    for (i in 0 until c.columnCount) {
                        when (c.getType(i)) {
                            Cursor.FIELD_TYPE_NULL -> o.put(c.getColumnName(i), JSONObject.NULL)
                            Cursor.FIELD_TYPE_INTEGER -> o.put(c.getColumnName(i), c.getLong(i))
                            else -> o.put(c.getColumnName(i), c.getString(i))
                        }
                    }
                    arr.put(o)
                }
            }
            root.put(t, arr)
        }
        out.bufferedWriter(Charsets.UTF_8).use { it.write(root.toString()) }
    }

    /** Remplace toutes les données par celles du fichier. Lève une exception si le fichier n'est pas valide. */
    fun restore(db: Db, input: InputStream) {
        val text = input.bufferedReader(Charsets.UTF_8).use { it.readText() }
        val root = JSONObject(text)
        require(root.optString("app") == "officine") { "Ce fichier n'est pas une sauvegarde Ludi" }
        val w = db.writableDatabase
        w.beginTransaction()
        try {
            db.wipe(w)
            for (t in tables) {
                val arr = root.optJSONArray(t) ?: continue
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val cv = ContentValues()
                    for (key in o.keys()) {
                        when (val v = o.get(key)) {
                            JSONObject.NULL -> cv.putNull(key)
                            is Number -> cv.put(key, v.toLong())
                            else -> cv.put(key, v.toString())
                        }
                    }
                    w.insertOrThrow(t, null, cv)
                }
            }
            w.setTransactionSuccessful()
        } finally {
            w.endTransaction()
        }
    }
}
