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
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatButton
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.WindowCompat
import coil.load
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * v1.6.36: "راهنمای رنگ رژ" — helps the user pick a lipstick shade.
 * Mirrors the lens guide (LensGuideActivity): two questions (skin
 * tone, occasion) suggest one of the shop's 6 in-stock lipsticks;
 * tapping a row in "همه‌ی رژها" shows that lipstick instead. Names
 * and prices come from the catalog instantly; a background live check
 * refreshes price/stock, exactly like the lens guide and the
 * deals/recent screens. Tapping the result card (or its "مشاهده و
 * خرید" button) opens the product page in the main WebView — even
 * when out of stock, so the user can reach the "خبرم کن" bell.
 *
 * Mapping (approved by Mahdi 2026-12-10): رسمی → لنکاور for any skin
 * tone; otherwise روشن+روزانه → روغنی سحر آمیز, روشن+مهمونی → خیس
 * کره‌ای, گندمی+روزانه → جامد دروهو, گندمی+مهمونی → مایع تاتو,
 * سبزه+روزانه → پیلاف لب, سبزه+مهمونی → جامد لنکاور.
 *
 * Built to the approved mockup (lipstick-guide-mockup.webp): the
 * result card shows the product photo on top, name, live price with
 * a green "موجود" badge, and the full-width pink "مشاهده و خرید"
 * button; "همه‌ی رژها" is a tappable row that expands the full list.
 */
class LipstickGuideActivity : AppCompatActivity() {

    private enum class Skin { LIGHT, WHEAT, DARK }
    private enum class Occasion { DAILY, PARTY, FORMAL }

    private data class Lipstick(
        val productId: Int,
        val fallbackName: String,
        val fallbackPriceToman: Int,
        val fallbackImageUrl: String,
        val blurb: String
    )

    // Display order is the mockup's "همه‌ی رژها" list order.
    private val lipsticks = listOf(
        Lipstick(
            498, "رژ لب روغنی سحر آمیز جی‌ان‌وی", 180000,
            "https://aramis-beauty.ir/shop/pic/product/aramis-beauty/498.webp",
            "ملایم و طبیعی، برای استفاده‌ی روزانه"
        ),
        Lipstick(
            483, "رژ خیس کره‌ای GAGK", 345000,
            "https://aramis-beauty.ir/shop/pic/product/aramis-beauty/483.webp",
            "براق و شاداب، حس تازگی روی لب"
        ),
        Lipstick(
            375, "رژلب جامد دروهو Drohoo", 304000,
            "https://aramis-beauty.ir/shop/pic/product/aramis-beauty/375.jpg",
            "رنگ کلاسیک، پوشش یکدست"
        ),
        Lipstick(
            112, "رژلب مایع تاتو", 372000,
            "https://aramis-beauty.ir/shop/pic/product/aramis-beauty/112.jpg",
            "ماندگاری بالا، رنگ جسورانه"
        ),
        Lipstick(
            496, "پیلاف لب اولیبولا (رژلب استخری)", 485000,
            "https://aramis-beauty.ir/shop/pic/product/aramis-beauty/496.webp",
            "مات و مخملی، خاص و متفاوت"
        ),
        Lipstick(
            465, "رژ لب جامد لنکاور", 1550000,
            "https://aramis-beauty.ir/shop/pic/product/aramis-beauty/465.webp",
            "لوکس و اشرافی، برای مهمونی و رسمی"
        )
    )

    private val skinOptions = listOf(
        Skin.LIGHT to "روشن",
        Skin.WHEAT to "گندمی",
        Skin.DARK to "سبزه"
    )
    private val occasionOptions = listOf(
        Occasion.DAILY to "روزانه",
        Occasion.PARTY to "مهمونی",
        Occasion.FORMAL to "رسمی"
    )

    /** رسمی → لنکاور for any skin tone; otherwise the approved table. */
    private fun suggest(skin: Skin, occasion: Occasion): Lipstick {
        val id = when (occasion) {
            Occasion.FORMAL -> 465
            Occasion.DAILY -> when (skin) {
                Skin.LIGHT -> 498
                Skin.WHEAT -> 375
                Skin.DARK -> 496
            }
            Occasion.PARTY -> when (skin) {
                Skin.LIGHT -> 483
                Skin.WHEAT -> 112
                Skin.DARK -> 465
            }
        }
        return lipsticks.first { it.productId == id }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var quizFont: Typeface? = null
    private var quizFontBold: Typeface? = null

    private lateinit var content: LinearLayout
    private lateinit var resultHolder: LinearLayout
    private lateinit var allListHolder: LinearLayout
    private lateinit var allChevron: TextView

    private var selectedSkin: Skin = Skin.WHEAT
    private var selectedOccasion: Occasion = Occasion.PARTY
    /** Set when the user taps a row in "همه‌ی رژها"; cleared by any chip tap. */
    private var manualLipstick: Lipstick? = null
    private var allListExpanded: Boolean = false

    private var byId: Map<Int, Catalog.ShopProduct> = emptyMap()
    private var liveById: Map<Int, LiveCheck.LiveInfo> = emptyMap()

    private var skinChips: List<AppCompatButton> = emptyList()
    private var occasionChips: List<AppCompatButton> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_lipstick_guide)
        supportActionBar?.hide()
        // Light Telegram-style glass screen, like the lens guide.
        window.statusBarColor = Color.parseColor("#FDF6F0")
        WindowCompat.getInsetsController(window, window.decorView)
            .isAppearanceLightStatusBars = true
        quizFont = ResourcesCompat.getFont(this, R.font.vazirmatn)
        quizFontBold = ResourcesCompat.getFont(this, R.font.vazirmatn_bold)

        content = findViewById(R.id.lipstick_content)
        findViewById<View>(R.id.lipstick_close).setOnClickListener { finish() }

        byId = resolveProducts(lipsticks.map { it.productId })

        val (skinCard, skinChipList) = makeQuestionCard(
            "رنگ پوستت چیه؟", skinOptions.map { it.second }, 14f
        ) { index ->
            selectedSkin = skinOptions[index].first
            manualLipstick = null
            refreshChips()
            renderResult()
            renderAllList()
        }
        skinChips = skinChipList
        content.addView(skinCard)

        // The mockup's second card holds the occasion question, the
        // result card and the "همه‌ی رژها" section together.
        val (occasionCard, occasionChipList) = makeOccasionCard(
            "برای چه موقعیتی؟", occasionOptions.map { it.second }, 12.5f
        ) { index ->
            selectedOccasion = occasionOptions[index].first
            manualLipstick = null
            refreshChips()
            renderResult()
            renderAllList()
        }
        occasionChips = occasionChipList
        content.addView(occasionCard)

        refreshChips()
        renderResult()
        renderAllList()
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
            val futures = lipsticks.map { s ->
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
                renderAllList()
            }
        } finally {
            pool.shutdown()
        }
    }

    private fun currentLipstick(): Lipstick =
        manualLipstick ?: suggest(selectedSkin, selectedOccasion)

    private fun refreshChips() {
        skinChips.forEachIndexed { i, chip ->
            styleChip(chip, skinOptions[i].first == selectedSkin)
        }
        occasionChips.forEachIndexed { i, chip ->
            styleChip(chip, occasionOptions[i].first == selectedOccasion)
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

    /** One glass question card: centered bold title + a row of chips. */
    private fun makeQuestionCard(
        title: String,
        options: List<String>,
        chipTextSize: Float,
        onPick: (Int) -> Unit
    ): Pair<LinearLayout, List<AppCompatButton>> {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(
                this@LipstickGuideActivity, R.drawable.lens_card_bg
            )
            elevation = dp(3).toFloat()
            setPadding(dp(14), dp(16), dp(14), dp(16))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        card.addView(questionTitle(title))
        val (row, chips) = chipRow(options, chipTextSize, onPick)
        card.addView(row)
        return card to chips
    }

    /**
     * The mockup's big second card: the occasion question on top, then
     * the pink-bordered result card, then the "همه‌ی رژها" section.
     * Builds resultHolder and allListHolder as well.
     */
    private fun makeOccasionCard(
        title: String,
        options: List<String>,
        chipTextSize: Float,
        onPick: (Int) -> Unit
    ): Pair<LinearLayout, List<AppCompatButton>> {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(
                this@LipstickGuideActivity, R.drawable.lens_card_bg
            )
            elevation = dp(3).toFloat()
            setPadding(dp(14), dp(16), dp(14), dp(16))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        card.addView(questionTitle(title))
        val (row, chips) = chipRow(options, chipTextSize, onPick)
        card.addView(row)

        resultHolder = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(16) }
        }
        card.addView(resultHolder)

        val allHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(16) }
            isClickable = true
            isFocusable = true
            setOnClickListener { toggleAllList() }
        }
        val allTitle = TextView(this).apply {
            text = "همه‌ی رژها"
            setTextColor(ContextCompat.getColor(this@LipstickGuideActivity, R.color.burgundy_dark))
            textSize = 15f
            typeface = quizFontBold
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
            )
        }
        allChevron = TextView(this).apply {
            text = "‹"
            setTextColor(ContextCompat.getColor(this@LipstickGuideActivity, R.color.deals_pink))
            textSize = 22f
            typeface = quizFontBold
        }
        allHeader.addView(allTitle)
        allHeader.addView(allChevron)
        card.addView(allHeader)

        allListHolder = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            visibility = View.GONE
        }
        card.addView(allListHolder)
        return card to chips
    }

    private fun toggleAllList() {
        allListExpanded = !allListExpanded
        allListHolder.visibility = if (allListExpanded) View.VISIBLE else View.GONE
        allChevron.rotation = if (allListExpanded) -90f else 0f
        if (allListExpanded) renderAllList()
    }

    private fun questionTitle(title: String): TextView =
        TextView(this).apply {
            text = title
            setTextColor(ContextCompat.getColor(this@LipstickGuideActivity, R.color.burgundy_dark))
            textSize = 15f
            typeface = quizFontBold
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }

    private fun chipRow(
        options: List<String>,
        chipTextSize: Float,
        onPick: (Int) -> Unit
    ): Pair<LinearLayout, List<AppCompatButton>> {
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
                textSize = chipTextSize
                typeface = quizFontBold
                isAllCaps = false
                setPadding(0, 0, 0, 0)
                layoutParams = LinearLayout.LayoutParams(
                    0, dp(52), 1f
                ).apply {
                    marginStart = dp(3)
                    marginEnd = dp(3)
                }
                setOnClickListener { onPick(index) }
            }
        }
        chips.forEach { row.addView(it) }
        return row to chips
    }

    /** The mockup's result card: pink-bordered, "پیشنهاد ما" title,
     * product photo on top, name + blurb, live price with a green
     * "موجود" badge, then the full-width pink CTA. */
    private fun renderResult() {
        val lipstick = currentLipstick()
        resultHolder.removeAllViews()
        val product = byId[lipstick.productId] ?: Catalog.ShopProduct(
            lipstick.productId, lipstick.fallbackName, lipstick.fallbackPriceToman,
            lipstick.fallbackImageUrl, "lips", emptySet(), emptySet()
        )
        val live = liveById[lipstick.productId]
        val displayName = live?.name ?: product.name
        val displayPrice = live?.priceToman ?: product.priceToman
        val inStock = live?.inStock ?: product.inStock

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(
                this@LipstickGuideActivity, R.drawable.lens_result_card_bg
            )
            elevation = dp(3).toFloat()
            setPadding(dp(16), dp(14), dp(16), dp(16))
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
        val label = TextView(this).apply {
            text = if (manualLipstick == null) "پیشنهاد ما" else "انتخاب تو"
            setTextColor(ContextCompat.getColor(this@LipstickGuideActivity, R.color.burgundy_dark))
            textSize = 16f
            typeface = quizFontBold
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }
        card.addView(label)
        val photo = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(190)
            )
            background = ContextCompat.getDrawable(
                this@LipstickGuideActivity, R.drawable.quiz_image_bg
            )
            clipToOutline = true
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        photo.load(product.imageUrl) {
            crossfade(true)
            placeholder(R.drawable.quiz_image_bg)
            error(R.drawable.quiz_image_bg)
        }
        card.addView(photo)
        val name = TextView(this).apply {
            text = displayName
            setTextColor(ContextCompat.getColor(this@LipstickGuideActivity, R.color.burgundy_dark))
            textSize = 16f
            typeface = quizFontBold
            gravity = Gravity.CENTER
            maxLines = 2
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        card.addView(name)
        val blurb = TextView(this).apply {
            text = lipstick.blurb
            setTextColor(ContextCompat.getColor(this@LipstickGuideActivity, R.color.gray_text))
            textSize = 12.5f
            typeface = quizFont
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(2) }
        }
        card.addView(blurb)
        val priceRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        val price = TextView(this).apply {
            text = formatPrice(displayPrice)
            setTextColor(ContextCompat.getColor(this@LipstickGuideActivity, R.color.deals_pink))
            textSize = 17f
            typeface = quizFontBold
        }
        priceRow.addView(price)
        if (inStock) {
            val badge = TextView(this).apply {
                text = "موجود"
                background = ContextCompat.getDrawable(
                    this@LipstickGuideActivity, R.drawable.badge_stock_bg
                )
                setTextColor(Color.WHITE)
                textSize = 12f
                typeface = quizFontBold
                setPadding(dp(10), dp(3), dp(10), dp(3))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = dp(8) }
            }
            priceRow.addView(badge)
        } else {
            val badge = TextView(this).apply {
                text = "ناموجود"
                setTextColor(Color.parseColor("#C62828"))
                textSize = 12f
                typeface = quizFont
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = dp(8) }
            }
            priceRow.addView(badge)
        }
        card.addView(priceRow)
        val cta = AppCompatButton(this).apply {
            text = "مشاهده و خرید"
            background = ContextCompat.getDrawable(
                this@LipstickGuideActivity, R.drawable.lens_cta_button
            )
            backgroundTintList = null
            setTextColor(Color.WHITE)
            textSize = 15f
            typeface = quizFontBold
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48)
            ).apply { topMargin = dp(12) }
            setOnClickListener { openProduct(product.url) }
        }
        card.addView(cta)
        resultHolder.addView(card)
    }

    /** The expanded "همه‌ی رژها" list: one row per lipstick with its
     * photo, name and live price; tapping a row shows it as the
     * result (like the lens guide's shade row). */
    private fun renderAllList() {
        allListHolder.removeAllViews()
        if (!allListExpanded) return
        val current = currentLipstick()
        lipsticks.forEach { lipstick ->
            val product = byId[lipstick.productId] ?: Catalog.ShopProduct(
                lipstick.productId, lipstick.fallbackName, lipstick.fallbackPriceToman,
                lipstick.fallbackImageUrl, "lips", emptySet(), emptySet()
            )
            val live = liveById[lipstick.productId]
            val displayName = live?.name ?: product.name
            val displayPrice = live?.priceToman ?: product.priceToman
            val inStock = live?.inStock ?: product.inStock
            val selected = current.productId == lipstick.productId

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = if (selected) selectedRowBg() else null
                setPadding(dp(8), dp(8), dp(8), dp(8))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    manualLipstick = lipstick
                    refreshChips()
                    renderResult()
                    renderAllList()
                }
            }
            val thumb = ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
                background = ContextCompat.getDrawable(
                    this@LipstickGuideActivity, R.drawable.quiz_image_bg
                )
                clipToOutline = true
                scaleType = ImageView.ScaleType.CENTER_CROP
            }
            thumb.load(product.imageUrl) {
                crossfade(true)
                placeholder(R.drawable.quiz_image_bg)
                error(R.drawable.quiz_image_bg)
            }
            val middle = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
                ).apply { marginStart = dp(10) }
            }
            val name = TextView(this).apply {
                text = displayName
                setTextColor(ContextCompat.getColor(this@LipstickGuideActivity, R.color.burgundy_dark))
                textSize = 14f
                typeface = quizFontBold
                maxLines = 1
            }
            val price = TextView(this).apply {
                text = formatPrice(displayPrice)
                setTextColor(ContextCompat.getColor(this@LipstickGuideActivity, R.color.gold))
                textSize = 13f
                typeface = quizFontBold
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(2) }
            }
            middle.addView(name)
            middle.addView(price)
            val stock = TextView(this).apply {
                text = if (inStock) "موجود" else "ناموجود"
                setTextColor(
                    if (inStock) Color.parseColor("#2E7D32")
                    else Color.parseColor("#C62828")
                )
                textSize = 12f
                typeface = quizFont
            }
            row.addView(thumb)
            row.addView(middle)
            row.addView(stock)
            allListHolder.addView(row)
        }
    }

    private fun selectedRowBg(): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(12).toFloat()
            setColor(Color.parseColor("#FDEEF2"))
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
