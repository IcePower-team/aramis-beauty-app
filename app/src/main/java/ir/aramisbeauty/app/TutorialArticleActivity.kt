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
            renderRelated(null)
            Thread { liveCheck() }.start()
        }
    }

    private fun liveCheck() {
        val pool = Executors.newSingleThreadExecutor()
        try {
            val future = pool.submit<LiveCheck.LiveInfo?> { LiveCheck.fetch(productId) }
            val live = try {
                future.get(8, TimeUnit.SECONDS)
            } catch (e: Exception) {
                null
            }
            handler.post { renderRelated(live) }
        } finally {
            pool.shutdown()
        }
    }

    /** The mockup's "محصول مرتبط" card: label on top, then the
     * product photo, name, live price with a green "موجود" badge,
     * and the full-width pink "مشاهده محصول" button. */
    private fun renderRelated(live: LiveCheck.LiveInfo?) {
        relatedHolder.removeAllViews()
        var product: Catalog.ShopProduct? = null
        var list: List<Catalog.ShopProduct> = Catalog.products
        RemoteCatalog.loadCached(this)?.let { list = Catalog.merge(it) }
        product = list.firstOrNull { it.id == productId }
        val displayName = live?.name ?: product?.name ?: fallbackName
        val displayPrice = live?.priceToman ?: product?.priceToman ?: fallbackPrice
        val imageUrl = product?.imageUrl?.takeIf { it.isNotEmpty() } ?: fallbackImage
        val inStock = live?.inStock ?: product?.inStock
        val productUrl = product?.url ?: "https://aramis-beauty.ir/product/$productId"
        if (displayName.isEmpty()) return

        val label = TextView(this).apply {
            text = "محصول مرتبط"
            setTextColor(ContextCompat.getColor(this@TutorialArticleActivity, R.color.burgundy_dark))
            textSize = 15f
            typeface = quizFontBold
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        relatedHolder.addView(label)

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(
                this@TutorialArticleActivity, R.drawable.lens_result_card_bg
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
            setOnClickListener { openProduct(productUrl) }
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val photo = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(84), dp(84))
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
            ).apply { marginStart = dp(12) }
        }
        val name = TextView(this).apply {
            text = displayName
            setTextColor(ContextCompat.getColor(this@TutorialArticleActivity, R.color.burgundy_dark))
            textSize = 15f
            typeface = quizFontBold
            maxLines = 2
        }
        middle.addView(name)
        val priceRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        }
        if (displayPrice > 0) {
            val price = TextView(this).apply {
                text = formatPrice(displayPrice)
                setTextColor(ContextCompat.getColor(this@TutorialArticleActivity, R.color.deals_pink))
                textSize = 15f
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
                textSize = 12f
                typeface = quizFontBold
                setPadding(dp(10), dp(3), dp(10), dp(3))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = dp(8) }
            }
            priceRow.addView(badge)
        } else if (inStock == false) {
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
        middle.addView(priceRow)
        row.addView(photo)
        row.addView(middle)
        card.addView(row)
        val cta = AppCompatButton(this).apply {
            text = "مشاهده محصول"
            background = ContextCompat.getDrawable(
                this@TutorialArticleActivity, R.drawable.lens_cta_button
            )
            backgroundTintList = null
            setTextColor(Color.WHITE)
            textSize = 15f
            typeface = quizFontBold
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48)
            ).apply { topMargin = dp(12) }
            setOnClickListener { openProduct(productUrl) }
        }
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
