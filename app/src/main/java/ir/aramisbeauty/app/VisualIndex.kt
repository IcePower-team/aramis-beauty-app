package ir.aramisbeauty.app

import android.content.Context
import android.util.Base64
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * v1.6.16: the photo-search index — CLIP ViT-B/32 embeddings of every
 * product photo, built offline and shipped as remote data (like
 * catalog.json). Same deal: the app fetches the latest copy on open
 * and caches it; a broken file never wipes the good one. Rebuilt
 * whenever products are added, with NO APK rebuild.
 */
object VisualIndex {

    private const val INDEX_URL =
        "https://raw.githubusercontent.com/IcePower-team/aramis-beauty-app/main/visual_index.json"
    private const val PREFS = "aramis_visual_index"
    private const val KEY_JSON = "visual_index_json"
    private const val DIM = 512

    class Index(val ids: IntArray, val embeddings: Array<FloatArray>) {

        /** Cosine similarity (rows are L2-normalized) — top-k by score. */
        fun search(query: FloatArray, topK: Int): List<Pair<Int, Float>> {
            val scored = ArrayList<Pair<Int, Float>>(ids.size)
            for (i in ids.indices) {
                val row = embeddings[i]
                var dot = 0f
                for (j in query.indices) dot += query[j] * row[j]
                scored.add(ids[i] to dot)
            }
            scored.sortByDescending { it.second }
            return scored.take(topK)
        }
    }

    /** Load the cached remote index, if any. */
    fun loadCached(context: Context): Index? {
        val json = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_JSON, null) ?: return null
        return parse(json)
    }

    /** Download the latest index; saves it to cache on success. */
    fun fetch(context: Context): Index? {
        val json = download() ?: return null
        val index = parse(json) ?: return null
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_JSON, json).apply()
        return index
    }

    private fun download(): String? {
        return try {
            val conn = URL(INDEX_URL).openConnection() as HttpURLConnection
            conn.setRequestProperty("User-Agent", "AramisBeautyApp")
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            if (conn.responseCode != 200) return null
            conn.inputStream.bufferedReader().use { it.readText() }
        } catch (_: Exception) {
            null
        }
    }

    /** Parse + sanity-check: a broken file must never wipe the index. */
    fun parse(json: String): Index? {
        return try {
            val root = JSONObject(json)
            if (root.optInt("dim", 0) != DIM) return null
            val idsArr = root.getJSONArray("ids")
            if (idsArr.length() < 100) return null
            val bytes = Base64.decode(root.getString("embeddings_b64"), Base64.DEFAULT)
            val floats = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                .asFloatBuffer()
            if (floats.remaining() != idsArr.length() * DIM) return null
            val ids = IntArray(idsArr.length()) { idsArr.getInt(it) }
            val embeddings = Array(idsArr.length()) { i ->
                FloatArray(DIM) { j -> floats.get(i * DIM + j) }
            }
            Index(ids, embeddings)
        } catch (_: Exception) {
            null
        }
    }
}
