package com.officine.app.core

import android.content.Context

/** Préférences dédiées à la relève SMS, séparées de celles de MainActivity. */
object Prefs {
    private const val NAME = "ludi_sync"
    private const val LAST_SMS_ID = "lastSmsId"
    private const val BACKFILL_DONE = "backfillDone"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun lastSmsId(ctx: Context): Long = prefs(ctx).getLong(LAST_SMS_ID, 0L)

    fun setLastSmsId(ctx: Context, id: Long) {
        prefs(ctx).edit().putLong(LAST_SMS_ID, id).apply()
    }

    fun backfillDone(ctx: Context): Boolean = prefs(ctx).getBoolean(BACKFILL_DONE, false)

    fun setBackfillDone(ctx: Context) {
        prefs(ctx).edit().putBoolean(BACKFILL_DONE, true).apply()
    }
}
