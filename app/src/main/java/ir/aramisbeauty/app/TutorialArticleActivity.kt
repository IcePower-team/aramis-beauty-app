package ir.aramisbeauty.app

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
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
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * v1.6.36: one blog article in a WebView with a "محصول مرتبط" card
 * pinned at the bottom — built to the approved mockup
 * (tutorials-mockup.webp). The related product's name, price and
 * stock are re-checked live from the site at display time (the
 * tutorials.json values are fallbacks only). Tapping the card or
 * its "مشاهده محصول" button opens the product page in the main
 * WebView — even when out of stock, so the user can reach the
 * "خبرم کن" bell there. Links inside the article stay in this
 * WebView while they are on aramis-beauty.ir; anything else opens
 * in the browser.
 */
class TutorialArticleActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_URL = "url"
        const val EXTRA_TITLE = "title"
        const val EXTRA_PRODUCT_ID = "product_id"
        const val EXTRA_PRODUCT_IDS = "product_ids"
        const val EXTRA_RELATED_NAME = "related_name"
        const val EXTRA_RELATED_PRICE = "related_price"
        const val EXTRA_RELATED_IMAGE = "related_image"
    }

    private val handler = Handler(Looper.getMainLooper())
    private var quizFont: Typeface? = null
    private var quizFontBold: Typeface? = null

    private lateinit var webView: WebView
    private lateinit var progressBar: ProgressBar
    private lateinit var relatedHolder: LinearLayout

    private var productId: Int = -1
    private var productIds: List<Int> = emptyList()
    private var fallbackName: String = ""
    private var fallbackPrice: Int = 0
    private var fallbackImage: String = ""

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_tutorial_article)
        supportActionBar?.hide()
        // Light Telegram-style glass screen, like the other features.
        window.statusBarColor = Color.parseColor("#FDF6F0")
        WindowCompat.getInsetsController(window, window.decorView)
            .isAppearanceLightStatusBars = true
        quizFont = ResourcesCompat.getFont(this, R.font.vazirmatn)
        quizFontBold = ResourcesCompat.getFont(this, R.font.vazirmatn_bold)

        val url = intent.getStringExtra(EXTRA_URL).orEmpty()
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        productId = intent.getIntExtra(EXTRA_PRODUCT_ID, -1)
        productIds = intent.getIntArrayExtra(EXTRA_PRODUCT_IDS)
            ?.filter { it > 0 }?.distinct().orEmpty()
        if (productIds.isEmpty() && productId > 0) productIds = listOf(productId)
        if (productId <= 0) productId = productIds.firstOrNull() ?: -1
        fallbackName = intent.getStringExtra(EXTRA_RELATED_NAME).orEmpty()
        fallbackPrice = intent.getIntExtra(EXTRA_RELATED_PRICE, 0)
        fallbackImage = intent.getStringExtra(EXTRA_RELATED_IMAGE).orEmpty()

        findViewById<TextView>(R.id.article_title).text =
            if (title.isNotEmpty()) title else "آموزش"
        findViewById<View>(R.id.article_close).setOnClickListener { finish() }

        webView = findViewById(R.id.article_webview)
        progressBar = findViewById(R.id.article_progress)
        relatedHolder = findViewById(R.id.article_related)

        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest
            ): Boolean {
                val target = request.url.toString()
                return if (target.contains("aramis-beauty.ir")) {
                    false // keep shop links in this WebView
                } else {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target)))
                    true
                }
            }
        }
        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                progressBar.progress = newProgress
                progressBar.visibility =
                    if (newProgress >= 100) View.GONE else View.VISIBLE
            }
        }
        if (url.isNotEmpty()) webView.loadUrl(url)

        if (productId > 0) {
            renderRelated(null, productId)
            Thread { liveCheck() }.start()
        }
    }

    /**
     * v1.6.38: check the article's products in order and show the
     * first one that is actually in stock — when the primary
     * related product is out of stock, the next product the
     * article introduces takes its place. A product whose live
     * check fails (network) is not skipped on a guess; if every
     * product is out of stock the primary stays, so the user can
     * still reach its "خبرم کن" bell.
     */
    private fun liveCheck() {
        val pool = Executors.newSingleThreadExecutor()
        try {
            var chosenId = productId
            var chosenLive: LiveCheck.LiveInfo? = null
            for (id in productIds) {
                val future = pool.submit<LiveCheck.LiveInfo?> { LiveCheck.fetch(id) }
                val live = try {
                    future.get(8, TimeUnit.SECONDS)
                } catch (e: Exception) {
                    null
                }
                if (live == null) {
                    if (id == productId) chosenLive = null
                    break
                }
                if (live.inStock) {
                    chosenId = id
                    chosenLive = live
                    break
                }
                if (id == productId) chosenLive = live
            }
            handler.post { renderRelated(chosenLive, chosenId) }
        } finally {
            pool.shutdown()
        }
    }

    /** The compact "محصول مرتبط" card (v1.6.38): one row with
     * the product photo, name, live price with a green "موجود"
     * badge, and a small pink "مشاهده" button. */
    private fun renderRelated(live: LiveCheck.LiveInfo?, shownId: Int) {
        relatedHolder.removeAllViews()
        var product: Catalog.ShopProduct? = null
        var list: List<Catalog.ShopProduct> = Catalog.products
        RemoteCatalog.loadCached(this)?.let { list = Catalog.merge(it) }
        product = list.firstOrNull { it.id == shownId }
        // Fallbacks in the intent describe the primary product
        // only; a substitute product takes its name/price/photo
        // from the catalog (and its live check above).
        val isPrimary = shownId == productId
        val displayName = live?.name ?: product?.name
            ?: if (isPrimary) fallbackName else ""
        val displayPrice = live?.priceToman ?: product?.priceToman
            ?: if (isPrimary) fallbackPrice else 0
        val imageUrl = product?.imageUrl?.takeIf { it.isNotEmpty() }
            ?: if (isPrimary) fallbackImage else ""
        val inStock = live?.inStock ?: product?.inStock
        val productUrl = product?.url ?: "https://aramis-beauty.ir/product/$shownId"
        if (displayName.isEmpty()) return

        // v1.6.38: compact single-row card, about half the old
        // height, so the article stays readable on small screens:
        // photo, name + price, and a small "مشاهده" button.
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ContextCompat.getDrawable(
                this@TutorialArticleActivity, R.drawable.lens_result_card_bg
            )
            elevation = dp(3).toFloat()
            setPadding(dp(10), dp(8), dp(10), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            isClickable = true
            isFocusable = true
            // The whole card opens the product — even an out-of-stock
            // one, so the user can reach the "خبرم کن" bell there.
            setOnClickListener { openProduct(productUrl) }
        }
        val photo = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(56), dp(56))
            background = ContextCompat.getDrawable(
                this@TutorialArticleActivity, R.drawable.quiz_image_bg
            )
            clipToOutline = true
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        photo.load(imageUrl) {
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
            setTextColor(ContextCompat.getColor(this@TutorialArticleActivity, R.color.burgundy_dark))
            textSize = 14f
            typeface = quizFontBold
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        middle.addView(name)
        val priceRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(3) }
        }
        if (displayPrice > 0) {
            val price = TextView(this).apply {
                text = formatPrice(displayPrice)
                setTextColor(ContextCompat.getColor(this@TutorialArticleActivity, R.color.deals_pink))
                textSize = 14f
                typeface = quizFontBold
            }
            priceRow.addView(price)
        }
        if (inStock == true) {
            val badge = TextView(this).apply {
                text = "موجود"
                background = ContextCompat.getDrawable(
                    this@TutorialArticleActivity, R.drawable.badge_stock_bg
                )
                setTextColor(Color.WHITE)
                textSize = 11f
                typeface = quizFontBold
                setPadding(dp(8), dp(2), dp(8), dp(2))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = dp(6) }
            }
            priceRow.addView(badge)
        } else if (inStock == false) {
            val badge = TextView(this).apply {
                text = "ناموجود"
                setTextColor(Color.parseColor("#C62828"))
                textSize = 11f
                typeface = quizFont
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = dp(6) }
            }
            priceRow.addView(badge)
        }
        middle.addView(priceRow)
        val cta = AppCompatButton(this).apply {
            text = "مشاهده"
            background = ContextCompat.getDrawable(
                this@TutorialArticleActivity, R.drawable.lens_cta_button
            )
            backgroundTintList = null
            setTextColor(Color.WHITE)
            textSize = 13f
            typeface = quizFontBold
            isAllCaps = false
            minWidth = 0
            minimumWidth = 0
            setPadding(dp(14), 0, dp(14), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(38)
            ).apply { marginStart = dp(8) }
            setOnClickListener { openProduct(productUrl) }
        }
        card.addView(photo)
        card.addView(middle)
        card.addView(cta)
        relatedHolder.addView(card)
    }

    private fun openProduct(url: String) {
        val intent = Intent(this, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = Uri.parse(url)
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        startActivity(intent)
    }

    override fun onDestroy() {
        webView.stopLoading()
        webView.destroy()
        super.onDestroy()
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
