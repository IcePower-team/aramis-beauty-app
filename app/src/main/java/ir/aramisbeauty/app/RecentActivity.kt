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
 * v1.6.11: "دیده‌شده‌های اخیر" — the products the user opened in the
 * WebView, most recent first (RecentViews, local only, max 12).
 * Names and prices come from the full catalog instantly; a background
 * live check refreshes price/stock, exactly like the deals screen.
 * Tapping a row (or its "مشاهده" button) re-opens the product page in
 * the main WebView — even when out of stock, so the user can reach
 * the "خبرم کن" bell there. "پاک کردن همه" empties the list.
 */
class RecentActivity : AppCompatActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private var quizFont: Typeface? = null
    private var quizFontBold: Typeface? = null

    private lateinit var productsContainer: LinearLayout
    private lateinit var clearAllView: TextView

    private var currentIds: List<Int> = emptyList()
    private var displayedIds: List<Int> = emptyList()

    private data class RecentItem(
        val product: Catalog.ShopProduct,
        val liveName: String?,
        val livePriceToman: Int?,
        val inStock: Boolean? // null = live check failed, assume available
    ) {
        val displayName: String get() = liveName ?: product.name
        val displayPrice: Int get() = livePriceToman ?: product.priceToman
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_recent)
        supportActionBar?.hide()
        // Light Telegram-style glass screen, like the quiz/advisor/deals.
        window.statusBarColor = Color.parseColor("#FDF6F0")
        WindowCompat.getInsetsController(window, window.decorView)
            .isAppearanceLightStatusBars = true
        quizFont = ResourcesCompat.getFont(this, R.font.vazirmatn)
        quizFontBold = ResourcesCompat.getFont(this, R.font.vazirmatn_bold)

        productsContainer = findViewById(R.id.recent_products)
        clearAllView = findViewById(R.id.recent_clear_all)
        findViewById<View>(R.id.recent_close).setOnClickListener { finish() }
        clearAllView.setOnClickListener {
            RecentViews.clear(this)
            currentIds = emptyList()
            renderItems(emptyList())
        }

        currentIds = RecentViews.list(this)
        val products = resolveProducts(currentIds)
        // Show bundled data instantly; the live check refreshes
        // price/stock in the background right after.
        renderItems(products.map { RecentItem(it, null, null, null) })
        if (products.isNotEmpty()) {
            Thread { liveCheck(products) }.start()
        }
        // v1.6.21: the bundled snapshot lags behind the site — products
        // added after it (e.g. 506-514) were recorded but silently
        // dropped here, because this screen only read the cached
        // catalog and never refreshed it (only the advisor and the
        // routine fetched it). Refresh it now and re-render if more
        // ids resolve; the live check then runs on the fuller list.
        Thread {
            RemoteCatalog.fetch(this) ?: return@Thread
            val resolved = resolveProducts(currentIds)
            if (resolved.map { it.id } != products.map { it.id }) {
                handler.post { renderItems(resolved.map { RecentItem(it, null, null, null) }) }
                if (resolved.isNotEmpty()) liveCheck(resolved)
            }
        }.start()
    }

    /** Resolve the recorded ids against the full catalog (bundled
     * snapshot merged with the downloaded catalog.json, like the
     * advisor); ids the catalog no longer knows are skipped, never
     * shown as empty cards. Order (most recent first) is preserved. */
    private fun resolveProducts(ids: List<Int>): List<Catalog.ShopProduct> {
        var list: List<Catalog.ShopProduct> = Catalog.products
        RemoteCatalog.loadCached(this)?.let { list = Catalog.merge(it) }
        val byId = list.associateBy { it.id }
        return ids.mapNotNull { byId[it] }
    }

    private fun renderItems(items: List<RecentItem>) {
        displayedIds = items.map { it.product.id }
        productsContainer.removeAllViews()
        if (items.isEmpty()) {
            val empty = TextView(this).apply {
                text = "هنوز محصولی ندیده‌ای\nمحصول‌هایی که باز کنی اینجا می‌آیند"
                gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColor(this@RecentActivity, R.color.gray_text))
                textSize = 15f
                typeface = quizFont
                setPadding(0, dp(48), 0, 0)
            }
            productsContainer.addView(empty)
            clearAllView.visibility = View.GONE
            return
        }
        clearAllView.visibility = View.VISIBLE
        items.forEach { productsContainer.addView(makeProductCard(it)) }
    }

    private fun liveCheck(products: List<Catalog.ShopProduct>) {
        val pool = Executors.newFixedThreadPool(4)
        try {
            val futures = products.map { p ->
                p to pool.submit<LiveCheck.LiveInfo?> { LiveCheck.fetch(p.id) }
            }
            val items = futures.map { (product, future) ->
                val live = try {
                    future.get(8, TimeUnit.SECONDS)
                } catch (e: Exception) {
                    null
                }
                if (live == null) RecentItem(product, null, null, null)
                else RecentItem(product, live.name, live.priceToman, live.inStock)
            }
            // Only paint if this list is still the one on screen —
            // a catalog refresh may have replaced it meanwhile.
            handler.post {
                if (products.map { it.id } == displayedIds) renderItems(items)
            }
        } finally {
            pool.shutdown()
        }
    }

    private fun makeProductCard(item: RecentItem): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ContextCompat.getDrawable(
                this@RecentActivity, R.drawable.quiz_card_bg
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
                this@RecentActivity, R.drawable.quiz_image_bg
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
        val name = TextView(this).apply {
            text = item.displayName
            setTextColor(ContextCompat.getColor(this@RecentActivity, R.color.burgundy_dark))
            textSize = 14f
            typeface = quizFontBold
            maxLines = 2
        }
        val price = TextView(this).apply {
            text = formatPrice(item.displayPrice)
            setTextColor(ContextCompat.getColor(this@RecentActivity, R.color.gold))
            textSize = 14f
            typeface = quizFontBold
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        }
        middle.addView(name)
        middle.addView(price)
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
                    this@RecentActivity, R.drawable.quiz_button_outline
                )
                backgroundTintList = null
                setTextColor(ContextCompat.getColor(this@RecentActivity, R.color.gold))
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

    private fun formatPrice(toman: Int): String {
        val grouped = String.format(Locale.US, "%,d", toman)
        val fa = grouped.map { c ->
            if (c in '0'..'9') "۰۱۲۳۴۵۶۷۸۹"[c - '0'] else c
        }.joinToString("")
        return "$fa تومان"
    }
}
