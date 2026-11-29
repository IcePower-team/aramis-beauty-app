package ir.aramisbeauty.app

import android.content.Context

/**
 * v1.6.11: "دیده‌شده‌های اخیر" — every product page the user opens in
 * the WebView is recorded (id only) in SharedPreferences, most recent
 * first, capped at [MAX_ITEMS]. Local only, no server, no account.
 * The list is read by RecentActivity; tapping a row re-opens the
 * product page in the main WebView.
 */
object RecentViews {
    private const val PREFS = "aramis_recent"
    private const val KEY_IDS = "ids"
    const val MAX_ITEMS = 12

    fun record(context: Context, id: Int) {
        val ids = list(context).toMutableList()
        ids.remove(id)
        ids.add(0, id)
        save(context, ids.take(MAX_ITEMS))
    }

    fun list(context: Context): List<Int> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_IDS, null) ?: return emptyList()
        return raw.split(",").mapNotNull { it.toIntOrNull() }
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().remove(KEY_IDS).apply()
    }

    private fun save(context: Context, ids: List<Int>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_IDS, ids.joinToString(",")).apply()
    }
}
