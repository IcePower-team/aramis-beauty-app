package ir.aramisbeauty.app

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.WindowCompat
import coil.load

/**
 * v1.6.36: "آموزش‌های آرایشی" — the shop blog's articles inside
 * the app. The list comes from tutorials.json in the repo
 * (RemoteTutorials), so a new article ships without an APK rebuild;
 * the app ships with a bundled snapshot in assets as the offline
 * fallback. Tapping an article opens it in TutorialArticleActivity,
 * which shows the article in a WebView with a "محصول مرتبط" card
 * at the bottom.
 *
 * Built to the approved mockup (tutorials-mockup.webp): pink header
 * with the title and a search bar, article cards with a thumbnail
 * (the related product's photo — the blog index has no real cover
 * images, only no_image.png placeholders) and the category tag.
 * No view counts or read times are shown: the blog publishes none.
 */
class TutorialsActivity : AppCompatActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private var quizFont: Typeface? = null
    private var quizFontBold: Typeface? = null

    private lateinit var subtitleView: TextView
    private lateinit var searchInput: EditText
    private lateinit var articlesContainer: LinearLayout

    private var allArticles: List<RemoteTutorials.TutorialItem> = emptyList()
    private var query: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_tutorials)
        supportActionBar?.hide()
        // Light Telegram-style glass screen, like the quiz/advisor/deals.
        window.statusBarColor = Color.parseColor("#FDF6F0")
        WindowCompat.getInsetsController(window, window.decorView)
            .isAppearanceLightStatusBars = true
        quizFont = ResourcesCompat.getFont(this, R.font.vazirmatn)
        quizFontBold = ResourcesCompat.getFont(this, R.font.vazirmatn_bold)

        subtitleView = findViewById(R.id.tutorials_count)
        searchInput = findViewById(R.id.tutorials_search)
        articlesContainer = findViewById(R.id.tutorials_list)
        findViewById<View>(R.id.tutorials_close).setOnClickListener { finish() }

        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                query = s?.toString().orEmpty()
                renderArticles()
            }
        })

        // Cached tutorials first, then a background refresh from the
        // repo; the bundled snapshot is the offline fallback.
        val cached = RemoteTutorials.loadCached(this)
        if (cached != null) showArticles(cached)
        Thread {
            val fresh = RemoteTutorials.fetch(this)
            if (fresh != null) {
                handler.post { showArticles(fresh) }
            } else if (cached == null) {
                val bundled = RemoteTutorials.loadBundled(this)
                handler.post {
                    if (bundled != null) showArticles(bundled)
                    else subtitleView.text = "فعلاً آموزشی در دسترس نیست"
                }
            }
        }.start()
    }

    private fun showArticles(items: List<RemoteTutorials.TutorialItem>) {
        allArticles = items
        renderArticles()
    }

    private fun filtered(): List<RemoteTutorials.TutorialItem> {
        val q = normalize(query)
        if (q.isEmpty()) return allArticles
        return allArticles.filter { item ->
            normalize(item.title).contains(q) || normalize(item.category).contains(q)
        }
    }

    /** Strip ZWNJ so "می‌شود" and "میشود" match the same way. */
    private fun normalize(text: String): String =
        text.replace("\u200c", "").replace("\u200f", "").trim()

    private fun renderArticles() {
        val items = filtered()
        subtitleView.text = if (query.isEmpty()) {
            "${faDigits(allArticles.size)} آموزش"
        } else if (items.isEmpty()) {
            "چیزی پیدا نشد"
        } else {
            "${faDigits(items.size)} آموزش پیدا شد"
        }
        articlesContainer.removeAllViews()
        items.forEach { articlesContainer.addView(makeArticleCard(it)) }
    }

    private fun makeArticleCard(item: RemoteTutorials.TutorialItem): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ContextCompat.getDrawable(
                this@TutorialsActivity, R.drawable.quiz_card_bg
            )
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
            isClickable = true
            isFocusable = true
            setOnClickListener { openArticle(item) }
        }
        val image = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(84), dp(84))
            background = ContextCompat.getDrawable(
                this@TutorialsActivity, R.drawable.quiz_image_bg
            )
            clipToOutline = true
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        image.load(item.relatedImageUrl) {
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
        val title = TextView(this).apply {
            text = item.title
            setTextColor(ContextCompat.getColor(this@TutorialsActivity, R.color.burgundy_dark))
            textSize = 14f
            typeface = quizFontBold
            maxLines = 2
        }
        middle.addView(title)
        if (item.category.isNotEmpty()) {
            val category = TextView(this).apply {
                text = item.category
                setTextColor(ContextCompat.getColor(this@TutorialsActivity, R.color.deals_pink))
                textSize = 12.5f
                typeface = quizFont
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(4) }
            }
            middle.addView(category)
        }
        card.addView(image)
        card.addView(middle)
        return card
    }

    private fun openArticle(item: RemoteTutorials.TutorialItem) {
        val intent = Intent(this, TutorialArticleActivity::class.java).apply {
            putExtra(TutorialArticleActivity.EXTRA_URL, item.url)
            putExtra(TutorialArticleActivity.EXTRA_TITLE, item.title)
            putExtra(TutorialArticleActivity.EXTRA_PRODUCT_ID, item.relatedProductId)
            putExtra(
                TutorialArticleActivity.EXTRA_PRODUCT_IDS,
                item.relatedProductIds.toIntArray()
            )
            putExtra(TutorialArticleActivity.EXTRA_RELATED_NAME, item.relatedName)
            putExtra(TutorialArticleActivity.EXTRA_RELATED_PRICE, item.relatedPriceToman)
            putExtra(TutorialArticleActivity.EXTRA_RELATED_IMAGE, item.relatedImageUrl)
        }
        startActivity(intent)
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun faDigits(value: Int): String =
        value.toString().map { c ->
            if (c in '0'..'9') "۰۱۲۳۴۵۶۷۸۹"[c - '0'] else c
        }.joinToString("")
}
