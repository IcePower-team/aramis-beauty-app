package ir.aramisbeauty.app

import android.animation.ObjectAnimator
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatButton
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.WindowCompat
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * v1.6.18: "گردونه‌ی شانس" — one spin per device per 24 hours.
 * Redesign to the approved mockup: glossy wheel, gold rim, crystal
 * ball fortune card.
 *
 * Nothing is decided on the phone: the spin is a plain HTTPS POST to
 * the Cloudflare Worker (aramis-wheel) which checks the 24h cooldown
 * against the server clock, rolls the weighted segment and — on a
 * discount win — hands out one unused code from the server-side KV
 * pool and marks it claimed. The cooldown record lives in KV under
 * the device's ANDROID_ID, which does not change when the app is
 * cleared or reinstalled, so reinstalling cannot reset the 24h
 * clock. The phone only animates the wheel to the segment the
 * server returned.
 *
 * Segments (server weights): پوچ 40.4%، پیام روزانه 20%، محصول شانس
 * روز 15%، چرخش دیگه 10%، فال زیبایی 10%، تخفیف 5% 3%، تخفیف 7%
 * 1.5%، تخفیف 15% 0.1%. A discount slice with an empty code pool
 * falls back to "پوچ" on the server.
 */
class LuckyWheelActivity : AppCompatActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private var quizFont: Typeface? = null
    private var quizFontBold: Typeface? = null

    private lateinit var wheelView: WheelView
    private lateinit var spinButton: AppCompatButton
    private lateinit var hintText: TextView
    private lateinit var confetti: ConfettiView
    private lateinit var lastCodeCard: LinearLayout
    private lateinit var lastCodeText: TextView

    private var spinning = false
    private var countdownRunnable: Runnable? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_lucky_wheel)
        supportActionBar?.hide()
        window.statusBarColor = Color.parseColor("#FDF6F0")
        WindowCompat.getInsetsController(window, window.decorView)
            .isAppearanceLightStatusBars = true
        quizFont = ResourcesCompat.getFont(this, R.font.vazirmatn)
        quizFontBold = ResourcesCompat.getFont(this, R.font.vazirmatn_bold)

        wheelView = findViewById(R.id.wheel_view)
        spinButton = findViewById(R.id.wheel_spin)
        hintText = findViewById(R.id.wheel_hint)
        confetti = findViewById(R.id.wheel_confetti)
        lastCodeCard = findViewById(R.id.wheel_last_code_card)
        lastCodeText = findViewById(R.id.wheel_last_code_text)

        wheelView.slices = SLICES.mapIndexed { i, (key, label) ->
            WheelView.Slice(label, SLICE_COLORS[i])
        }

        findViewById<View>(R.id.wheel_close).setOnClickListener { finish() }
        spinButton.setOnClickListener { spin() }
        findViewById<View>(R.id.wheel_last_code_copy).setOnClickListener {
            copyLastCode()
        }

        restoreLastCode()
        startCountdownTicker()
    }

    override fun onDestroy() {
        countdownRunnable?.let { handler.removeCallbacks(it) }
        super.onDestroy()
    }

    private fun prefs() = getSharedPreferences(PREFS, MODE_PRIVATE)

    /** One spin per 24h; the server is the authority, the local time
     * only drives the countdown display. */
    private fun spin() {
        if (spinning) return
        val nextAt = prefs().getLong(KEY_NEXT_SPIN, 0L)
        if (System.currentTimeMillis() < nextAt) {
            Toast.makeText(this, "هنوز وقتش نشده", Toast.LENGTH_SHORT).show()
            refreshCountdown()
            return
        }
        val deviceId = Settings.Secure.getString(
            contentResolver, Settings.Secure.ANDROID_ID
        ) ?: ""
        if (deviceId.isBlank()) {
            Toast.makeText(this, "شناسه‌ی دستگاه پیدا نشد", Toast.LENGTH_SHORT).show()
            return
        }
        spinning = true
        spinButton.isEnabled = false
        hintText.text = "در حال چرخش..."

        Thread {
            try {
                val conn = (URL(WORKER_URL).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 10_000
                    readTimeout = 10_000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                }
                val body = JSONObject().put("deviceId", deviceId).toString()
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                val response = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()
                val json = JSONObject(response)
                handler.post { onSpinResult(json) }
            } catch (e: Exception) {
                handler.post {
                    spinning = false
                    spinButton.isEnabled = true
                    hintText.text = "برای چرخوندن گردونه اینترنت لازمه"
                    Toast.makeText(
                        this, "وصل نشد؛ اینترنت رو چک کن و دوباره امتحان کن",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }.start()
    }

    /** Worker contract: {"result": segment | "too_soon", "code",
     * "percent", "nextSpinAt": epoch ms}. "too_soon" maps to the
     * countdown state using the server's nextSpinAt. */
    private fun onSpinResult(json: JSONObject) {
        val result = json.optString("result", "empty")
        val nextSpinAt = json.optLong("nextSpinAt", 0L)
        prefs().edit()
            .putLong(
                KEY_NEXT_SPIN,
                if (nextSpinAt > 0) nextSpinAt
                else System.currentTimeMillis() + DAY_MS
            )
            .apply()
        if (result == "too_soon") {
            spinning = false
            Toast.makeText(this, "هنوز وقتش نشده", Toast.LENGTH_SHORT).show()
            refreshCountdown()
            return
        }
        val code = if (json.isNull("code")) null else json.optString("code", null)
        val percent = if (json.isNull("percent")) null else json.optInt("percent")

        val sliceIndex = SLICES.indexOfFirst { it.first == result }
            .takeIf { it >= 0 } ?: SLICES.indexOfFirst { it.first == "empty" }
        animateToSlice(sliceIndex) { showResult(result, code, percent) }
    }

    /** 5 full turns, then land the winning slice's center on the
     * pointer (top). Ends with a slow ease-out like a real wheel. */
    private fun animateToSlice(sliceIndex: Int, onEnd: () -> Unit) {
        val current = (wheelView.rotation % 360f + 360f) % 360f
        val targetAngle = 360f - (sliceIndex * 45f + 22.5f)
        val delta = (targetAngle - current + 360f) % 360f
        val end = wheelView.rotation + 360f * 5 + delta
        ObjectAnimator.ofFloat(wheelView, "rotation", wheelView.rotation, end).apply {
            duration = 4500
            interpolator = DecelerateInterpolator(1.8f)
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    wheelView.rotation = (end % 360f + 360f) % 360f
                    spinning = false
                    onEnd()
                }
            })
            start()
        }
    }

    private fun showResult(segment: String, code: String?, percent: Int?) {
        when (segment) {
            "empty" -> resultDialog(
                "پوچ شد!",
                "این بار شانس باهات نبود؛ فردا دوباره بچرخون."
            )
            "daily" -> startActivity(
                Intent(this, DailyMessageActivity::class.java)
            )
            "random_product" -> pickRandomProduct()?.let { openProduct(it.url) }
                ?: Toast.makeText(this, "محصولی پیدا نشد", Toast.LENGTH_SHORT).show()
            "extra_spin" -> {
                // Bonus spin: the server allows an immediate re-spin
                // inside the same 24h window — clear the local clock.
                prefs().edit().putLong(KEY_NEXT_SPIN, 0L).apply()
                resultDialog(
                    "یه چرخش دیگه برنده شدی!",
                    "همین الان دوباره بچرخون."
                )
            }
            "fortune" -> fortuneDialog(FORTUNES.random())
            "disc5", "disc7", "disc15" -> {
                if (code != null && percent != null) {
                    prefs().edit()
                        .putString(KEY_LAST_CODE, code)
                        .putInt(KEY_LAST_PERCENT, percent)
                        .apply()
                    restoreLastCode()
                    confetti.start()
                    prizeDialog(percent, code)
                } else {
                    resultDialog("پوچ شد!", "این بار شانس باهات نبود؛ فردا دوباره بچرخون.")
                }
            }
        }
        refreshCountdown()
    }

    private fun pickRandomProduct(): Catalog.ShopProduct? {
        var list: List<Catalog.ShopProduct> = Catalog.products
        RemoteCatalog.loadCached(this)?.let { list = Catalog.merge(it) }
        val inStock = list.filter { it.inStock }
        return (inStock.ifEmpty { list }).randomOrNull()
    }

    private fun openProduct(url: String) {
        val intent = Intent(this, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = Uri.parse(url)
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        startActivity(intent)
    }

    /** Fortune gets its own card (crystal ball, gold rim) — the
     * generic result dialog stays for پوچ / چرخش دیگه. */
    private fun fortuneDialog(message: String) {
        val dialog = Dialog(this)
        dialog.setContentView(R.layout.dialog_wheel_fortune)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.findViewById<TextView>(R.id.fortune_message).text = message
        dialog.findViewById<AppCompatButton>(R.id.fortune_ok).setOnClickListener {
            dialog.dismiss()
        }
        dialog.show()
    }

    private fun resultDialog(title: String, message: String) {
        val dialog = Dialog(this)
        dialog.setContentView(R.layout.dialog_wheel_result)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.findViewById<TextView>(R.id.result_title).text = title
        dialog.findViewById<TextView>(R.id.result_message).text = message
        dialog.findViewById<AppCompatButton>(R.id.result_ok).setOnClickListener {
            dialog.dismiss()
        }
        dialog.show()
    }

    private fun prizeDialog(percent: Int, code: String) {
        val dialog = Dialog(this)
        dialog.setContentView(R.layout.dialog_wheel_prize)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.findViewById<TextView>(R.id.prize_percent).text =
            "کد تخفیف ${faDigits(percent.toString())}٪"
        dialog.findViewById<TextView>(R.id.prize_code).text = code
        dialog.findViewById<AppCompatButton>(R.id.prize_copy).setOnClickListener {
            copyCode(code)
        }
        dialog.findViewById<TextView>(R.id.prize_close).setOnClickListener {
            dialog.dismiss()
        }
        dialog.setCancelable(true)
        dialog.show()
    }

    private fun copyCode(code: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("کد تخفیف", code))
        Toast.makeText(this, "کد کپی شد", Toast.LENGTH_SHORT).show()
    }

    private fun copyLastCode() {
        prefs().getString(KEY_LAST_CODE, null)?.let { copyCode(it) }
    }

    /** A won code stays on the wheel screen until the next spin, so
     * closing the popup by accident does not lose it. */
    private fun restoreLastCode() {
        val code = prefs().getString(KEY_LAST_CODE, null)
        val percent = prefs().getInt(KEY_LAST_PERCENT, 0)
        if (code != null && percent > 0) {
            lastCodeText.text =
                "کد برنده‌شده‌ی تو (${faDigits(percent.toString())}٪): $code"
            lastCodeCard.visibility = View.VISIBLE
        } else {
            lastCodeCard.visibility = View.GONE
        }
    }

    private fun startCountdownTicker() {
        val runnable = object : Runnable {
            override fun run() {
                refreshCountdown()
                handler.postDelayed(this, 30_000)
            }
        }
        countdownRunnable = runnable
        handler.post(runnable)
    }

    private fun refreshCountdown() {
        if (spinning) return
        val nextAt = prefs().getLong(KEY_NEXT_SPIN, 0L)
        val remaining = nextAt - System.currentTimeMillis()
        if (remaining <= 0) {
            hintText.text = "هر روز یه بار بچرخون!"
            spinButton.isEnabled = true
        } else {
            val hours = remaining / 3_600_000
            val minutes = (remaining % 3_600_000) / 60_000
            hintText.text = if (hours > 0) {
                "چرخش بعدی: ${faDigits(hours.toString())} ساعت و " +
                    "${faDigits(minutes.toString())} دقیقه دیگه"
            } else {
                "چرخش بعدی: ${faDigits(minutes.toString())} دقیقه دیگه"
            }
            spinButton.isEnabled = false
        }
    }

    private fun faDigits(s: String): String =
        s.map { c ->
            if (c in '0'..'9') "۰۱۲۳۴۵۶۷۸۹"[c - '0'] else c
        }.joinToString("")

    companion object {
        private const val PREFS = "aramis_wheel"
        private const val KEY_NEXT_SPIN = "next_spin_at"
        private const val KEY_LAST_CODE = "last_code"
        private const val KEY_LAST_PERCENT = "last_percent"
        private const val DAY_MS = 24L * 60 * 60 * 1000
        private const val WORKER_URL =
            "https://aramis-wheel.cipherconf.workers.dev/spin"

        /** Slice order clockwise from the top (pointer at the top). */
        private val SLICES = listOf(
            "random_product" to "محصول شانس",
            "extra_spin" to "چرخش دیگه",
            "fortune" to "فال زیبایی",
            "disc15" to "تخفیف ۱۵٪",
            "disc5" to "تخفیف ۵٪",
            "disc7" to "تخفیف ۷٪",
            "daily" to "پیام روزانه",
            "empty" to "پوچ"
        )
        private val SLICE_COLORS = intArrayOf(
            0xFF7ED9A7.toInt(), 0xFFB39DDB.toInt(), 0xFFFFC08A.toInt(),
            0xFFFF7A6B.toInt(), 0xFF6EC1E8.toInt(), 0xFFA78BFA.toInt(),
            0xFFFFB347.toInt(), 0xFFF48FB1.toInt()
        )
        private val FORTUNES = listOf(
            "امروز روز خوبیه برای یه رژ جدید.",
            "یه برق لب، کل آرایشت رو عوض می‌کنه.",
            "امروز پوستت تشنه‌ی یه مرطوبه.",
            "یه خط چشم ظریف، امروز بهت میاد.",
            "امروز روز لنزه؛ چشمات حرف می‌زنن.",
            "یه عطر جدید، یه حس جدید.",
            "امروز ابروهات رو مرتب کن؛ فرقش رو می‌بینی.",
            "یه رژ گونه‌ی صورتی، امروز رو قشنگ‌تر می‌کنه.",
            "امروز به ناخن‌هات یه رنگ شاد بزن.",
            "یه ماسک صورت، امشب بهترین دوستته."
        )
    }
}
