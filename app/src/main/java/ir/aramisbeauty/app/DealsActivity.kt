package ir.aramisbeauty.app

import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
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
import kotlin.math.roundToInt

/**
 * Discounted products ("محصولات تخفیف‌دار", v1.6.22 — replaces the old
 * curated flash deals). The list comes from discounts.json in the repo
 * (RemoteDiscounts), regenerated from the site's live discount fields,
 * so it always shows the products whose panel discount is actually
 * active, each with its own percent and expiry. There is no single
 * countdown anymore: expiries differ per product, so an item that ends
 * within 30 days shows how many days are left, and the drawer chip
 * counts down to the soonest expiry. Prices and stock are re-checked
 * live from the site at display time; the old price is derived from
 * the live selling price and the panel percent. Tapping a card opens
 * its site page in the main WebView — even an out-of-stock one, so the
 * user can reach the "خبرم کن" bell there.
 */
class DealsActivity : AppCompatActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private var quizFont: Typeface? = null
    private var quizFontBold: Typeface? = null

    private lateinit var subtitleView: TextView
    private lateinit var productsContainer: LinearLayout

    private var config: RemoteDiscounts.DiscountsConfig? = null
    private var currentProducts: List<Pair<Catalog.ShopProduct, RemoteDiscounts.DiscountItem>> = emptyList()

    private data class DealItem(
        val product: Catalog.ShopProduct,
        val discountPct: Int,
        val endsAtMillis: Long, // 0 = no expiry set
        val liveName: String?,
        val livePriceToman: Int?,
        val inStock: Boolean? // null = live check failed, assume available
    ) {
        val displayName: String get() = liveName ?: product.name
        val displayPrice: Int get() = livePriceToman ?: product.priceToman
        /** Pre-discount price, derived from the live selling price;
         * null when there is no live price to derive it from. */
        val oldPrice: Int?
            get() {
                val live = livePriceToman ?: return null
                if (discountPct <= 0 || discountPct >= 100) return null
                return (live / (1.0 - discountPct / 100.0)).roundToInt()
            }
        /** Days left, rounded up; null when no expiry or far away. */
        val daysLeft: Long?
            get() {
                if (endsAtMillis <= 0) return null
                val remaining = endsAtMillis - System.currentTimeMillis()
                if (remaining <= 0) return 0L
                val days = (remaining + 86399999L) / 86400000L
                return if (days <= 30) days else null
            }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_deals)
        supportActionBar?.hide()
        // Light Telegram-style glass screen, like the quiz/advisor.
        window.statusBarColor = Color.parseColor("#FDF6F0")
        WindowCompat.getInsetsController(window, window.decorView)
            .isAppearanceLightStatusBars = true
        quizFont = ResourcesCompat.getFont(this, R.font.vazirmatn)
        quizFontBold = ResourcesCompat.getFont(this, R.font.vazirmatn_bold)

        subtitleView = findViewById(R.id.deals_countdown)
        productsContainer = findViewById(R.id.deals_products)
        findViewById<View>(R.id.deals_close).setOnClickListener { finish() }

        // Cached discounts first, then a background refresh from the repo.
        val cached = RemoteDiscounts.loadCached(this)
        if (cached != null) showConfig(cached)
        Thread {
            val fresh = RemoteDiscounts.fetch(this)
            if (fresh != null) {
                handler.post {
                    if (fresh != config) showConfig(fresh)
                }
            } else if (cached == null) {
                handler.post {
                    subtitleView.text = "به‌زودی تخفیف‌های تازه می‌رسند ✨"
                }
            }
        }.start()
    }

    private fun showConfig(cfg: RemoteDiscounts.DiscountsConfig) {
        config = cfg
        findViewById<TextView>(R.id.deals_title).text = "✦ ${cfg.title}"
        val now = System.currentTimeMillis()
        // Drop items whose discount already ended since the last scan.
        val live = cfg.items.filter { it.endsAtMillis == 0L || it.endsAtMillis > now }
        val products = resolveProducts(live)
        currentProducts = products
        if (products.isEmpty()) {
            subtitleView.text = "فعلاً محصول تخفیف‌داری نیست"
            productsContainer.removeAllViews()
            return
        }
        subtitleView.text = "${faDigits(products.size)} محصول با تخفیف فعال"
        // Show bundled data instantly; the live check refreshes
        // price/stock in the background right after.
        renderProducts(products.map { (p, item) ->
            DealItem(p, item.discountPct, item.endsAtMillis, null, null, null)
        })
        Thread { liveCheck(products) }.start()
    }

    /** Resolve the configured items against the full catalog (bundled
     * snapshot merged with the downloaded catalog.json, like the
     * advisor); unknown ids are skipped, never shown as empty cards. */
    private fun resolveProducts(
        items: List<RemoteDiscounts.DiscountItem>
    ): List<Pair<Catalog.ShopProduct, RemoteDiscounts.DiscountItem>> {
        var list: List<Catalog.ShopProduct> = Catalog.products
        RemoteCatalog.loadCached(this)?.let { list = Catalog.merge(it) }
        val byId = list.associateBy { it.id }
        return items.mapNotNull { item -> byId[item.id]?.let { it to item } }
    }

    private fun renderProducts(items: List<DealItem>) {
        productsContainer.removeAllViews()
        items.forEach { productsContainer.addView(makeProductCard(it)) }
    }

    private fun liveCheck(
        products: List<Pair<Catalog.ShopProduct, RemoteDiscounts.DiscountItem>>
    ) {
        val pool = Executors.newFixedThreadPool(4)
        try {
            val futures = products.map { (p, item) ->
                Triple(p, item, pool.submit<LiveCheck.LiveInfo?> { LiveCheck.fetch(p.id) })
            }
            val rendered = futures.map { (product, item, future) ->
                val live = try {
                    future.get(8, TimeUnit.SECONDS)
                } catch (e: Exception) {
                    null
                }
                if (live == null) DealItem(product, item.discountPct, item.endsAtMillis, null, null, null)
                else DealItem(product, item.discountPct, item.endsAtMillis, live.name, live.priceToman, live.inStock)
            }
            // Only paint if this list is still the one on screen —
            // a config refresh may have replaced it meanwhile.
            handler.post {
                if (products.map { it.first.id } == currentProducts.map { it.first.id }) {
                    renderProducts(rendered)
                }
            }
        } finally {
            pool.shutdown()
        }
    }

    private fun makeProductCard(item: DealItem): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ContextCompat.getDrawable(
                this@DealsActivity, R.drawable.quiz_card_bg
            )
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
            isClickable = true
            isFocusable = true
            // The whole row opens the product — even an out-of-stock
            // one, so the user can reach the "خبرم کن" bell there.
            setOnClickListener { openProduct(item.product.url) }
        }
        val image = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(84), dp(84))
            background = ContextCompat.getDrawable(
                this@DealsActivity, R.drawable.quiz_image_bg
            )
            clipToOutline = true
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        image.load(item.product.imageUrl) {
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
        val badge = TextView(this).apply {
            text = "٪${faDigits(item.discountPct)} تخفیف"
            setTextColor(ContextCompat.getColor(this@DealsActivity, R.color.deals_pink))
            textSize = 13f
            typeface = quizFontBold
        }
        middle.addView(badge)
        val name = TextView(this).apply {
            text = item.displayName
            setTextColor(ContextCompat.getColor(this@DealsActivity, R.color.burgundy_dark))
            textSize = 14f
            typeface = quizFontBold
            maxLines = 2
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(2) }
        }
        middle.addView(name)
        item.oldPrice?.let { old ->
            val oldPriceView = TextView(this).apply {
                text = formatPrice(old)
                setTextColor(ContextCompat.getColor(this@DealsActivity, R.color.gray_text))
                textSize = 12f
                typeface = quizFont
                paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(4) }
            }
            middle.addView(oldPriceView)
        }
        val price = TextView(this).apply {
            text = formatPrice(item.displayPrice)
            setTextColor(ContextCompat.getColor(this@DealsActivity, R.color.gold))
            textSize = 14f
            typeface = quizFontBold
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(2) }
        }
        middle.addView(price)
        item.daysLeft?.let { days ->
            val left = TextView(this).apply {
                text = if (days <= 0) "امروز تمام می‌شود"
                else "⏳ ${faDigits(days.toInt())} روز مانده"
                setTextColor(ContextCompat.getColor(this@DealsActivity, R.color.gray_text))
                textSize = 12f
                typeface = quizFont
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(2) }
            }
            middle.addView(left)
        }
        if (item.inStock == false) {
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
        card.addView(image)
        card.addView(middle)
        if (item.inStock != false) {
            val viewButton = AppCompatButton(this).apply {
                text = "مشاهده"
                background = ContextCompat.getDrawable(
                    this@DealsActivity, R.drawable.quiz_button_outline
                )
                backgroundTintList = null
                setTextColor(ContextCompat.getColor(this@DealsActivity, R.color.gold))
                textSize = 13f
                typeface = quizFontBold
                setPadding(dp(16), 0, dp(16), 0)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, dp(40)
                ).apply { marginStart = dp(8) }
                setOnClickListener { openProduct(item.product.url) }
            }
            card.addView(viewButton)
        }
        return card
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

    private fun faDigits(value: Int): String =
        value.toString().map { c ->
            if (c in '0'..'9') "۰۱۲۳۴۵۶۷۸۹"[c - '0'] else c
        }.joinToString("")

    private fun formatPrice(toman: Int): String {
        val grouped = String.format(Locale.US, "%,d", toman)
        val fa = grouped.map { c ->
            if (c in '0'..'9') "۰۱۲۳۴۵۶۷۸۹"[c - '0'] else c
        }.joinToString("")
        return "$fa تومان"
    }
}
