package ir.aramisbeauty.app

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
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatButton
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.WindowCompat
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * v1.6.13: "راهنمای انتخاب لنز" — helps the user pick a Dahab lens shade.
 * Two questions (natural eye color, desired mood) suggest one of the
 * shop's 5 Dahab lenses (ids 9-13, all 892,500 T); tapping a swatch in
 * "همه‌ی رنگ‌ها" shows that shade instead. Names and prices come from
 * the catalog instantly; a background live check refreshes price/stock,
 * exactly like the deals/recent screens. Tapping the result card (or
 * its "مشاهده" button) opens the product page in the main WebView —
 * even when out of stock, so the user can reach the "خبرم کن" bell.
 */
class LensGuideActivity : AppCompatActivity() {

    private enum class Eye { BROWN, HAZEL, GREEN, BLUE, BLACK }
    private enum class Mood { NATURAL, PARTY, BOLD }

    private data class LensShade(
        val productId: Int,
        val shortName: String,
        val swatchHex: String,
        val blurb: String
    )

    // Display order is the mockup's right-to-left shade row.
    private val shades = listOf(
        LensShade(9, "لومیر گری", "#9AA0A6", "طوسی دودی، خاص و چشمگیر"),
        LensShade(11, "هند", "#7A6F4D", "عسلی-سبز طبیعی"),
        LensShade(12, "تیفانی بلو", "#5EC8C0", "آبی فیروزه‌ای خاص"),
        LensShade(10, "اسکای", "#A8C8E0", "آبی روشن و لطیف"),
        LensShade(13, "کاراملی", "#B07A3F", "طبیعی، گرم و مناسب استفاده‌ی روزانه")
    )

    private val eyeOptions = listOf(
        Eye.BROWN to "قهوه‌ای",
        Eye.HAZEL to "عسلی",
        Eye.GREEN to "سبز",
        Eye.BLUE to "آبی",
        Eye.BLACK to "مشکی"
    )
    private val moodOptions = listOf(
        Mood.NATURAL to "طبیعی و روزانه",
        Mood.PARTY to "خاص و مجلسی",
        Mood.BOLD to "روشن و چشمگیر"
    )

    /** Mood first, eye color second: natural looks stay warm (caramel /
     * hazel), party looks go grey/aqua, bold looks go lightest (sky /
     * tiffany blue). */
    private fun suggest(eye: Eye, mood: Mood): LensShade {
        val id = when (mood) {
            Mood.NATURAL -> when (eye) {
                Eye.BROWN, Eye.BLACK -> 13
                Eye.HAZEL, Eye.GREEN -> 11
                Eye.BLUE -> 9
            }
            Mood.PARTY -> when (eye) {
                Eye.BROWN, Eye.BLACK -> 9
                else -> 12
            }
            Mood.BOLD -> when (eye) {
                Eye.BROWN -> 12
                else -> 10
            }
        }
        return shades.first { it.productId == id }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var quizFont: Typeface? = null
    private var quizFontBold: Typeface? = null

    private lateinit var content: LinearLayout
    private lateinit var resultHolder: LinearLayout
    private lateinit var resultLabel: TextView
    private lateinit var shadesRow: LinearLayout

    private var selectedEye: Eye = Eye.BROWN
    private var selectedMood: Mood = Mood.NATURAL
    /** Set when the user taps a swatch directly; cleared by any chip tap. */
    private var manualShade: LensShade? = null

    private var byId: Map<Int, Catalog.ShopProduct> = emptyMap()
    private var liveById: Map<Int, LiveCheck.LiveInfo> = emptyMap()

    private var eyeChips: List<AppCompatButton> = emptyList()
    private var moodChips: List<AppCompatButton> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_lens_guide)
        supportActionBar?.hide()
        // Light Telegram-style glass screen, like the quiz/advisor/deals.
        window.statusBarColor = Color.parseColor("#FDF6F0")
        WindowCompat.getInsetsController(window, window.decorView)
            .isAppearanceLightStatusBars = true
        quizFont = ResourcesCompat.getFont(this, R.font.vazirmatn)
        quizFontBold = ResourcesCompat.getFont(this, R.font.vazirmatn_bold)

        content = findViewById(R.id.lens_content)
        findViewById<View>(R.id.lens_close).setOnClickListener { finish() }

        byId = resolveProducts(shades.map { it.productId })

        val (eyeCard, eyeChipList) = makeQuestionCard("رنگ چشم طبیعیت چیه؟", eyeOptions.map { it.second }) { index ->
            selectedEye = eyeOptions[index].first
            manualShade = null
            refreshChips()
            renderResult()
        }
        eyeChips = eyeChipList
        content.addView(eyeCard)
        val (moodCard, moodChipList) = makeQuestionCard("چه حال‌وهوایی می‌خوای؟", moodOptions.map { it.second }) { index ->
            selectedMood = moodOptions[index].first
            manualShade = null
            refreshChips()
            renderResult()
        }
        moodChips = moodChipList
        content.addView(moodCard)

        resultLabel = TextView(this).apply {
            setTextColor(ContextCompat.getColor(this@LensGuideActivity, R.color.deals_pink))
            textSize = 13f
            typeface = quizFontBold
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(16)
                bottomMargin = dp(8)
            }
        }
        content.addView(resultLabel)
        resultHolder = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        content.addView(resultHolder)
        content.addView(makeShadesCard())

        refreshChips()
        renderResult()
        Thread { liveCheck() }.start()
    }

    private fun resolveProducts(ids: List<Int>): Map<Int, Catalog.ShopProduct> {
        var list: List<Catalog.ShopProduct> = Catalog.products
        RemoteCatalog.loadCached(this)?.let { list = Catalog.merge(it) }
        return list.associateBy { it.id }.filterKeys { it in ids }
    }

    private fun liveCheck() {
        val pool = Executors.newFixedThreadPool(4)
        try {
            val futures = shades.map { s ->
                s.productId to pool.submit<LiveCheck.LiveInfo?> { LiveCheck.fetch(s.productId) }
            }
            val live = futures.mapNotNull { (id, future) ->
                val info = try {
                    future.get(8, TimeUnit.SECONDS)
                } catch (e: Exception) {
                    null
                }
                if (info == null) null else id to info
            }.toMap()
            handler.post {
                liveById = live
                renderResult()
            }
        } finally {
            pool.shutdown()
        }
    }

    private fun currentShade(): LensShade =
        manualShade ?: suggest(selectedEye, selectedMood)

    private fun refreshChips() {
        eyeChips.forEachIndexed { i, chip ->
            styleChip(chip, eyeOptions[i].first == selectedEye)
        }
        moodChips.forEachIndexed { i, chip ->
            styleChip(chip, moodOptions[i].first == selectedMood)
        }
        shadesRow.let { row ->
            for (i in 0 until row.childCount) {
                val column = row.getChildAt(i) as LinearLayout
                val swatch = column.getChildAt(0)
                val shade = shades[i]
                val selected = currentShade().productId == shade.productId
                swatch.background = swatchDrawable(shade.swatchHex, selected)
            }
        }
    }

    private fun styleChip(chip: AppCompatButton, selected: Boolean) {
        chip.background = ContextCompat.getDrawable(
            this,
            if (selected) R.drawable.lens_chip_selected
            else R.drawable.quiz_option_default
        )
        chip.setTextColor(
            if (selected) Color.WHITE
            else ContextCompat.getColor(this, R.color.burgundy_dark)
        )
    }

    private fun makeQuestionCard(
        title: String,
        options: List<String>,
        onPick: (Int) -> Unit
    ): Pair<LinearLayout, List<AppCompatButton>> {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(
                this@LensGuideActivity, R.drawable.quiz_card_bg
            )
            setPadding(dp(16), dp(16), dp(16), dp(16))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        val titleView = TextView(this).apply {
            text = title
            setTextColor(ContextCompat.getColor(this@LensGuideActivity, R.color.burgundy_dark))
            textSize = 15f
            typeface = quizFontBold
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        card.addView(titleView)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val chips = options.mapIndexed { index, label ->
            AppCompatButton(this).apply {
                text = label
                textSize = 12.5f
                typeface = quizFontBold
                isAllCaps = false
                setPadding(0, 0, 0, 0)
                layoutParams = LinearLayout.LayoutParams(
                    0, dp(44), 1f
                ).apply {
                    marginStart = dp(3)
                    marginEnd = dp(3)
                }
                setOnClickListener { onPick(index) }
            }
        }
        chips.forEach { row.addView(it) }
        card.addView(row)
        return card to chips
    }

    private fun makeShadesCard(): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(
                this@LensGuideActivity, R.drawable.quiz_card_bg
            )
            setPadding(dp(16), dp(16), dp(16), dp(16))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(16) }
        }
        val titleView = TextView(this).apply {
            text = "همه‌ی رنگ‌ها"
            setTextColor(ContextCompat.getColor(this@LensGuideActivity, R.color.burgundy_dark))
            textSize = 15f
            typeface = quizFontBold
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        card.addView(titleView)
        shadesRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        shades.forEach { shade ->
            val column = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
                )
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    manualShade = shade
                    refreshChips()
                    renderResult()
                }
            }
            val swatch = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
                background = swatchDrawable(shade.swatchHex, false)
            }
            val label = TextView(this).apply {
                text = shade.shortName
                setTextColor(ContextCompat.getColor(this@LensGuideActivity, R.color.burgundy_dark))
                textSize = 12f
                typeface = quizFont
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(6) }
            }
            column.addView(swatch)
            column.addView(label)
            shadesRow.addView(column)
        }
        card.addView(shadesRow)
        return card
    }

    private fun swatchDrawable(hex: String, selected: Boolean): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor(hex))
            setStroke(
                dp(if (selected) 3 else 2),
                if (selected) ContextCompat.getColor(
                    this@LensGuideActivity, R.color.deals_pink
                ) else Color.WHITE
            )
        }

    private fun renderResult() {
        val shade = currentShade()
        resultLabel.text =
            if (manualShade == null) "پیشنهاد ما برای تو" else "انتخاب تو"
        resultHolder.removeAllViews()
        val product = byId[shade.productId] ?: Catalog.ShopProduct(
            shade.productId, "لنز ${shade.shortName} دهب", 892500, "",
            "eyes", emptySet(), emptySet()
        )
        val live = liveById[shade.productId]
        val displayName = live?.name ?: product.name
        val displayPrice = live?.priceToman ?: product.priceToman
        val inStock = live?.inStock

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ContextCompat.getDrawable(
                this@LensGuideActivity, R.drawable.quiz_card_bg
            )
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            isClickable = true
            isFocusable = true
            // The whole card opens the product — even an out-of-stock
            // one, so the user can reach the "خبرم کن" bell there.
            setOnClickListener { openProduct(product.url) }
        }
        val swatch = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(84), dp(84))
            background = swatchDrawable(shade.swatchHex, false)
        }
        val middle = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
            ).apply { marginStart = dp(12) }
        }
        val name = TextView(this).apply {
            text = displayName
            setTextColor(ContextCompat.getColor(this@LensGuideActivity, R.color.burgundy_dark))
            textSize = 14f
            typeface = quizFontBold
            maxLines = 2
        }
        val blurb = TextView(this).apply {
            text = shade.blurb
            setTextColor(ContextCompat.getColor(this@LensGuideActivity, R.color.gray_text))
            textSize = 12f
            typeface = quizFont
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(2) }
        }
        val price = TextView(this).apply {
            text = formatPrice(displayPrice)
            setTextColor(ContextCompat.getColor(this@LensGuideActivity, R.color.gold))
            textSize = 14f
            typeface = quizFontBold
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        }
        middle.addView(name)
        middle.addView(blurb)
        middle.addView(price)
        if (inStock == false) {
            val badge = TextView(this).apply {
                text = "ناموجود"
                setTextColor(Color.parseColor("#C62828"))
                textSize = 12f
                typeface = quizFont
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(4) }
            }
            middle.addView(badge)
        }
        card.addView(swatch)
        card.addView(middle)
        if (inStock != false) {
            val viewButton = AppCompatButton(this).apply {
                text = "مشاهده"
                background = ContextCompat.getDrawable(
                    this@LensGuideActivity, R.drawable.quiz_button_outline
                )
                backgroundTintList = null
                setTextColor(ContextCompat.getColor(this@LensGuideActivity, R.color.gold))
                textSize = 13f
                typeface = quizFontBold
                setPadding(dp(16), 0, dp(16), 0)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, dp(40)
                ).apply { marginStart = dp(8) }
                setOnClickListener { openProduct(product.url) }
            }
            card.addView(viewButton)
        }
        resultHolder.addView(card)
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

    private fun formatPrice(toman: Int): String {
        val grouped = String.format(Locale.US, "%,d", toman)
        val fa = grouped.map { c ->
            if (c in '0'..'9') "۰۱۲۳۴۵۶۷۸۹"[c - '0'] else c
        }.joinToString("")
        return "$fa تومان"
    }
}
