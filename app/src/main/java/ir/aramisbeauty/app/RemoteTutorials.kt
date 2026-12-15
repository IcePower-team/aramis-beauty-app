package ir.aramisbeauty.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Makeup tutorials ("آموزش‌های آرایشی", v1.6.36) as DATA, not as an
 * app version — same pattern as the discounts (RemoteDiscounts) and
 * the advisor catalog (RemoteCatalog).
 *
 * The list comes from tutorials.json in the repo, so a new blog
 * article ships by editing that file — no APK rebuild. The
 * downloaded copy is cached, and the app ships with a bundled
 * snapshot in assets/tutorials.json as the offline fallback. A
 * download is only trusted when it parses and holds at least one
 * article; otherwise the cached/bundled list stays in place.
 *
 * Each article carries its related product (id + fallback name,
 * price and image); prices and stock are NOT trusted from this
 * file — they are re-checked live from the site at display time.
 */
object RemoteTutorials {

    private const val TUTORIALS_URL =
        "https://raw.githubusercontent.com/IcePower-team/aramis-beauty-app/main/tutorials.json"
    private const val PREFS = "aramis_tutorials"
    private const val KEY_JSON = "tutorials_json"

    data class TutorialItem(
        val title: String,
        val url: String,
        val category: String,
        val relatedProductId: Int,
        // Every product the article introduces, primary first.
        // When the primary is out of stock the article screen
        // falls through to the next in-stock one in this list.
        val relatedProductIds: List<Int>,
        val relatedName: String,
        val relatedPriceToman: Int,
        val relatedImageUrl: String
    )

    /** Load the cached remote tutorials, if any. */
    fun loadCached(context: Context): List<TutorialItem>? {
        val json = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_JSON, null) ?: return null
        return parse(json)
    }

    /** Download the latest tutorials; saves them to cache on success. */
    fun fetch(context: Context): List<TutorialItem>? {
        val json = download() ?: return null
        val items = parse(json) ?: return null
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_JSON, json).apply()
        return items
    }

    /** Bundled snapshot from assets — the offline fallback when no
     * cached copy exists yet and the download fails. */
    fun loadBundled(context: Context): List<TutorialItem>? {
        return try {
            val json = context.assets.open("tutorials.json")
                .bufferedReader(Charsets.UTF_8).use { it.readText() }
            parse(json)
        } catch (_: Exception) {
            null
        }
    }

    private fun download(): String? {
        return try {
            val conn = URL(TUTORIALS_URL).openConnection() as HttpURLConnection
            conn.setRequestProperty("User-Agent", "AramisBeautyApp")
            conn.connectTimeout = 10_000
            conn.readTimeout = 10_000
            if (conn.responseCode != 200) return null
            conn.inputStream.bufferedReader().use { it.readText() }
        } catch (_: Exception) {
            null
        }
    }

    /** Parse + sanity-check: a broken or empty file must never wipe
     * the list. Articles without a title or url are skipped. */
    fun parse(json: String): List<TutorialItem>? {
        return try {
            val root = JSONObject(json)
            val arr: JSONArray = root.getJSONArray("articles")
            if (arr.length() < 1) return null
            val out = ArrayList<TutorialItem>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val title = o.optString("title").trim()
                val url = o.optString("url").trim()
                if (title.isEmpty() || url.isEmpty()) continue
                val primaryId = o.optInt("related_product_id", -1)
                val ids = ArrayList<Int>()
                o.optJSONArray("related_product_ids")?.let { arr ->
                    for (j in 0 until arr.length()) {
                        val id = arr.optInt(j, -1)
                        if (id > 0 && id !in ids) ids.add(id)
                    }
                }
                if (primaryId > 0 && primaryId !in ids) ids.add(0, primaryId)
                out.add(
                    TutorialItem(
                        title = title,
                        url = url,
                        category = o.optString("category"),
                        relatedProductId = primaryId,
                        relatedProductIds = ids,
                        relatedName = o.optString("related_name"),
                        relatedPriceToman = o.optInt("related_price", 0),
                        relatedImageUrl = o.optString("related_image")
                    )
                )
            }
            if (out.isEmpty()) null else out
        } catch (_: Exception) {
            null
        }
    }
}
