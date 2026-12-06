package ir.aramisbeauty.app

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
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
 * "هدیه چی بخرم؟" — gift finder: three questions (recipient,
 * occasion, budget) suggest in-stock products inside the chosen
 * budget. For مادر / همسر / خواهر / دختر, or for عقد / سالگرد,
 * jewelry sorts first; within each group newest first. Prices are
 * never invented: the snapshot price shows first and a background
 * live check (same 4-thread pool / 8s timeout as LensGuide) refreshes
 * price/stock, falling back to the snapshot when the fetch fails.
 * Tapping a result card opens the product page in the main WebView.
 * The first 3 verified matches show at once; «محصولات بیشتر»
 * (v1.6.28) appends the next 3 from the already live-checked
 * list — shown products are never re-checked — and hides itself
 * when the list is exhausted.
 *
 * Mirrors LensGuideActivity's structure: makeQuestionCard, chip grid,
 * styleChip, refreshChips, formatPrice (Persian digits) and
 * openProduct via MainActivity ACTION_VIEW.
 */
class GiftGuideActivity : AppCompatActivity() {

    companion object {
        /** Occasion type ("birthday" / "anniversary" / "other") passed
         * by OccasionsActivity when a card is tapped (v1.6.27): the
         * matching occasion chip is pre-selected; "other" leaves the
         * occasion chips unselected. Absent when opened from the
         * drawer — then the default تولد stays selected. */
        const val EXTRA_OCCASION_TYPE = "occasion_type"
    }

    private val recipients = listOf("مادر", "همسر", "خواهر", "دوست", "دختر", "همکار")
    private val occasions = listOf("تولد", "سالگرد", "عقد", "روز مادر", "روز زن", "ولنتاین")
    private val budgetLabels = listOf(
        "تا ۳۰۰ هزار تومان",
        "۳۰۰ تا ۷۰۰ هزار",
        "۷۰۰ هزار تا ۱٫۵ میلیون",
        "بالای ۱٫۵ میلیون"
    )
    /** Inclusive toman ranges matching the labels above. */
    private val budgetRanges = listOf(
        0 to 300000,
        300000 to 700000,
        700000 to 1500000,
        1500000 to Int.MAX_VALUE
    )

    private val jewelryKeywords = listOf(
        "گردنبند", "دستبند", "انگشتر", "ساعت", "نیم‌ست",
        "سرویس", "گوشواره", "کانزاشی", "زنجیر", "پلاک"
    )
    /** Recipients / occasions for which jewelry sorts first. */
    private val jewelryRecipients = setOf("مادر", "همسر", "خواهر", "دختر")
    private val jewelryOccasions = setOf("عقد", "سالگرد")

    private val handler = Handler(Looper.getMainLooper())
    private var quizFont: Typeface? = null
    private var quizFontBold: Typeface? = null

    private lateinit var content: LinearLayout
    private lateinit var resultHolder: LinearLayout

    private var selectedRecipient = 0 // مادر
    /** -1 = no occasion chip selected (an "other" occasion sent us
     * here); refreshChips() styles nothing selected then. */
    private var selectedOccasion = 0 // تولد
    private var selectedBudget = 1 // ۳۰۰ تا ۷۰۰ هزار

    private var recipientChips: List<AppCompatButton> = emptyList()
    private var occasionChips: List<AppCompatButton> = emptyList()
    private var budgetChips: List<AppCompatButton> = emptyList()

    /** Guards against a stale live-check thread overwriting newer results. */
    private var requestId = 0

    /** Full live-verified match list for the current filters, in
     * ranked order; the page shows the first [shownCount] of it. */
    private var verifiedResults: List<Triple<Catalog.ShopProduct, String, Int>> =
        emptyList()
    private var shownCount = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_gift_guide)
        supportActionBar?.hide()
        // Light Telegram-style glass screen, like the quiz/advisor/deals.
        window.statusBarColor = Color.parseColor("#FDF6F0")
        WindowCompat.getInsetsController(window, window.decorView)
            .isAppearanceLightStatusBars = true
        quizFont = ResourcesCompat.getFont(this, R.font.vazirmatn)
        quizFontBold = ResourcesCompat.getFont(this, R.font.vazirmatn_bold)

        // Pre-select the occasion chip when an occasion card sent us
        // here (v1.6.27); "other" leaves the chips unselected.
        when (intent.getStringExtra(EXTRA_OCCASION_TYPE)) {
            OccasionAlarmReceiver.TYPE_BIRTHDAY ->
                selectedOccasion = occasions.indexOf("تولد")
            OccasionAlarmReceiver.TYPE_ANNIVERSARY ->
                selectedOccasion = occasions.indexOf("سالگرد")
            OccasionAlarmReceiver.TYPE_OTHER -> selectedOccasion = -1
        }

        content = findViewById(R.id.gift_content)
        findViewById<View>(R.id.gift_close).setOnClickListener { finish() }

        val (recipientCard, recipientChipList) = makeQuestionCard(
            "برای کیه؟", recipients, perRow = 3, chipTextSize = 14f
        ) { index ->
            selectedRecipient = index
            refreshChips()
            runSuggestions()
        }
        recipientChips = recipientChipList
        content.addView(recipientCard)

        val (occasionCard, occasionChipList) = makeQuestionCard(
            "چه مناسبتی؟", occasions, perRow = 3, chipTextSize = 14f
        ) { index ->
            selectedOccasion = index
            refreshChips()
            runSuggestions()
        }
        occasionChips = occasionChipList
        content.addView(occasionCard)

        val (budgetCard, budgetChipList) = makeQuestionCard(
            "بودجه؟", budgetLabels, perRow = 2, chipTextSize = 12f
        ) { index ->
            selectedBudget = index
            refreshChips()
            runSuggestions()
        }
        budgetChips = budgetChipList
        content.addView(budgetCard)

        val cta = AppCompatButton(this).apply {
            text = "پیشنهاد بده"
            background = ContextCompat.getDrawable(
                this@GiftGuideActivity, R.drawable.lens_cta_button
            )
            backgroundTintList = null
            setTextColor(Color.WHITE)
            textSize = 15f
            typeface = quizFontBold
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48)
            ).apply { bottomMargin = dp(12) }
            setOnClickListener { runSuggestions() }
        }
        content.addView(cta)

        resultHolder = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        content.addView(resultHolder)

        refreshChips()
        runSuggestions()
    }

    /** Full catalog: bundled snapshot, replaced by the cached remote
     * catalog when one exists — exactly like LensGuide.resolveProducts. */
    private fun resolveProducts(): List<Catalog.ShopProduct> {
        var list: List<Catalog.ShopProduct> = Catalog.products
        RemoteCatalog.loadCached(this)?.let { list = Catalog.merge(it) }
        return list
    }

    private fun isJewelry(product: Catalog.ShopProduct): Boolean =
        jewelryKeywords.any { product.name.contains(it) }

    private fun jewelryFirst(): Boolean =
        recipients[selectedRecipient] in jewelryRecipients ||
            (selectedOccasion in occasions.indices &&
                occasions[selectedOccasion] in jewelryOccasions)

    /**
     * Snapshot filter + ordering, then a background live check of up
     * to 24 candidates; every candidate that is live InStock (live
     * price inside the budget when known) is kept, in ranked order.
     * A failed live fetch falls back to the candidate's snapshot
     * price/stock. The first 3 show at once; the rest are revealed
     * 3 at a time by «محصولات بیشتر», reusing these verified
     * values — no product is live-checked twice.
     */
    private fun runSuggestions() {
        val myRequest = ++requestId
        val (minPrice, maxPrice) = budgetRanges[selectedBudget]
        val jewelryFirst = jewelryFirst()
        val candidates = resolveProducts()
            .filter { it.inStock && it.priceToman in minPrice..maxPrice }
            .sortedWith(
                compareByDescending<Catalog.ShopProduct> {
                    jewelryFirst && isJewelry(it)
                }.thenByDescending { it.id }
            )
            .take(24)

        resultHolder.removeAllViews()
        if (candidates.isEmpty()) {
            resultHolder.addView(emptyView())
            return
        }
        resultHolder.addView(loadingView())
        Thread {
            val pool = Executors.newFixedThreadPool(4)
            try {
                val futures = candidates.map { product ->
                    product to pool.submit<LiveCheck.LiveInfo?> {
                        LiveCheck.fetch(product.id)
                    }
                }
                val results = futures.mapNotNull { (product, future) ->
                    val live = try {
                        future.get(8, TimeUnit.SECONDS)
                    } catch (e: Exception) {
                        null
                    }
                    if (live == null) {
                        // Fetch failed: snapshot already verified
                        // in-stock and in-budget.
                        Triple(product, product.name, product.priceToman)
                    } else if (!live.inStock) {
                        null
                    } else if (live.priceToman != null &&
                        live.priceToman !in minPrice..maxPrice
                    ) {
                        null
                    } else {
                        Triple(
                            product,
                            live.name ?: product.name,
                            live.priceToman ?: product.priceToman
                        )
                    }
                }
                handler.post {
                    if (myRequest != requestId) return@post
                    showResults(results)
                }
            } finally {
                pool.shutdown()
            }
        }.start()
    }

    /** Stores the full verified list and shows the first page (3). */
    private fun showResults(results: List<Triple<Catalog.ShopProduct, String, Int>>) {
        verifiedResults = results
        shownCount = minOf(3, results.size)
        renderPage()
    }

    /** Renders the shown slice plus «محصولات بیشتر» while matches
     * remain; the button hides itself once the list is exhausted. */
    private fun renderPage() {
        resultHolder.removeAllViews()
        if (verifiedResults.isEmpty()) {
            resultHolder.addView(emptyView())
            return
        }
        verifiedResults.take(shownCount).forEach { (product, displayName, displayPrice) ->
            resultHolder.addView(resultCard(product, displayName, displayPrice))
        }
        if (shownCount < verifiedResults.size) {
            resultHolder.addView(loadMoreButton())
        }
    }

    /** Pink pill button, same style as «پیشنهاد بده» (deals_pink,
     * Vazirmatn bold, no emoji): appends the next 3 matches. */
    private fun loadMoreButton(): AppCompatButton =
        AppCompatButton(this).apply {
            text = "محصولات بیشتر"
            background = ContextCompat.getDrawable(
                this@GiftGuideActivity, R.drawable.lens_cta_button
            )
            backgroundTintList = null
            setTextColor(Color.WHITE)
            textSize = 15f
            typeface = quizFontBold
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48)
            ).apply { bottomMargin = dp(12) }
            setOnClickListener {
                shownCount = minOf(shownCount + 3, verifiedResults.size)
                renderPage()
            }
        }

    /** The mockup's result card: white rounded card, photo + name /
     * gold price / green "موجود" badge, whole card opens the product. */
    private fun resultCard(
        product: Catalog.ShopProduct,
        displayName: String,
        displayPrice: Int
    ): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ContextCompat.getDrawable(
                this@GiftGuideActivity, R.drawable.lens_result_card_bg
            )
            elevation = dp(3).toFloat()
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
            isClickable = true
            isFocusable = true
            setOnClickListener { openProduct(product.url) }
        }
        val image = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(88), dp(88))
            background = ContextCompat.getDrawable(
                this@GiftGuideActivity, R.drawable.quiz_image_bg
            )
            clipToOutline = true
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        image.load(product.imageUrl) {
            crossfade(true)
            placeholder(R.drawable.quiz_image_bg)
            error(R.drawable.quiz_image_bg)
        }
        val middle = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
            ).apply { marginStart = dp(12) }
        }
        val name = TextView(this).apply {
            text = displayName
            setTextColor(ContextCompat.getColor(this@GiftGuideActivity, R.color.burgundy_dark))
            textSize = 15f
            typeface = quizFontBold
            maxLines = 2
        }
        val price = TextView(this).apply {
            text = formatPrice(displayPrice)
            setTextColor(ContextCompat.getColor(this@GiftGuideActivity, R.color.gold))
            textSize = 15f
            typeface = quizFontBold
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        }
        val badge = TextView(this).apply {
            text = "● موجود"
            setTextColor(Color.parseColor("#2E7D32"))
            textSize = 12f
            typeface = quizFont
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        }
        middle.addView(name)
        middle.addView(price)
        middle.addView(badge)
        card.addView(image)
        card.addView(middle)
        return card
    }

    private fun loadingView(): TextView =
        TextView(this).apply {
            text = "در حال بررسی قیمت‌ها…"
            setTextColor(ContextCompat.getColor(this@GiftGuideActivity, R.color.gray_text))
            textSize = 14f
            typeface = quizFont
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }

    private fun emptyView(): TextView =
        TextView(this).apply {
            text = "توی این بازه محصول موجود پیدا نشد — یه بودجه‌ی دیگه رو امتحان کن"
            setTextColor(ContextCompat.getColor(this@GiftGuideActivity, R.color.gray_text))
            textSize = 14f
            typeface = quizFont
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }

    private fun refreshChips() {
        recipientChips.forEachIndexed { i, chip ->
            styleChip(chip, i == selectedRecipient)
        }
        occasionChips.forEachIndexed { i, chip ->
            styleChip(chip, i == selectedOccasion)
        }
        budgetChips.forEachIndexed { i, chip ->
            styleChip(chip, i == selectedBudget)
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

    /** One glass question card: centered bold title + a grid of chips
     * ([perRow] chips per row, as many rows as needed). */
    private fun makeQuestionCard(
        title: String,
        options: List<String>,
        perRow: Int,
        chipTextSize: Float,
        onPick: (Int) -> Unit
    ): Pair<LinearLayout, List<AppCompatButton>> {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(
                this@GiftGuideActivity, R.drawable.lens_card_bg
            )
            elevation = dp(3).toFloat()
            setPadding(dp(14), dp(16), dp(14), dp(16))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        card.addView(questionTitle(title))
        val (grid, chips) = chipGrid(options, perRow, chipTextSize, onPick)
        card.addView(grid)
        return card to chips
    }

    private fun questionTitle(title: String): TextView =
        TextView(this).apply {
            text = title
            setTextColor(ContextCompat.getColor(this@GiftGuideActivity, R.color.burgundy_dark))
            textSize = 15f
            typeface = quizFontBold
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }

    private fun chipGrid(
        options: List<String>,
        perRow: Int,
        chipTextSize: Float,
        onPick: (Int) -> Unit
    ): Pair<LinearLayout, List<AppCompatButton>> {
        val grid = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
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
        chips.chunked(perRow).forEachIndexed { rowIndex, rowChips ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (rowIndex > 0) topMargin = dp(8)
                }
            }
            rowChips.forEach { row.addView(it) }
            grid.addView(row)
        }
        return grid to chips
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
