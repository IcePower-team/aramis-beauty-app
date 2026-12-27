package ir.aramisbeauty.app

import android.app.Activity
import android.app.AlarmManager
import android.app.DatePickerDialog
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
 * compare, voice search, loyalty, weekly poll (local), offline catalog.
 * All data on-device except catalog/loyalty config downloads. */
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
            "loyalty" -> loyaltyScreen(); "poll" -> pollScreen()
            "offline" -> offlineScreen(); else -> routineScreen()
        }
    }

    // ---------- UI helpers ----------
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun fa(s: Any): String = s.toString().map { if (it in '0'..'9') "۰۱۲۳۴۵۶۷۸۹"[it - '0'] else it }.joinToString("")
    private fun money(v: Int) = fa(String.format(Locale.US, "%,d", v).replace(',', '٬')) + " تومان"
    private fun title(t: String) = TextView(this).apply {
        text = t; textSize = 22f; setTextColor(Color.parseColor("#4A0819"))
        typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.RIGHT
        setPadding(0, dp(6), 0, dp(10))
    }.also { root.addView(it) }
    private fun label(t: String, size: Float = 15f) = TextView(this).apply {
        text = t; textSize = size; setTextColor(Color.parseColor("#333333")); gravity = Gravity.RIGHT
        setPadding(0, dp(6), 0, dp(6))
    }.also { root.addView(it) }
    private fun btn(t: String, click: () -> Unit) = Button(this).apply {
        text = t; textSize = 15f; setTextColor(Color.WHITE)
        setBackgroundColor(Color.parseColor("#D6336C"))
        layoutParams = LinearLayout.LayoutParams(-1, dp(50)).apply { setMargins(0, dp(6), 0, dp(6)) }
        setOnClickListener { click() }
    }.also { root.addView(it) }
    private fun input(hint: String) = EditText(this).apply {
        this.hint = hint; textSize = 15f; gravity = Gravity.RIGHT
        setTextColor(Color.parseColor("#222222")); setHintTextColor(Color.parseColor("#888888"))
        layoutParams = LinearLayout.LayoutParams(-1, dp(52))
    }.also { root.addView(it) }
    private fun back() = btn("بازگشت") { finish() }
    private fun norm(s: String) = s.replace('ي', 'ی').replace('ك', 'ک').replace("\u200c", " ").lowercase()
    private fun search(q: String, inStockOnly: Boolean = false): List<Catalog.ShopProduct> {
        val nq = norm(q).trim(); if (nq.isEmpty()) return emptyList()
        return products.filter { (!inStockOnly || it.inStock) && norm(it.name).contains(nq) }
            .sortedByDescending { it.inStock }.take(12)
    }
    private fun productRow(p: Catalog.ShopProduct, actionLabel: String? = null, action: ((Catalog.ShopProduct) -> Unit)? = null) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8)); setBackgroundColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(4), 0, dp(4)) }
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
            text = actionLabel; setOnClickListener { action(p) }
        })
        row.setOnClickListener { openProduct(p) }
        root.addView(row)
    }
    private fun openProduct(p: Catalog.ShopProduct) {
        startActivity(Intent(this, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW; data = Uri.parse(p.url)
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        })
    }
    private fun searchBox(hint: String, inStockOnly: Boolean = false, actionLabel: String, action: (Catalog.ShopProduct) -> Unit) {
        val q = input(hint); val holderStart = root.childCount
        btn("جستجو") {
            while (root.childCount > holderStart + 1) root.removeViewAt(root.childCount - 1)
            val res = search(q.text.toString(), inStockOnly)
            if (res.isEmpty()) label("محصولی پیدا نشد.")
            res.forEach { productRow(it, actionLabel, action) }
        }
    }
    private fun jsonArr(key: String): JSONArray = try { JSONArray(prefs.getString(key, "[]")) } catch (_: Exception) { JSONArray() }
    private fun saveArr(key: String, arr: JSONArray) = prefs.edit().putString(key, arr.toString()).apply()

    // ---------- 1) Routine calendar ----------
    private fun routineScreen() {
        title("تقویم روتین پوستی 🌸")
        label("روتین صبح و شب رو از محصول‌های واقعی فروشگاه بچین، هر روز تیک بزن و یادآوری بگیر.")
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
            sb.append(if (any) "✅ " else "⬜ ")
        }
        label(sb.toString(), 18f); back()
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
            label("• ${p?.name ?: o.optString("name")} — ${if (days >= 0) fa(days) + " روز مانده" else "تمام شده"}")
            if (p != null && days <= 14) productRow(p, "خرید دوباره") { openProduct(it) }
        }
        searchBox("جستجوی محصول خریداری‌شده", false, "انتخاب") { p ->
            expiryPick = p; label("انتخاب شد: ${p.name} — حالا تاریخ پایان رو انتخاب کن.")
            btn("انتخاب تاریخ پایان") {
                val c = Calendar.getInstance()
                DatePickerDialog(this, { _, y, m, d ->
                    val end = Calendar.getInstance().apply { set(y, m, d, 10, 0, 0) }.timeInMillis
                    val a = jsonArr("expiry")
                    a.put(JSONObject().put("id", p.id).put("name", p.name).put("end", end))
                    saveArr("expiry", a)
                    FeatureAlarmReceiver.scheduleOnce(this, p.id, end - 7L * 86400000,
                        "محصولت داره تموم می‌شه 🌸", "${p.name} تا ۷ روز دیگه تموم می‌شه؛ برای خرید دوباره آماده‌ای؟")
                    Toast.makeText(this, "ثبت شد ✅", Toast.LENGTH_SHORT).show(); recreate()
                }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).show()
            }
        }
        back()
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
    private fun compareScreen() {
        title("مقایسه دو محصول ⚖️")
        label("دو محصول رو انتخاب کن تا قیمت و موجودی‌شون کنار هم دیده بشه.")
        searchBox("محصول اول", false, "انتخاب اول") { compareA = it; showCompare() }
        searchBox("محصول دوم", false, "انتخاب دوم") { compareB = it; showCompare() }
        back()
    }
    private fun showCompare() {
        val a = compareA; val b = compareB
        label("اول: ${a?.name ?: "—"}"); label("دوم: ${b?.name ?: "—"}")
        if (a != null && b != null) {
            label("💰 ${a.name}: ${money(a.priceToman)} (${if (a.inStock) "موجود" else "ناموجود"})")
            label("💰 ${b.name}: ${money(b.priceToman)} (${if (b.inStock) "موجود" else "ناموجود"})")
            val diff = abs(a.priceToman - b.priceToman)
            label(if (diff == 0) "قیمت‌ها برابرن." else "اختلاف قیمت: ${money(diff)} — ارزان‌تر: ${if (a.priceToman < b.priceToman) a.name else b.name}", 16f)
            productRow(a); productRow(b)
        }
    }

    // ---------- 7) Voice search ----------
    private fun voiceScreen() {
        title("جستجوی صوتی 🎙️")
        label("اسم محصول رو بگو تا پیداش کنیم. اگه گوشی تشخیص گفتار فارسی نداشته باشه، با تایپ هم می‌تونی جستجو کنی.")
        btn("🎙️ بگو") {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fa-IR")
                putExtra(RecognizerIntent.EXTRA_PROMPT, "اسم محصول رو بگو")
            }
            try { @Suppress("DEPRECATION") startActivityForResult(intent, 43) }
            catch (_: Exception) { Toast.makeText(this, "تشخیص گفتار روی این گوشی در دسترس نیست؛ تایپ کن.", Toast.LENGTH_LONG).show() }
        }
        searchBox("یا اسم محصول رو تایپ کن", false, "مشاهده") { openProduct(it) }
        back()
    }

    // ---------- 8) Loyalty ----------
    private fun loyaltyScreen() {
        title("کارت وفاداری 💎")
        val count = prefs.getInt("loyalty_count", 0)
        val goal = 5
        label("خریدهای ثبت‌شده: ${fa(count)} از ${fa(goal)}", 18f)
        label("⬛".repeat(minOf(count, goal)) + "⬜".repeat(maxOf(0, goal - count)), 20f)
        val codeBox = label("در حال بررسی کد تخفیف…")
        thread {
            var code = ""
            try {
                val conn = URL("https://raw.githubusercontent.com/IcePower-team/aramis-beauty-app/main/loyalty.json")
                    .openConnection() as HttpURLConnection
                conn.connectTimeout = 8000; conn.readTimeout = 8000
                if (conn.responseCode == 200) code = JSONObject(conn.inputStream.bufferedReader().readText()).optString("code")
            } catch (_: Exception) { }
            runOnUiThread {
                codeBox.text = when {
                    count < goal -> "با ${fa(goal - count)} خرید دیگه کارتت کامل می‌شه."
                    code.isNotBlank() -> "🎉 کارتت کامل شد! کد تخفیف تو: $code"
                    else -> "🎉 کارتت کامل شد! کد تخفیف وفاداری به‌زودی فعال می‌شه؛ از فروشگاه بپرس."
                }
            }
        }
        btn("ثبت خرید جدید") {
            prefs.edit().putInt("loyalty_count", count + 1).apply(); recreate()
        }
        label("خرید رو بعد از هر سفارش اینجا ثبت کن؛ شمارش روی خود گوشی ذخیره می‌شه.")
        back()
    }

    // ---------- 9) Weekly poll (local, honest) ----------
    private fun pollScreen() {
        title("نظرسنجی هفته 🗳️")
        val week = SimpleDateFormat("yyyy-ww", Locale.US).format(Date())
        val options = listOf("رژ قرمز ❤️", "رژ نود 🤎", "رژ صورتی 🌸", "برق لب ✨")
        label("این هفته کدوم رنگ رژ؟")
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
            "آخرین دانلود: ${fa(SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US).format(Date(cachedAt)))} — قیمت‌ها مال همون زمانن.")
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
                val text = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
                if (text.isNullOrBlank()) { label("چیزی شنیده نشد؛ دوباره بگو."); return }
                label("شنیدم: «$text»", 17f)
                val res = search(text)
                if (res.isEmpty()) label("محصولی با این اسم پیدا نشد.")
                res.forEach { productRow(it) }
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
