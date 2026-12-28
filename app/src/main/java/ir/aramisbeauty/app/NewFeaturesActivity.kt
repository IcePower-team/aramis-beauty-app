package ir.aramisbeauty.app

import android.app.Activity
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.TimePickerDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import androidx.appcompat.app.AlertDialog
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.speech.RecognizerIntent
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationCompat
import coil.load
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.*
import kotlin.concurrent.thread
import kotlin.math.abs

/** v1.6.40 feature round: routine calendar, expiry, undertone, wishlist,
 * compare, voice search, weekly poll (local), offline catalog.
 * All data on-device except catalog downloads. */
class NewFeaturesActivity : AppCompatActivity() {
    private lateinit var root: LinearLayout
    private var products: List<Catalog.ShopProduct> = Catalog.products
    private val prefs by lazy { getSharedPreferences("aramis_new_features", MODE_PRIVATE) }
    private var compareA: Catalog.ShopProduct? = null
    private var compareB: Catalog.ShopProduct? = null
    private var expiryPick: Catalog.ShopProduct? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.hide()
        window.statusBarColor = Color.parseColor("#FDF6F0")
        val scroll = ScrollView(this)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(28))
            setBackgroundColor(Color.parseColor("#FDF6F0"))
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        scroll.addView(root); setContentView(scroll)
        RemoteCatalog.loadCached(this)?.let { products = Catalog.merge(it) }
        thread { RemoteCatalog.fetch(this)?.let { val m = Catalog.merge(it); runOnUiThread { products = m } } }
        when (intent.getStringExtra("mode")) {
            "routine" -> routineScreen(); "expiry" -> expiryScreen()
            "undertone" -> undertoneScreen(); "wishlist" -> wishlistScreen()
            "compare" -> compareScreen(); "voice" -> voiceScreen()
            "poll" -> pollScreen()
            "offline" -> offlineScreen(); else -> routineScreen()
        }
    }

    // ---------- UI helpers ----------
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun fa(s: Any): String = s.toString().map { if (it in '0'..'9') "۰۱۲۳۴۵۶۷۸۹"[it - '0'] else it }.joinToString("")
    // All user-facing dates are Jalali (Mahdi 2026-12-28); internal storage
    // keys stay Gregorian so existing ticks/votes keep working.
    private val jalaliMonths = arrayOf("فروردین","اردیبهشت","خرداد","تیر","مرداد","شهریور","مهر","آبان","آذر","دی","بهمن","اسفند")
    private val jalaliWeekdays = arrayOf("","یکشنبه","دوشنبه","سه‌شنبه","چهارشنبه","پنجشنبه","جمعه","شنبه")
    private fun persianCal(millis: Long): android.icu.util.Calendar =
        android.icu.util.Calendar.getInstance(android.icu.util.ULocale("fa_IR@calendar=persian")).apply { timeInMillis = millis }
    private fun jalali(millis: Long, withTime: Boolean = false, withWeekday: Boolean = false): String {
        val c = persianCal(millis)
        val base = "${fa(c.get(android.icu.util.Calendar.DAY_OF_MONTH))} ${jalaliMonths[c.get(android.icu.util.Calendar.MONTH)]} ${fa(c.get(android.icu.util.Calendar.YEAR))}"
        val dated = if (withWeekday) "${jalaliWeekdays[c.get(android.icu.util.Calendar.DAY_OF_WEEK)]}، $base" else base
        if (!withTime) return dated
        val hh = String.format(Locale.US, "%02d", c.get(android.icu.util.Calendar.HOUR_OF_DAY))
        val mm = String.format(Locale.US, "%02d", c.get(android.icu.util.Calendar.MINUTE))
        return "$dated، ساعت ${fa(hh)}:${fa(mm)}"
    }
    private fun jalaliDayMonth(millis: Long): String {
        val c = persianCal(millis)
        return "${fa(c.get(android.icu.util.Calendar.DAY_OF_MONTH))} ${jalaliMonths[c.get(android.icu.util.Calendar.MONTH)]}"
    }
    private fun money(v: Int) = fa(String.format(Locale.US, "%,d", v).replace(',', '٬')) + " تومان"
    private fun title(t: String) = TextView(this).apply {
        text = t; textSize = 22f; setTextColor(Color.parseColor("#4A0819"))
        typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.RIGHT
        setPadding(0, dp(6), 0, dp(10))
    }.also { root.addView(it) }
    private fun label(t: String, size: Float = 15f, parent: LinearLayout = root) = TextView(this).apply {
        text = t; textSize = size; setTextColor(Color.parseColor("#333333")); gravity = Gravity.RIGHT
        setPadding(0, dp(6), 0, dp(6))
    }.also { parent.addView(it) }
    private fun rounded(fill: String, radius: Int = 24, stroke: String? = null) = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE; cornerRadius = dp(radius).toFloat()
        setColor(Color.parseColor(fill))
        if (stroke != null) setStroke(dp(1), Color.parseColor(stroke))
    }
    private fun btn(t: String, parent: LinearLayout = root, click: () -> Unit) = Button(this).apply {
        text = t; textSize = 15f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD
        background = rounded("#D6336C", 24) // soft pill, like lens_cta_button
        stateListAnimator = null; elevation = 0f
        layoutParams = LinearLayout.LayoutParams(-1, dp(52)).apply { setMargins(0, dp(6), 0, dp(6)) }
        setOnClickListener { click() }
    }.also { parent.addView(it) }
    private fun ghostBtn(t: String, parent: LinearLayout = root, click: () -> Unit) = Button(this).apply {
        text = t; textSize = 15f; setTextColor(Color.parseColor("#6E0B28")); typeface = Typeface.DEFAULT_BOLD
        background = rounded("#FFFFFF", 24, "#E8C9D4"); stateListAnimator = null; elevation = 0f
        layoutParams = LinearLayout.LayoutParams(-1, dp(52)).apply { setMargins(0, dp(6), 0, dp(6)) }
        setOnClickListener { click() }
    }.also { parent.addView(it) }
    private fun input(hint: String, parent: LinearLayout = root) = EditText(this).apply {
        this.hint = hint; textSize = 15f; gravity = Gravity.RIGHT
        setTextColor(Color.parseColor("#222222")); setHintTextColor(Color.parseColor("#888888"))
        background = rounded("#FFFFFF", 20, "#E8C9D4"); setPadding(dp(16), 0, dp(16), 0)
        layoutParams = LinearLayout.LayoutParams(-1, dp(54)).apply { setMargins(0, dp(6), 0, dp(6)) }
    }.also { parent.addView(it) }
    private fun back() = ghostBtn("بازگشت") { finish() }
    private fun norm(s: String) = s.replace('ي', 'ی').replace('ك', 'ک').replace("\u200c", " ").lowercase()
    private fun search(q: String, inStockOnly: Boolean = false): List<Catalog.ShopProduct> {
        val nq = norm(q).trim(); if (nq.isEmpty()) return emptyList()
        return products.filter { (!inStockOnly || it.inStock) && norm(it.name).contains(nq) }
            .sortedByDescending { it.inStock }.take(12)
    }
    private fun productRow(p: Catalog.ShopProduct, actionLabel: String? = null, parent: LinearLayout = root, action: ((Catalog.ShopProduct) -> Unit)? = null) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(10), dp(10), dp(10)); background = rounded("#FFFFFF", 20, "#F3DEE6")
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(5), 0, dp(5)) }
        }
        val img = ImageView(this).apply { layoutParams = LinearLayout.LayoutParams(dp(56), dp(56)); load(p.imageUrl) }
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
        texts.addView(TextView(this).apply { text = p.name; textSize = 14f; setTextColor(Color.parseColor("#222222")); gravity = Gravity.RIGHT })
        texts.addView(TextView(this).apply {
            text = money(p.priceToman) + if (p.inStock) " • موجود" else " • ناموجود"
            textSize = 13f; setTextColor(Color.parseColor(if (p.inStock) "#1E7D32" else "#B71C1C")); gravity = Gravity.RIGHT
        })
        row.addView(img); row.addView(texts)
        if (actionLabel != null && action != null) row.addView(Button(this).apply {
            text = actionLabel; textSize = 13f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD
            background = rounded("#D6336C", 20); stateListAnimator = null; elevation = 0f
            layoutParams = LinearLayout.LayoutParams(-2, dp(42)).apply { setMargins(dp(6), 0, 0, 0) }
            setPadding(dp(14), 0, dp(14), 0); setOnClickListener { action(p) }
        })
        row.setOnClickListener { openProduct(p) }
        parent.addView(row)
    }
    private fun openProduct(p: Catalog.ShopProduct) {
        startActivity(Intent(this, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW; data = Uri.parse(p.url)
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        })
    }
    private fun searchBox(hint: String, inStockOnly: Boolean = false, actionLabel: String, action: (Catalog.ShopProduct) -> Unit) {
        // Each search box owns its container: clearing results must never
        // remove sibling controls (the compare screen has two search boxes).
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        root.addView(box)
        val q = input(hint, box)
        val results = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        btn("جستجو", box) {
            results.removeAllViews()
            val res = search(q.text.toString(), inStockOnly)
            if (res.isEmpty()) label("محصولی پیدا نشد.", parent = results)
            res.forEach { productRow(it, actionLabel, results, action) }
        }
        box.addView(results)
    }
    private fun jsonArr(key: String): JSONArray = try { JSONArray(prefs.getString(key, "[]")) } catch (_: Exception) { JSONArray() }
    private fun saveArr(key: String, arr: JSONArray) = prefs.edit().putString(key, arr.toString()).apply()

    // ---------- 1) Routine calendar ----------
    private fun routineScreen() {
        title("تقویم روتین پوستی 🌸")
        label("روتین صبح و شب رو از محصول‌های واقعی فروشگاه بچین، هر روز تیک بزن و یادآوری بگیر.")
        label("امروز: ${jalali(System.currentTimeMillis(), withWeekday = true)}", 16f)
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        for ((slot, name) in listOf("morning" to "☀️ روتین صبح", "night" to "🌙 روتین شب")) {
            label(name, 18f)
            val arr = jsonArr("routine_$slot")
            if (arr.length() == 0) label("هنوز محصولی اضافه نشده.")
            for (i in 0 until arr.length()) {
                val id = arr.getInt(i); val p = products.firstOrNull { it.id == id } ?: continue
                val doneKey = "tick_${today}_${slot}_$id"
                val cb = CheckBox(this).apply {
                    text = p.name; textSize = 15f; isChecked = prefs.getBoolean(doneKey, false)
                    setTextColor(Color.parseColor("#222222")); gravity = Gravity.RIGHT
                    background = rounded("#FFFFFF", 20, "#F3DEE6"); setPadding(dp(14), dp(10), dp(14), dp(10))
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(5), 0, dp(5)) }
                    setOnCheckedChangeListener { _, v -> prefs.edit().putBoolean(doneKey, v).apply() }
                }; root.addView(cb)
            }
            searchBox("جستجوی محصول برای $name", true, "افزودن") { p ->
                val a = jsonArr("routine_$slot"); a.put(p.id); saveArr("routine_$slot", a); recreate()
            }
            btn("⏰ یادآوری $name") {
                TimePickerDialog(this, { _, h, m ->
                    prefs.edit().putInt("routine_time_$slot", h * 60 + m).apply()
                    FeatureAlarmReceiver.scheduleDaily(this, slot, h, m)
                    Toast.makeText(this, "یادآوری ساعت ${fa(h)}:${fa(String.format("%02d", m))} تنظیم شد", Toast.LENGTH_LONG).show()
                }, if (slot == "morning") 8 else 22, 0, true).show()
            }
        }
        // last 7 days
        label("۷ روز اخیر:", 17f)
        val sb = StringBuilder()
        for (d in 6 downTo 0) {
            val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -d) }
            val key = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.time)
            val any = prefs.all.keys.any { it.startsWith("tick_$key") && prefs.getBoolean(it, false) }
            sb.append("${jalaliDayMonth(cal.timeInMillis)} ${if (any) "✅" else "⬜"}\n")
        }
        label(sb.toString().trim(), 15f); back()
    }

    // ---------- 2) Expiry tracker ----------
    private fun expiryScreen() {
        title("تاریخ انقضای محصول‌ها 🗓️")
        label("محصولی که خریدی رو ثبت کن؛ ۷ روز قبل از تموم شدنش یادآوری خرید دوباره میاد.")
        val arr = jsonArr("expiry")
        if (arr.length() == 0) label("هنوز محصولی ثبت نشده.")
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i); val p = products.firstOrNull { it.id == o.getInt("id") }
            val days = ((o.getLong("end") - System.currentTimeMillis()) / 86400000).toInt()
            label("• ${p?.name ?: o.optString("name")} — پایان: ${jalali(o.getLong("end"))} — ${if (days >= 0) fa(days) + " روز مانده" else "تمام شده"}")
            if (p != null && days <= 14) productRow(p, "خرید دوباره") { openProduct(it) }
        }
        searchBox("جستجوی محصول خریداری‌شده", false, "انتخاب") { p ->
            expiryPick = p; label("انتخاب شد: ${p.name} — حالا تاریخ پایان رو انتخاب کن.")
            btn("انتخاب تاریخ پایان") { jalaliDatePopup(p) }
        }
        back()
    }

    private fun jalaliDatePopup(p: Catalog.ShopProduct) {
        // Jalali year/month/day picker (no Gregorian DatePickerDialog).
        val now = persianCal(System.currentTimeMillis())
        val curYear = now.get(android.icu.util.Calendar.YEAR)
        val years = (curYear..curYear + 5).toList()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(18), dp(14), dp(18), dp(10)); setBackgroundColor(Color.parseColor("#FDF6F0"))
        }
        box.addView(TextView(this).apply {
            text = "تاریخ پایان ${p.name}"; textSize = 18f; typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#4A0819")); gravity = Gravity.RIGHT
        })
        fun spinner(items: List<String>, sel: Int): Spinner {
            val sp = Spinner(this).apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(52), 1f).apply { setMargins(dp(4), dp(8), dp(4), dp(8)) }
                background = rounded("#FFFFFF", 20, "#E8C9D4"); setPadding(dp(10), 0, dp(10), 0)
            }
            sp.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, items).apply {
                setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            }
            sp.setSelection(sel.coerceIn(0, items.size - 1)); return sp
        }
        val daySp = spinner((1..31).map { fa(it) }, now.get(android.icu.util.Calendar.DAY_OF_MONTH) - 1)
        val monthSp = spinner(jalaliMonths.toList(), now.get(android.icu.util.Calendar.MONTH))
        val yearSp = spinner(years.map { fa(it) }, 0)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; layoutDirection = View.LAYOUT_DIRECTION_RTL
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        row.addView(daySp); row.addView(monthSp); row.addView(yearSp); box.addView(row)
        var dialog: AlertDialog? = null
        btn("ثبت تاریخ پایان", box) {
            val y = years[yearSp.selectedItemPosition]
            val m = monthSp.selectedItemPosition
            val endCal = persianCal(System.currentTimeMillis()).apply {
                set(android.icu.util.Calendar.YEAR, y)
                set(android.icu.util.Calendar.MONTH, m)
                set(android.icu.util.Calendar.DAY_OF_MONTH, 1)
            }
            val maxDay = endCal.getActualMaximum(android.icu.util.Calendar.DAY_OF_MONTH)
            val d = (daySp.selectedItemPosition + 1).coerceAtMost(maxDay)
            endCal.apply {
                set(android.icu.util.Calendar.DAY_OF_MONTH, d)
                set(android.icu.util.Calendar.HOUR_OF_DAY, 10)
                set(android.icu.util.Calendar.MINUTE, 0)
                set(android.icu.util.Calendar.SECOND, 0)
                set(android.icu.util.Calendar.MILLISECOND, 0)
            }
            val end = endCal.timeInMillis
            val a = jsonArr("expiry")
            a.put(JSONObject().put("id", p.id).put("name", p.name).put("end", end))
            saveArr("expiry", a)
            FeatureAlarmReceiver.scheduleOnce(this, p.id, end - 7L * 86400000,
                "محصولت داره تموم می‌شه 🌸", "${p.name} تا ۷ روز دیگه تموم می‌شه؛ برای خرید دوباره آماده‌ای؟")
            dialog?.dismiss()
            Toast.makeText(this, "ثبت شد ✅ پایان: ${jalali(end)}", Toast.LENGTH_LONG).show(); recreate()
        }
        ghostBtn("بعداً", box) { dialog?.dismiss() }
        dialog = AlertDialog.Builder(this).setView(box).create()
        dialog.window?.setBackgroundDrawable(rounded("#FDF6F0", 28))
        dialog.show()
    }

    // ---------- 3) Undertone ----------
    private fun undertoneScreen() {
        title("آزمون رنگ پوست 📸")
        label("یه عکس واضح از صورتت توی نور طبیعی بگیر یا انتخاب کن. تحلیل روی خود گوشی انجام می‌شه و عکست جایی ارسال نمی‌شه. نتیجه تقریبیه و به نور عکس بستگی داره.")
        btn("📷 گرفتن عکس") {
            @Suppress("DEPRECATION") startActivityForResult(Intent(MediaStore.ACTION_IMAGE_CAPTURE), 41)
        }
        btn("🖼️ انتخاب از گالری") {
            @Suppress("DEPRECATION") startActivityForResult(Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI), 42)
        }
        back()
    }
    private fun analyzeUndertone(bmp: Bitmap) {
        // average of central region (face area heuristic)
        var r = 0L; var g = 0L; var b = 0L; var n = 0
        val x0 = bmp.width / 3; val x1 = bmp.width * 2 / 3
        val y0 = bmp.height / 4; val y1 = bmp.height * 3 / 4
        var x = x0; while (x < x1) { var y = y0; while (y < y1) {
            val c = bmp.getPixel(x, y); r += Color.red(c); g += Color.green(c); b += Color.blue(c); n++; y += 4
        }; x += 4 }
        if (n == 0) { label("عکس خوانده نشد."); return }
        val ar = (r / n).toInt(); val ag = (g / n).toInt(); val ab = (b / n).toInt()
        val warmScore = (ar - ab) // red/yellow dominance
        val (tone, advice) = when {
            warmScore > 45 -> "گرم 🌞" to "ته‌رنگت گرمه؛ کرم پودر با ته‌مایه زرد/طلایی و رژهای هلویی و آجری بهت میان."
            warmScore < 18 -> "سرد ❄️" to "ته‌رنگت سرده؛ کرم پودر با ته‌مایه صورتی و رژهای صورتی و توتی بهت میان."
            else -> "خنثی ⚖️" to "ته‌رنگت خنثی‌ه؛ بیشتر رنگ‌ها بهت میان، کرم پودر طبیعی و رژ نود انتخاب امنیه."
        }
        label("نتیجه تقریبی: ته‌رنگ $tone", 18f); label(advice)
        label("پیشنهاد موجود فروشگاه:", 17f)
        val foundations = products.filter { it.inStock && norm(it.name).contains("کرم پودر") }.take(3)
        val lipsticks = products.filter { it.inStock && norm(it.name).contains("رژ") }.take(3)
        (foundations + lipsticks).forEach { productRow(it) }
        if (foundations.isEmpty() && lipsticks.isEmpty()) label("فعلاً پیشنهاد موجودی در کاتالوگ نیست.")
    }

    // ---------- 4) Wishlist share ----------
    private fun wishlistScreen() {
        title("لیست خرید اشتراکی 🎁")
        label("لیستت رو بچین و با یه لینک/متن برای هرکی خواستی بفرست؛ طرف مقابل می‌تونه همینجا واردش کنه.")
        val arr = jsonArr("wishlist")
        if (arr.length() == 0) label("لیست خالیه.")
        var total = 0
        for (i in 0 until arr.length()) {
            val p = products.firstOrNull { it.id == arr.getInt(i) } ?: continue
            total += p.priceToman; productRow(p, "حذف") { prod ->
                val a = JSONArray(); for (j in 0 until arr.length()) if (arr.getInt(j) != prod.id) a.put(arr.getInt(j))
                saveArr("wishlist", a); recreate()
            }
        }
        if (arr.length() > 0) label("جمع لیست: ${money(total)}", 17f)
        searchBox("جستجوی محصول برای لیست", false, "افزودن") { p ->
            val a = jsonArr("wishlist"); a.put(p.id); saveArr("wishlist", a); recreate()
        }
        btn("📤 اشتراک‌گذاری لیست") {
            val ids = (0 until arr.length()).joinToString(",") { arr.getInt(it).toString() }
            val lines = (0 until arr.length()).mapNotNull { i -> products.firstOrNull { it.id == arr.getInt(i) } }
                .joinToString("\n") { "• ${it.name} — ${money(it.priceToman)}\n${it.url}" }
            val text = "🎁 لیست خرید من از آرامیس بیوتی:\n$lines\n\nکد لیست (برای وارد کردن در برنامه): ARAMIS-LIST:$ids"
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text)
            }, "اشتراک‌گذاری لیست"))
        }
        val importBox = input("کد لیست دریافتی رو اینجا بچسبون")
        btn("وارد کردن لیست") {
            val m = Regex("ARAMIS-LIST:([0-9,]+)").find(importBox.text.toString())
            if (m == null) { Toast.makeText(this, "کد لیست پیدا نشد", Toast.LENGTH_LONG).show(); return@btn }
            val a = JSONArray(); m.groupValues[1].split(",").forEach { it.toIntOrNull()?.let { id -> a.put(id) } }
            saveArr("wishlist", a); Toast.makeText(this, "لیست وارد شد ✅", Toast.LENGTH_SHORT).show(); recreate()
        }
        back()
    }

    // ---------- 5) wheel: existing LuckyWheelActivity (native, server draw) ----------

    // ---------- 6) Compare ----------
    private var compareResult: LinearLayout? = null
    private fun compareScreen() {
        compareA = null; compareB = null
        title("مقایسه دو محصول ⚖️")
        label("با هر دکمه، محصول همون طرف رو جستجو و انتخاب کن؛ مقایسه پایین صفحه نشون داده می‌شه.")
        // Two selection buttons side by side (RTL: first on the right)
        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; layoutDirection = View.LAYOUT_DIRECTION_RTL
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        root.addView(btnRow)
        val b1 = Button(this).apply {
            text = "انتخاب محصول اول"; textSize = 15f; setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD; background = rounded("#D6336C", 24)
            stateListAnimator = null; elevation = 0f
            layoutParams = LinearLayout.LayoutParams(0, dp(54), 1f).apply { setMargins(dp(4), dp(6), dp(4), dp(6)) }
            setOnClickListener { pickPopup(true) }
        }
        val b2 = Button(this).apply {
            text = "انتخاب محصول دوم"; textSize = 15f; setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD; background = rounded("#D6336C", 24)
            stateListAnimator = null; elevation = 0f
            layoutParams = LinearLayout.LayoutParams(0, dp(54), 1f).apply { setMargins(dp(4), dp(6), dp(4), dp(6)) }
            setOnClickListener { pickPopup(false) }
        }
        btnRow.addView(b1); btnRow.addView(b2)
        compareResult = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }.also { root.addView(it) }
        ghostBtn("پاک کردن انتخاب‌ها") { compareA = null; compareB = null; showCompare() }
        showCompare(); back()
    }
    private fun pickPopup(first: Boolean) {
        val other = if (first) compareB else compareA
        val which = if (first) "محصول اول" else "محصول دوم"
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(18), dp(14), dp(18), dp(10)); setBackgroundColor(Color.parseColor("#FDF6F0"))
        }
        box.addView(TextView(this).apply {
            text = "$which رو انتخاب کن"; textSize = 18f; typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#4A0819")); gravity = Gravity.RIGHT
        })
        box.addView(TextView(this).apply {
            text = if (other != null) "محصول دیگه: ${other.name}" else "اسم محصول رو جستجو کن"; textSize = 14f
            setTextColor(Color.parseColor("#666666")); gravity = Gravity.RIGHT; setPadding(0, dp(4), 0, dp(8))
        })
        val q = input("جستجوی $which", box)
        val results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(-1, dp(360)); addView(results)
        }
        var dialog: AlertDialog? = null
        btn("جستجو", box) {
            results.removeAllViews()
            val res = search(q.text.toString())
            if (res.isEmpty()) label("محصولی پیدا نشد.", parent = results)
            res.forEach { p ->
                productRow(p, "انتخاب", results) { picked ->
                    if (other != null && picked.id == other.id) {
                        Toast.makeText(this, "این همون محصول دیگه‌ست؛ یکی دیگه انتخاب کن.", Toast.LENGTH_LONG).show()
                    } else {
                        if (first) compareA = picked else compareB = picked
                        dialog?.dismiss(); showCompare()
                    }
                }
            }
        }
        box.addView(scroll)
        ghostBtn("بعداً", box) { dialog?.dismiss() }
        dialog = AlertDialog.Builder(this).setView(box).create()
        dialog.window?.setBackgroundDrawable(rounded("#FDF6F0", 28))
        dialog.show()
    }
    private fun specLines(p: Catalog.ShopProduct): List<Pair<String,String>> {
        val cat = when (p.category) {
            "base" -> "آرایش صورت"; "eyes" -> "چشم و مژه"; "lips" -> "لب"
            "care" -> "مراقبت پوست و مو"; "acc" -> "اکسسوری"; else -> ""
        }
        val out = mutableListOf<Pair<String,String>>()
        out.add("قیمت" to money(p.priceToman))
        out.add("موجودی" to if (p.inStock) "✅ موجود" else "ناموجود")
        if (cat.isNotEmpty()) out.add("دسته" to cat)
        // Name tokens are the only other catalog data; label honestly.
        val kw = p.keywords.filter { it.length > 2 }.take(6)
        if (kw.isNotEmpty()) out.add("ویژگی‌ها" to kw.joinToString("، "))
        out.add("کد محصول" to fa(p.id))
        return out
    }
    private fun compareColumn(p: Catalog.ShopProduct?, which: String): LinearLayout {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }
        if (p == null) {
            col.addView(TextView(this).apply {
                text = "$which\nهنوز انتخاب نشده"; gravity = Gravity.CENTER; textSize = 14f
                setTextColor(Color.parseColor("#888888")); setPadding(0, dp(30), 0, dp(30))
            }); return col
        }
        val img = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(104), dp(104))
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = rounded("#FFFFFF", 20, "#F3DEE6"); clipToOutline = true
            load(p.imageUrl)
        }
        col.addView(img)
        col.addView(TextView(this).apply {
            text = p.name; textSize = 14f; typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#222222")); gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(6))
        })
        // Features listed separately and neatly: label above, value below,
        // thin divider between rows, each keyword on its own line.
        for ((k, v) in specLines(p)) {
            col.addView(View(this).apply {
                setBackgroundColor(Color.parseColor("#F3DEE6"))
                layoutParams = LinearLayout.LayoutParams(-1, dp(1)).apply { setMargins(dp(6), dp(7), dp(6), dp(7)) }
            })
            col.addView(TextView(this).apply {
                text = k; textSize = 12f; gravity = Gravity.RIGHT
                setTextColor(Color.parseColor("#9A7B88")); typeface = Typeface.DEFAULT_BOLD
                layoutParams = LinearLayout.LayoutParams(-1, -2)
            })
            if (k == "ویژگی‌ها") {
                for (kw in v.split("، ")) col.addView(TextView(this).apply {
                    text = "• $kw"; textSize = 13f; gravity = Gravity.RIGHT
                    setTextColor(Color.parseColor("#444444")); setPadding(0, dp(2), 0, dp(2))
                    layoutParams = LinearLayout.LayoutParams(-1, -2)
                })
            } else col.addView(TextView(this).apply {
                text = v; textSize = 14f; gravity = Gravity.RIGHT
                setTextColor(Color.parseColor(if (k == "قیمت") "#D6336C" else "#333333"))
                if (k == "قیمت") typeface = Typeface.DEFAULT_BOLD
                setPadding(0, dp(2), 0, dp(2))
                layoutParams = LinearLayout.LayoutParams(-1, -2)
            })
        }
        val change = Button(this).apply {
            text = "تغییر"; textSize = 13f; setTextColor(Color.parseColor("#6E0B28"))
            typeface = Typeface.DEFAULT_BOLD; background = rounded("#FFFFFF", 20, "#E8C9D4")
            stateListAnimator = null; elevation = 0f
            layoutParams = LinearLayout.LayoutParams(-2, dp(42)).apply { setMargins(0, dp(8), 0, 0) }
            setPadding(dp(18), 0, dp(18), 0)
            setOnClickListener { pickPopup(which == "محصول اول") }
        }
        col.addView(change)
        val viewBtn = Button(this).apply {
            text = "مشاهده محصول"; textSize = 13f; setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD; background = rounded("#D6336C", 20)
            stateListAnimator = null; elevation = 0f
            layoutParams = LinearLayout.LayoutParams(-2, dp(42)).apply { setMargins(0, dp(6), 0, 0) }
            setPadding(dp(14), 0, dp(14), 0); setOnClickListener { openProduct(p) }
        }
        col.addView(viewBtn)
        return col
    }
    private fun showCompare() {
        val box = compareResult ?: return
        box.removeAllViews()
        val a = compareA; val b = compareB
        if (a == null && b == null) { label("هنوز محصولی انتخاب نشده.", parent = box); return }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; layoutDirection = View.LAYOUT_DIRECTION_RTL
            background = rounded("#FFFFFF", 24, "#F3DEE6")
            setPadding(dp(6), dp(10), dp(6), dp(10))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(8), 0, dp(8)) }
        }
        card.addView(compareColumn(a, "محصول اول"))
        // vertical divider in the middle
        card.addView(View(this).apply {
            setBackgroundColor(Color.parseColor("#E8C9D4"))
            layoutParams = LinearLayout.LayoutParams(dp(1), -1).apply { setMargins(dp(2), dp(8), dp(2), dp(8)) }
        })
        card.addView(compareColumn(b, "محصول دوم"))
        box.addView(card)
        if (a != null && b != null) {
            val diff = abs(a.priceToman - b.priceToman)
            label(if (diff == 0) "قیمت‌ها برابرن." else
                "اختلاف قیمت: ${money(diff)} — ارزان‌تر: ${if (a.priceToman < b.priceToman) a.name else b.name}", 16f, box)
        }
    }

    // ---------- 7) Voice search ----------
    private var voiceInput: EditText? = null
    private var voiceResults: LinearLayout? = null
    private var voiceStatus: TextView? = null
    private fun runVoiceSearch() {
        val box = voiceResults ?: return
        box.removeAllViews()
        val q = voiceInput?.text?.toString()?.trim().orEmpty()
        if (q.isEmpty()) { label("اول اسم محصول رو بگو یا تایپ کن.", parent = box); return }
        // Exact phrase first, then token overlap: spoken names often carry
        // extra words («کرم آبرسان فاربن رو می‌خوام») that a contains() misses.
        var res = search(q)
        if (res.isEmpty()) {
            val tokens = norm(q).split(Regex("\\s+")).filter { it.length > 2 }
            res = products.map { p -> p to tokens.count { t -> norm(p.name).contains(t) } }
                .filter { it.second > 0 }
                .sortedWith(compareByDescending<Pair<Catalog.ShopProduct, Int>> { it.second }
                    .thenByDescending { it.first.inStock })
                .map { it.first }.take(12)
        }
        if (res.isEmpty()) label("محصولی با «$q» پیدا نشد؛ اسمش رو کوتاه‌تر بگو یا تایپ کن.", parent = box)
        res.forEach { productRow(it, "مشاهده", box) { p -> openProduct(p) } }
    }
    private fun voiceScreen() {
        title("جستجوی صوتی 🎙️")
        label("اسم محصول رو بگو تا پیداش کنیم. اگه گوشی تشخیص گفتار فارسی نداشته باشه، با تایپ هم می‌تونی جستجو کنی.")
        // The search box lives here (not inside searchBox) so the recognizer
        // result can fill it and trigger the search automatically.
        voiceInput = input("اسم محصول")
        voiceStatus = label("")
        btn("🎙️ بگو") {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fa-IR")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "fa-IR")
                putExtra(RecognizerIntent.EXTRA_PROMPT, "اسم محصول رو بگو")
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            }
            try { @Suppress("DEPRECATION") startActivityForResult(intent, 43) }
            catch (_: Exception) {
                voiceStatus?.text = "تشخیص گفتار روی این گوشی در دسترس نیست؛ اسم محصول رو تایپ کن."
                Toast.makeText(this, "تشخیص گفتار روی این گوشی در دسترس نیست؛ تایپ کن.", Toast.LENGTH_LONG).show()
            }
        }
        btn("جستجو") { runVoiceSearch() }
        voiceResults = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }.also { root.addView(it) }
        back()
    }

    // ---------- 9) Weekly poll (local, honest) ----------
    private fun pollScreen() {
        title("نظرسنجی هفته 🗳️")
        val week = SimpleDateFormat("yyyy-ww", Locale.US).format(Date())
        val options = listOf("رژ قرمز ❤️", "رژ نود 🤎", "رژ صورتی 🌸", "برق لب ✨")
        label("این هفته کدوم رنگ رژ؟")
        label("امروز: ${jalali(System.currentTimeMillis(), withWeekday = true)}", 14f)
        val voted = prefs.getString("poll_voted_$week", null)
        options.forEach { opt ->
            val votes = prefs.getInt("poll_${week}_$opt", 0)
            btn(if (voted == opt) "✅ $opt — ${fa(votes)} رأی" else "$opt — ${fa(votes)} رأی") {
                if (voted == null) {
                    prefs.edit().putInt("poll_${week}_$opt", votes + 1)
                        .putString("poll_voted_$week", opt).apply(); recreate()
                } else Toast.makeText(this, "این هفته رأی دادی ✅", Toast.LENGTH_SHORT).show()
            }
        }
        label("نتیجه‌ها فعلاً روی همین گوشی شمرده می‌شن؛ نتیجه سراسری بعد از فعال شدن سرور نظرسنجی نمایش داده می‌شه.")
        back()
    }

    // ---------- 10) Offline catalog ----------
    private fun offlineScreen() {
        title("کاتالوگ آفلاین 📦")
        val cachedAt = prefs.getLong("offline_cached_at", 0)
        label(if (cachedAt == 0L) "هنوز کاتالوگی دانلود نشده." else
            "آخرین دانلود: ${jalali(cachedAt, withTime = true, withWeekday = true)} — قیمت‌ها مال همون زمانن.")
        btn("⬇️ دانلود/به‌روزرسانی کاتالوگ") {
            Toast.makeText(this, "در حال دانلود…", Toast.LENGTH_SHORT).show()
            thread {
                val fresh = RemoteCatalog.fetch(this)
                runOnUiThread {
                    if (fresh != null) {
                        products = Catalog.merge(fresh)
                        prefs.edit().putLong("offline_cached_at", System.currentTimeMillis()).apply()
                        Toast.makeText(this, "کاتالوگ ذخیره شد ✅ (${fa(fresh.size)} محصول)", Toast.LENGTH_LONG).show()
                        recreate()
                    } else Toast.makeText(this, "دانلود نشد؛ اینترنت رو چک کن.", Toast.LENGTH_LONG).show()
                }
            }
        }
        label("بدون اینترنت هم اینجا جستجو کن:", 16f)
        searchBox("جستجو در کاتالوگ ذخیره‌شده", false, "مشاهده") { openProduct(it) }
        label("موجودهای کاتالوگ:", 16f)
        products.filter { it.inStock }.take(20).forEach { productRow(it) }
        back()
    }

    @Deprecated("activity result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        // Voice errors must surface, never fail silently: some recognizers
        // return RESULT_CANCELED or no extras when nothing was heard.
        if (requestCode == 43 && resultCode != Activity.RESULT_OK) {
            voiceStatus?.text = "چیزی شنیده نشد؛ دوباره «بگو» رو بزن و اسم محصول رو واضح بگو، یا تایپش کن."
            return
        }
        if (resultCode != Activity.RESULT_OK || data == null) return
        when (requestCode) {
            41 -> (data.extras?.get("data") as? Bitmap)?.let { analyzeUndertone(it) }
            42 -> data.data?.let { uri: Uri ->
                try {
                    @Suppress("DEPRECATION") val bmp = MediaStore.Images.Media.getBitmap(contentResolver, uri)
                    analyzeUndertone(Bitmap.createScaledBitmap(bmp, 200, 200, true))
                } catch (_: Exception) { label("عکس خوانده نشد.") }
            }
            43 -> {
                // Standard extra, plus the key some OEM recognizers use.
                val candidates = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                    ?: data.getStringArrayListExtra("results_recognition")
                    ?: data.getStringArrayListExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS)
                val text = candidates?.firstOrNull { it.isNotBlank() }?.trim()
                if (text.isNullOrBlank()) {
                    voiceStatus?.text = "چیزی شنیده نشد؛ دوباره «بگو» رو بزن و اسم محصول رو واضح بگو، یا تایپش کن."
                    return
                }
                // Fill the search box and search right away — the reported bug
                // was the spoken name never reaching the box.
                voiceInput?.setText(text)
                voiceInput?.setSelection(text.length)
                voiceStatus?.text = "شنیدم: «$text»"
                runVoiceSearch()
            }
        }
    }
}

/** Alarms for routine slots + expiry reminders. Inexact, no exact-alarm permission. */
class FeatureAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            val prefs = context.getSharedPreferences("aramis_new_features", Context.MODE_PRIVATE)
            for (slot in listOf("morning", "night")) {
                val t = prefs.getInt("routine_time_$slot", -1)
                if (t >= 0) scheduleDaily(context, slot, t / 60, t % 60)
            }
            return
        }
        val title = intent.getStringExtra("title") ?: "آرامیس بیوتی 🌸"
        val body = intent.getStringExtra("body") ?: ""
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "یادآوری‌های آرامیس", NotificationManager.IMPORTANCE_DEFAULT))
        }
        val open = PendingIntent.getActivity(context, 0,
            Intent(context, NewFeaturesActivity::class.java).putExtra("mode", intent.getStringExtra("mode") ?: "routine"),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        nm.notify((System.currentTimeMillis() % 100000).toInt(),
            NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification).setContentTitle(title)
                .setContentText(body).setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setAutoCancel(true).setContentIntent(open).build())
    }
    companion object {
        private const val CHANNEL = "aramis_features"
        fun scheduleDaily(context: Context, slot: String, hour: Int, minute: Int) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val intent = Intent(context, FeatureAlarmReceiver::class.java).apply {
                action = "ir.aramisbeauty.app.FEATURE_REMIND_$slot"
                putExtra("title", if (slot == "morning") "وقت روتین صبحه ☀️" else "وقت روتین شبه 🌙")
                putExtra("body", "روتینت رو انجام بده و تیکش رو بزن 🌸")
                putExtra("mode", "routine")
            }
            val pi = PendingIntent.getBroadcast(context, if (slot == "morning") 9101 else 9102, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val first = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, minute); set(Calendar.SECOND, 0)
                if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
            }
            am.setInexactRepeating(AlarmManager.RTC_WAKEUP, first.timeInMillis, AlarmManager.INTERVAL_DAY, pi)
        }
        fun scheduleOnce(context: Context, id: Int, atMillis: Long, title: String, body: String) {
            if (atMillis <= System.currentTimeMillis()) return
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val intent = Intent(context, FeatureAlarmReceiver::class.java).apply {
                action = "ir.aramisbeauty.app.FEATURE_EXPIRY_$id"
                putExtra("title", title); putExtra("body", body); putExtra("mode", "expiry")
            }
            val pi = PendingIntent.getBroadcast(context, 9200 + (id % 500), intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            am.set(AlarmManager.RTC_WAKEUP, atMillis, pi)
        }
    }
}
