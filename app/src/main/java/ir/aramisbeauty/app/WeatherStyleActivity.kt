package ir.aramisbeauty.app

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatButton
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.WindowCompat
import coil.load
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import org.json.JSONObject

/**
 * v1.6.20: "استایل امروز" — weather-based style suggestion (Mahdi's
 * pick, mockup-approved 2026-12-02). The user picks their city once
 * (saved in prefs, default Tabriz); the screen fetches that city's
 * current weather and shows it on a beautiful sky card, then suggests
 * one real in-stock shop product for the weather.
 *
 * Weather comes through our own Cloudflare Worker
 * (https://wish.smart-dll.ir/weather?lat=..&lon=..) which proxies
 * Open-Meteo, so the phone only ever talks to our own domain —
 * reachable in Iran without a VPN. Product names/prices come from
 * the catalog instantly; a background live check refreshes price and
 * stock, exactly like the lens guide, and falls back to the next
 * candidate when the first pick is out of stock.
 */
class WeatherStyleActivity : AppCompatActivity() {

    private data class City(val name: String, val lat: Double, val lon: Double)

    private val cities = listOf(
        City("تبریز", 38.08, 46.29),
        City("تهران", 35.69, 51.39),
        City("اصفهان", 32.65, 51.68),
        City("شیراز", 29.59, 52.58),
        City("مشهد", 36.26, 59.61),
        City("کرج", 35.84, 50.94),
        City("قم", 34.64, 50.88),
        City("اهواز", 31.32, 48.68),
        City("کرمانشاه", 34.31, 47.07),
        City("ارومیه", 37.55, 45.08),
        City("رشت", 37.28, 49.59),
        City("اردبیل", 38.25, 48.29),
        City("زنجان", 36.68, 48.48),
        City("همدان", 34.80, 48.51),
        City("قزوین", 36.27, 50.00),
        City("ساری", 36.56, 53.06),
        City("بابل", 36.55, 52.68),
        City("یزد", 31.90, 54.37),
        City("کرمان", 30.28, 57.08),
        City("خرم‌آباد", 33.49, 48.35),
        City("سنندج", 35.32, 46.99),
        City("بوشهر", 28.92, 50.82),
        City("بندرعباس", 27.19, 56.27),
        City("کیش", 26.56, 53.97)
    )

    private data class Weather(
        val temp: Double?,
        val feelsLike: Double?,
        val humidity: Int?,
        val wind: Double?,
        val code: Int?,
        val isDay: Int,
        val sunset: String
    )

    private data class Rec(val advice: String, val productIds: List<Int>)

    /** Advice + product candidates per weather. Every candidate was
     * verified in-stock in the Nov 13 catalog snapshot; the live check
     * at display time is the final word, and the second id is the
     * fallback when the first is out of stock. */
    private fun recommend(code: Int?, temp: Double?, wind: Double?): Rec {
        val t = temp ?: 20.0
        val w = wind ?: 0.0
        return when {
            code in 95..99 -> Rec(
                "طوفانیه! امروز خونه بمون و یه روتین مراقبتی کامل انجام بده",
                listOf(353, 416)
            )
            code in 71..77 || code in 85..86 -> Rec(
                "برفیه و هوا خشکه — پوستت رو خوب آبرسانی کن",
                listOf(353, 416)
            )
            code in 51..67 || code in 80..82 -> Rec(
                "بارونیه! ریمل ضد آب بزن که آرایشت خراب نشه",
                listOf(446, 470)
            )
            (code == 0 || code == 1) && t >= 25 -> Rec(
                "هوا آفتابی و گرمه — ضدآفتاب یادت نره و رژ سبک بزن",
                listOf(385, 384)
            )
            w >= 30 -> Rec(
                "بادیه — موهات رو با تافت ثابت نگه دار",
                listOf(473, 468)
            )
            t < 12 -> Rec(
                "هوا سرده — مرطوب‌کننده بزن و یه رژ گرم انتخاب کن",
                listOf(353, 416)
            )
            code == 2 || code == 3 -> Rec(
                "هوا ابریه — آرایشت رو با اسپری فیکس تثبیت کن",
                listOf(470, 469)
            )
            code == 0 || code == 1 -> Rec(
                "هوا آفتابیه و معتدله — یه رژ شاد بزن و بدرخش",
                listOf(498, 494)
            )
            else -> Rec(
                "امروز هوای خوبیه — یه رژ شاد بزن و بدرخش",
                listOf(498, 494)
            )
        }
    }

    private fun conditionLabel(code: Int?, isDay: Int): String = when (code) {
        0 -> if (isDay == 1) "آفتابی" else "صاف و مهتابی"
        1 -> "غالباً صاف"
        2 -> "نیمه‌ابری"
        3 -> "ابری"
        45, 48 -> "مه‌آلود"
        in 51..57 -> "نم‌نم باران"
        in 61..67, in 80..82 -> "بارانی"
        in 71..77, in 85..86 -> "برفی"
        in 95..99 -> "رعدوبرق"
        else -> "—"
    }

    private val handler = Handler(Looper.getMainLooper())
    private var font: Typeface? = null
    private var fontBold: Typeface? = null

    private lateinit var content: LinearLayout
    private lateinit var cityNameView: TextView
    private lateinit var weatherHolder: LinearLayout
    private lateinit var recHolder: LinearLayout

    private var selectedCity: City = cities[0]
    private var byId: Map<Int, Catalog.ShopProduct> = emptyMap()
    private var currentRec: Rec? = null
    private var currentProductId: Int? = null
    private var liveById: Map<Int, LiveCheck.LiveInfo> = emptyMap()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_weather_style)
        supportActionBar?.hide()
        window.statusBarColor = Color.parseColor("#FDF6F0")
        WindowCompat.getInsetsController(window, window.decorView)
            .isAppearanceLightStatusBars = true
        font = ResourcesCompat.getFont(this, R.font.vazirmatn)
        fontBold = ResourcesCompat.getFont(this, R.font.vazirmatn_bold)

        val prefs = getSharedPreferences("aramis_prefs", MODE_PRIVATE)
        val savedName = prefs.getString("weather_city", null)
        selectedCity = cities.firstOrNull { it.name == savedName } ?: cities[0]

        content = findViewById(R.id.weather_content)
        findViewById<View>(R.id.weather_close).setOnClickListener { finish() }

        byId = resolveProducts()

        buildCityRow()
        weatherHolder = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        }
        content.addView(weatherHolder)
        recHolder = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        }
        content.addView(recHolder)

        val refresh = AppCompatButton(this).apply {
            text = "به‌روزرسانی"
            background = ContextCompat.getDrawable(
                this@WeatherStyleActivity, R.drawable.btn_ghost_rounded
            )
            backgroundTintList = null
            setTextColor(ContextCompat.getColor(this@WeatherStyleActivity, R.color.burgundy_dark))
            textSize = 14f
            typeface = fontBold
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(44)
            ).apply {
                topMargin = dp(16)
                gravity = Gravity.CENTER_HORIZONTAL
            }
            setOnClickListener { fetchWeather() }
        }
        content.addView(refresh)

        fetchWeather()
    }

    private fun resolveProducts(): Map<Int, Catalog.ShopProduct> {
        var list: List<Catalog.ShopProduct> = Catalog.products
        RemoteCatalog.loadCached(this)?.let { list = Catalog.merge(it) }
        return list.associateBy { it.id }
    }

    /** The mockup's city row: gold-bordered pill (pin + name +
     * chevron) and the solid pink "تغییر شهر" button. */
    private fun buildCityRow() {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val changeBtn = AppCompatButton(this).apply {
            text = "تغییر شهر"
            background = ContextCompat.getDrawable(
                this@WeatherStyleActivity, R.drawable.lens_cta_button
            )
            backgroundTintList = null
            setTextColor(Color.WHITE)
            textSize = 15f
            typeface = fontBold
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(dp(128), dp(48))
            setOnClickListener { showCityPicker() }
        }
        row.addView(changeBtn)

        val pill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(Color.WHITE)
                setStroke(dp(2), ContextCompat.getColor(this@WeatherStyleActivity, R.color.gold))
                cornerRadius = dp(24).toFloat()
            }
            setPadding(dp(14), dp(10), dp(14), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                0, dp(48), 1f
            ).apply { marginStart = dp(10) }
            isClickable = true
            isFocusable = true
            setOnClickListener { showCityPicker() }
        }
        val pin = ImageView(this).apply {
            setImageResource(R.drawable.ic_pin)
            setColorFilter(ContextCompat.getColor(this@WeatherStyleActivity, R.color.deals_pink))
            layoutParams = LinearLayout.LayoutParams(dp(20), dp(20))
        }
        pill.addView(pin)
        cityNameView = TextView(this).apply {
            text = selectedCity.name
            setTextColor(ContextCompat.getColor(this@WeatherStyleActivity, R.color.burgundy_dark))
            textSize = 17f
            typeface = fontBold
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
            )
        }
        pill.addView(cityNameView)
        val chevron = ImageView(this).apply {
            setImageResource(R.drawable.ic_chevron_down)
            setColorFilter(ContextCompat.getColor(this@WeatherStyleActivity, R.color.gold))
            layoutParams = LinearLayout.LayoutParams(dp(20), dp(20))
        }
        pill.addView(chevron)
        row.addView(pill)
        content.addView(row)
    }

    private fun showCityPicker() {
        val names = cities.map { it.name }.toTypedArray()
        val current = cities.indexOf(selectedCity)
        AlertDialog.Builder(this)
            .setTitle("شهرت رو انتخاب کن")
            .setSingleChoiceItems(names, current) { dialog, which ->
                selectedCity = cities[which]
                getSharedPreferences("aramis_prefs", MODE_PRIVATE)
                    .edit().putString("weather_city", selectedCity.name).apply()
                cityNameView.text = selectedCity.name
                dialog.dismiss()
                fetchWeather()
            }
            .setNegativeButton("لغو", null)
            .show()
    }

    private fun fetchWeather() {
        weatherHolder.removeAllViews()
        recHolder.removeAllViews()
        currentRec = null
        currentProductId = null
        val loading = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(220)
            )
        }
        val spinner = ProgressBar(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
        }
        loading.addView(spinner)
        val loadingText = TextView(this).apply {
            text = "در حال دریافت آب‌وهوا..."
            setTextColor(ContextCompat.getColor(this@WeatherStyleActivity, R.color.gray_text))
            textSize = 14f
            typeface = font
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        }
        loading.addView(loadingText)
        weatherHolder.addView(loading)

        Thread {
            val weather = fetchWeatherNow(selectedCity)
            handler.post {
                if (weather == null) renderError() else renderWeather(weather)
            }
        }.start()
    }

    private fun fetchWeatherNow(city: City): Weather? {
        return try {
            val conn = URL(
                "https://wish.smart-dll.ir/weather?lat=${city.lat}&lon=${city.lon}"
            ).openConnection() as HttpURLConnection
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            if (conn.responseCode != 200) return null
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).readText()
            conn.disconnect()
            val obj = JSONObject(body)
            Weather(
                temp = if (obj.isNull("temp")) null else obj.getDouble("temp"),
                feelsLike = if (obj.isNull("feelsLike")) null else obj.getDouble("feelsLike"),
                humidity = if (obj.isNull("humidity")) null else obj.getInt("humidity"),
                wind = if (obj.isNull("wind")) null else obj.getDouble("wind"),
                code = if (obj.isNull("code")) null else obj.getInt("code"),
                isDay = obj.optInt("isDay", 1),
                sunset = obj.optString("sunset", "")
            )
        } catch (e: Exception) {
            null
        }
    }

    private fun renderError() {
        weatherHolder.removeAllViews()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = ContextCompat.getDrawable(
                this@WeatherStyleActivity, R.drawable.lens_card_bg
            )
            setPadding(dp(16), dp(20), dp(16), dp(20))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val msg = TextView(this).apply {
            text = "دریافت آب‌وهوا ممکن نشد — اینترنتت رو چک کن و دوباره امتحان کن"
            setTextColor(ContextCompat.getColor(this@WeatherStyleActivity, R.color.burgundy_dark))
            textSize = 14f
            typeface = font
            gravity = Gravity.CENTER
        }
        box.addView(msg)
        val retry = AppCompatButton(this).apply {
            text = "دوباره امتحان کن"
            background = ContextCompat.getDrawable(
                this@WeatherStyleActivity, R.drawable.lens_cta_button
            )
            backgroundTintList = null
            setTextColor(Color.WHITE)
            textSize = 14f
            typeface = fontBold
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(44)
            ).apply {
                topMargin = dp(14)
                gravity = Gravity.CENTER_HORIZONTAL
            }
            setOnClickListener { fetchWeather() }
        }
        box.addView(retry)
        weatherHolder.addView(box)
    }

    /** The mockup's sky card: gradient sky, big weather icon, big
     * pink temperature, condition + feels-like, then the stats row. */
    private fun renderWeather(w: Weather) {
        weatherHolder.removeAllViews()
        val card = FrameLayout(this).apply {
            background = ContextCompat.getDrawable(
                this@WeatherStyleActivity, R.drawable.weather_sky_bg
            )
            elevation = dp(3).toFloat()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            setPadding(dp(18), dp(18), dp(18), dp(14))
        }
        val inner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val tempCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
            )
        }
        val temp = TextView(this).apply {
            text = if (w.temp == null) "—" else faDigits("${w.temp.toInt()}°")
            setTextColor(ContextCompat.getColor(this@WeatherStyleActivity, R.color.deals_pink))
            textSize = 52f
            typeface = fontBold
        }
        tempCol.addView(temp)
        val cond = TextView(this).apply {
            text = conditionLabel(w.code, w.isDay)
            setTextColor(ContextCompat.getColor(this@WeatherStyleActivity, R.color.burgundy_dark))
            textSize = 20f
            typeface = fontBold
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(2) }
        }
        tempCol.addView(cond)
        if (w.feelsLike != null) {
            val feels = TextView(this).apply {
                text = "حس می‌شود ${faDigits(w.feelsLike.toInt().toString())}°"
                setTextColor(ContextCompat.getColor(this@WeatherStyleActivity, R.color.gray_text))
                textSize = 14f
                typeface = font
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(4) }
            }
            tempCol.addView(feels)
        }
        topRow.addView(tempCol)
        topRow.addView(weatherIconView(w))
        inner.addView(topRow)

        val stats = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(Color.WHITE)
                cornerRadius = dp(12).toFloat()
            }
            setPadding(dp(8), dp(12), dp(8), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(14) }
        }
        stats.addView(statCell("رطوبت", if (w.humidity == null) "—" else faDigits("${w.humidity}٪"), statDot(Color.parseColor("#5FA8D3"))))
        stats.addView(divider())
        stats.addView(statCell("باد", if (w.wind == null) "—" else faDigits("${w.wind.toInt()} کیلومتر"), statLines()))
        stats.addView(divider())
        stats.addView(statCell("غروب", if (w.sunset.isEmpty()) "—" else faDigits(w.sunset), statDot(ContextCompat.getColor(this, R.color.gold))))
        inner.addView(stats)

        card.addView(inner)
        weatherHolder.addView(card)

        currentRec = recommend(w.code, w.temp, w.wind)
        renderRecommendation()
        Thread { liveCheckCandidates(currentRec!!.productIds) }.start()
    }

    /** Big weather icon, drawn with code (no new assets): a glowing
     * gold sun, a white cloud, rain drops, snow dots or a gold bolt. */
    private fun weatherIconView(w: Weather): View {
        val holder = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(118), dp(118))
        }
        val code = w.code
        when {
            code in 95..99 -> {
                holder.addView(cloudView())
                val bolt = ImageView(this).apply {
                    setImageResource(R.drawable.ic_bolt)
                    setColorFilter(ContextCompat.getColor(this@WeatherStyleActivity, R.color.gold))
                    layoutParams = FrameLayout.LayoutParams(dp(44), dp(44)).apply {
                        gravity = Gravity.CENTER
                        topMargin = dp(18)
                    }
                }
                holder.addView(bolt)
            }
            code in 71..77 || code in 85..86 -> {
                holder.addView(cloudView())
                holder.addView(dotsRow(Color.WHITE, dp(8)))
            }
            code in 51..67 || code in 80..82 -> {
                holder.addView(cloudView())
                holder.addView(dropsRow())
            }
            code == 2 || code == 3 || code == 45 || code == 48 -> {
                holder.addView(cloudView())
            }
            else -> {
                // Sun (or pale moon at night): a radial-gradient gold disc.
                val sun = View(this).apply {
                    layoutParams = FrameLayout.LayoutParams(dp(96), dp(96)).apply {
                        gravity = Gravity.CENTER
                    }
                    background = sunDrawable(if (w.isDay == 1) "#F2B705" else "#F6D98A")
                }
                holder.addView(sun)
                if (code == 1) {
                    val small = cloudViewSmall()
                    val lp = FrameLayout.LayoutParams(dp(62), dp(34)).apply {
                        gravity = Gravity.BOTTOM or Gravity.END
                    }
                    small.layoutParams = lp
                    holder.addView(small)
                }
            }
        }
        return holder
    }

    private fun sunDrawable(hex: String): GradientDrawable {
        val base = Color.parseColor(hex)
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            gradientType = GradientDrawable.RADIAL_GRADIENT
            setGradientCenter(0.35f, 0.32f)
            gradientRadius = dp(72).toFloat()
            colors = intArrayOf(
                Color.parseColor("#FFF3C4"), base,
                Color.parseColor("#D99600")
            )
        }
    }

    /** A white cloud from overlapping ovals + a flat base. */
    private fun cloudView(): View {
        val cloud = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(dp(118), dp(80)).apply {
                gravity = Gravity.CENTER
            }
        }
        fun oval(wDp: Int, hDp: Int, leftDp: Int, topDp: Int): View =
            View(this).apply {
                layoutParams = FrameLayout.LayoutParams(dp(wDp), dp(hDp)).apply {
                    leftMargin = dp(leftDp)
                    topMargin = dp(topDp)
                }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.WHITE)
                }
            }
        cloud.addView(oval(52, 52, 30, 2))
        cloud.addView(oval(44, 44, 8, 16))
        cloud.addView(oval(44, 44, 62, 16))
        val base = View(this).apply {
            layoutParams = FrameLayout.LayoutParams(dp(104), dp(34)).apply {
                leftMargin = dp(7)
                topMargin = dp(40)
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(Color.WHITE)
                cornerRadius = dp(17).toFloat()
            }
        }
        cloud.addView(base)
        return cloud
    }

    private fun cloudViewSmall(): View {
        val cloud = FrameLayout(this)
        fun oval(wDp: Int, hDp: Int, leftDp: Int, topDp: Int): View =
            View(this).apply {
                layoutParams = FrameLayout.LayoutParams(dp(wDp), dp(hDp)).apply {
                    leftMargin = dp(leftDp)
                    topMargin = dp(topDp)
                }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.WHITE)
                }
            }
        cloud.addView(oval(26, 26, 16, 0))
        cloud.addView(oval(22, 22, 2, 8))
        cloud.addView(oval(22, 22, 34, 8))
        val base = View(this).apply {
            layoutParams = FrameLayout.LayoutParams(dp(54), dp(16)).apply {
                leftMargin = dp(4)
                topMargin = dp(18)
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(Color.WHITE)
                cornerRadius = dp(8).toFloat()
            }
        }
        cloud.addView(base)
        return cloud
    }

    private fun dropsRow(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, dp(18)
            ).apply { topMargin = dp(92) }
        }
        repeat(3) {
            val drop = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(5), dp(16)).apply {
                    marginStart = dp(7)
                    marginEnd = dp(7)
                }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    setColor(Color.parseColor("#5FA8D3"))
                    cornerRadius = dp(3).toFloat()
                }
            }
            row.addView(drop)
        }
        return row
    }

    private fun dotsRow(color: Int, sizeDp: Int): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, dp(18)
            ).apply { topMargin = dp(92) }
        }
        repeat(3) {
            val dot = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(sizeDp, sizeDp).apply {
                    marginStart = dp(7)
                    marginEnd = dp(7)
                }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(color)
                }
            }
            row.addView(dot)
        }
        return row
    }

    private fun statDot(color: Int): View =
        View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(14), dp(14)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(4)
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(color)
            }
        }

    private fun statLines(): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(4) }
        }
        listOf(14, 10, 14).forEach { w ->
            val line = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(w), dp(2)).apply {
                    topMargin = dp(2)
                }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    setColor(ContextCompat.getColor(this@WeatherStyleActivity, R.color.gray_text))
                    cornerRadius = dp(1).toFloat()
                }
            }
            col.addView(line)
        }
        return col
    }

    private fun statCell(label: String, value: String, icon: View): LinearLayout {
        val cell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
            )
        }
        cell.addView(icon)
        val l = TextView(this).apply {
            text = label
            setTextColor(ContextCompat.getColor(this@WeatherStyleActivity, R.color.gray_text))
            textSize = 12f
            typeface = font
            gravity = Gravity.CENTER
        }
        cell.addView(l)
        val v = TextView(this).apply {
            text = value
            setTextColor(ContextCompat.getColor(this@WeatherStyleActivity, R.color.burgundy_dark))
            textSize = 14f
            typeface = fontBold
            gravity = Gravity.CENTER
        }
        cell.addView(v)
        return cell
    }

    private fun divider(): View =
        View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(1), dp(44)).apply {
                gravity = Gravity.CENTER_VERTICAL
            }
            setBackgroundColor(Color.parseColor("#1A000000"))
        }

    /** The mockup's recommendation card: pink-bordered, label inside,
     * advice text, then the product row (photo + name + price) and the
     * full-width pink "مشاهده" button. */
    private fun renderRecommendation() {
        val rec = currentRec ?: return
        recHolder.removeAllViews()
        val productId = currentProductId ?: rec.productIds.first()
        val product = byId[productId] ?: Catalog.ShopProduct(
            productId, "محصول پیشنهادی", 0, "", "care", emptySet(), emptySet()
        )
        val live = liveById[productId]
        val displayName = live?.name ?: product.name
        val displayPrice = live?.priceToman ?: product.priceToman
        val inStock = live?.inStock

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(
                this@WeatherStyleActivity, R.drawable.lens_result_card_bg
            )
            elevation = dp(3).toFloat()
            setPadding(dp(16), dp(14), dp(16), dp(16))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            isClickable = true
            isFocusable = true
            setOnClickListener { openProduct(product.url) }
        }
        val label = TextView(this).apply {
            text = "پیشنهاد امروز"
            setTextColor(ContextCompat.getColor(this@WeatherStyleActivity, R.color.deals_pink))
            textSize = 13f
            typeface = fontBold
            gravity = Gravity.START
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        card.addView(label)
        val advice = TextView(this).apply {
            text = rec.advice
            setTextColor(ContextCompat.getColor(this@WeatherStyleActivity, R.color.burgundy_dark))
            textSize = 14f
            typeface = font
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        card.addView(advice)

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val photo = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(76), dp(76))
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(Color.parseColor("#F6E3E8"))
                cornerRadius = dp(12).toFloat()
            }
            if (product.imageUrl.isNotEmpty()) load(product.imageUrl)
        }
        row.addView(photo)
        val middle = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
            ).apply { marginStart = dp(12) }
        }
        val name = TextView(this).apply {
            text = displayName
            setTextColor(ContextCompat.getColor(this@WeatherStyleActivity, R.color.burgundy_dark))
            textSize = 15f
            typeface = fontBold
            maxLines = 2
        }
        middle.addView(name)
        val price = TextView(this).apply {
            text = formatPrice(displayPrice)
            setTextColor(ContextCompat.getColor(this@WeatherStyleActivity, R.color.burgundy_dark))
            textSize = 16f
            typeface = fontBold
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        }
        middle.addView(price)
        if (inStock == false) {
            val badge = TextView(this).apply {
                text = "ناموجود"
                setTextColor(Color.parseColor("#C62828"))
                textSize = 12f
                typeface = font
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(4) }
            }
            middle.addView(badge)
        }
        row.addView(middle)
        card.addView(row)
        val cta = AppCompatButton(this).apply {
            text = "مشاهده"
            background = ContextCompat.getDrawable(
                this@WeatherStyleActivity, R.drawable.lens_cta_button
            )
            backgroundTintList = null
            setTextColor(Color.WHITE)
            textSize = 15f
            typeface = fontBold
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48)
            ).apply { topMargin = dp(12) }
            setOnClickListener { openProduct(product.url) }
        }
        card.addView(cta)
        recHolder.addView(card)
    }

    /** Live-check the candidates in order; the first in-stock one
     * wins. If none is in stock, keep the first (shown with the
     * "ناموجود" badge, like the lens guide). */
    private fun liveCheckCandidates(ids: List<Int>) {
        var picked: Int? = null
        val fresh = mutableMapOf<Int, LiveCheck.LiveInfo>()
        for (id in ids) {
            val info = try {
                LiveCheck.fetch(id)
            } catch (e: Exception) {
                null
            }
            if (info != null) {
                fresh[id] = info
                if (info.inStock) {
                    picked = id
                    break
                }
            }
        }
        if (picked == null && fresh.isNotEmpty()) picked = ids.first()
        val chosen = picked ?: return
        handler.post {
            if (currentRec == null) return@post
            liveById = fresh
            currentProductId = chosen
            renderRecommendation()
        }
    }

    private fun openProduct(url: String) {
        val intent = Intent(this, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = Uri.parse(url)
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        startActivity(intent)
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun faDigits(s: String): String =
        s.map { c -> if (c in '0'..'9') "۰۱۲۳۴۵۶۷۸۹"[c - '0'] else c }.joinToString("")

    private fun formatPrice(toman: Int): String {
        val grouped = String.format(Locale.US, "%,d", toman)
        return "${faDigits(grouped)} تومان"
    }
}
