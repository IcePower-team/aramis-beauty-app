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

/**
 * v1.6.16: "پیام روزانه‌ی زیبایی" — today's beauty tip + lucky color,
 * picked by the Jalali day of the month (DailyTips). The related
 * product is live-checked for price/stock, like the lens guide.
 */
class DailyMessageActivity : AppCompatActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private var quizFont: Typeface? = null
    private var quizFontBold: Typeface? = null

    private lateinit var content: LinearLayout
    private lateinit var productName: TextView
    private lateinit var productPrice: TextView
    private lateinit var productBadge: TextView
    private lateinit var productPhoto: ImageView

    private var product: Catalog.ShopProduct? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_daily_message)
        supportActionBar?.hide()
        window.statusBarColor = Color.parseColor("#FDF6F0")
        WindowCompat.getInsetsController(window, window.decorView)
            .isAppearanceLightStatusBars = true
        quizFont = ResourcesCompat.getFont(this, R.font.vazirmatn)
        quizFontBold = ResourcesCompat.getFont(this, R.font.vazirmatn_bold)

        content = findViewById(R.id.daily_content)
        findViewById<View>(R.id.daily_close).setOnClickListener { finish() }
        findViewById<TextView>(R.id.daily_date).text = DailyTips.todayJalali()

        val tip = DailyTips.today()
        var list: List<Catalog.ShopProduct> = Catalog.products
        RemoteCatalog.loadCached(this)?.let { list = Catalog.merge(it) }
        product = list.firstOrNull { it.id == tip.productId }

        content.addView(tipCard(tip))
        content.addView(productCard(tip))
        content.addView(shareButton(tip))

        Thread {
            val live = product?.let { LiveCheck.fetch(it.id) }
            handler.post {
                if (live != null) {
                    productName.text = live.name ?: product?.name
                    productPrice.text = formatPrice(live.priceToman ?: product?.priceToman ?: 0)
                    if (!live.inStock) {
                        productBadge.visibility = View.VISIBLE
                        productBadge.text = "ناموجود"
                    }
                }
            }
        }.start()
    }

    /** The mockup's tip card: "نکته‌ی امروز" + tip + liquid lucky-color
     * bubble with the color name and styling note. */
    private fun tipCard(tip: DailyTips.Tip): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(
                this@DailyMessageActivity, R.drawable.lens_card_bg
            )
            elevation = dp(3).toFloat()
            setPadding(dp(18), dp(18), dp(18), dp(18))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        val label = TextView(this).apply {
            text = "نکته‌ی امروز"
            setTextColor(ContextCompat.getColor(this@DailyMessageActivity, R.color.deals_pink))
            textSize = 15f
            typeface = quizFontBold
            gravity = Gravity.START
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }
        val tipText = TextView(this).apply {
            text = tip.text
            setTextColor(ContextCompat.getColor(this@DailyMessageActivity, R.color.burgundy_dark))
            textSize = 16f
            typeface = quizFont
            gravity = Gravity.START
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14) }
        }
        card.addView(label)
        card.addView(tipText)

        // Lucky color: glossy liquid bubble + name + styling note.
        val colorRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ContextCompat.getDrawable(
                this@DailyMessageActivity, R.drawable.quiz_card_bg
            )
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val bubble = View(this).apply {
            background = glossDrawable(tip.colorHex)
            layoutParams = LinearLayout.LayoutParams(dp(56), dp(56))
        }
        val middle = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
            ).apply { marginStart = dp(12) }
        }
        val colorName = TextView(this).apply {
            text = "رنگ شانس امروز: ${tip.colorName}"
            setTextColor(ContextCompat.getColor(this@DailyMessageActivity, R.color.burgundy_dark))
            textSize = 15f
            typeface = quizFontBold
        }
        val colorNote = TextView(this).apply {
            text = tip.colorNote
            setTextColor(ContextCompat.getColor(this@DailyMessageActivity, R.color.gray_text))
            textSize = 12.5f
            typeface = quizFont
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(2) }
        }
        middle.addView(colorName)
        middle.addView(colorNote)
        colorRow.addView(bubble)
        colorRow.addView(middle)
        card.addView(colorRow)
        return card
    }

    /** The mockup's product card: photo + name/price, then the
     * full-width pink "مشاهده‌ی محصول مرتبط" button. */
    private fun productCard(tip: DailyTips.Tip): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(
                this@DailyMessageActivity, R.drawable.lens_result_card_bg
            )
            elevation = dp(3).toFloat()
            setPadding(dp(16), dp(14), dp(16), dp(16))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
            isClickable = true
            isFocusable = true
            setOnClickListener { product?.let { openProduct(it.url) } }
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        productPhoto = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(88), dp(88))
            background = ContextCompat.getDrawable(
                this@DailyMessageActivity, R.drawable.quiz_image_bg
            )
            clipToOutline = true
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        product?.let {
            productPhoto.load(it.imageUrl) {
                crossfade(true)
                placeholder(R.drawable.quiz_image_bg)
                error(R.drawable.quiz_image_bg)
            }
        }
        val middle = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
            ).apply { marginStart = dp(12) }
        }
        productName = TextView(this).apply {
            text = product?.name ?: ""
            setTextColor(ContextCompat.getColor(this@DailyMessageActivity, R.color.burgundy_dark))
            textSize = 16f
            typeface = quizFontBold
            maxLines = 2
        }
        productPrice = TextView(this).apply {
            text = formatPrice(product?.priceToman ?: 0)
            setTextColor(ContextCompat.getColor(this@DailyMessageActivity, R.color.burgundy_dark))
            textSize = 16f
            typeface = quizFontBold
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        }
        productBadge = TextView(this).apply {
            text = "ناموجود"
            setTextColor(Color.parseColor("#C62828"))
            textSize = 12f
            typeface = quizFont
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(2) }
        }
        middle.addView(productName)
        middle.addView(productPrice)
        middle.addView(productBadge)
        row.addView(productPhoto)
        row.addView(middle)
        card.addView(row)
        val cta = AppCompatButton(this).apply {
            text = "مشاهده‌ی محصول مرتبط"
            background = ContextCompat.getDrawable(
                this@DailyMessageActivity, R.drawable.lens_cta_button
            )
            backgroundTintList = null
            setTextColor(Color.WHITE)
            textSize = 15f
            typeface = quizFontBold
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48)
            ).apply { topMargin = dp(12) }
            setOnClickListener { product?.let { openProduct(it.url) } }
        }
        card.addView(cta)
        return card
    }

    private fun shareButton(tip: DailyTips.Tip): AppCompatButton =
        AppCompatButton(this).apply {
            text = "اشتراک‌گذاری پیام"
            background = ContextCompat.getDrawable(
                this@DailyMessageActivity, R.drawable.quiz_option_default
            )
            setTextColor(ContextCompat.getColor(this@DailyMessageActivity, R.color.deals_pink))
            textSize = 15f
            typeface = quizFontBold
            isAllCaps = false
            setCompoundDrawablesRelativeWithIntrinsicBounds(
                R.drawable.ic_share, 0, 0, 0
            )
            compoundDrawablePadding = dp(8)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52)
            )
            setOnClickListener {
                val text = "پیام روزانه‌ی زیبایی 💄\n${tip.text}\n" +
                    "🎨 رنگ شانس امروز: ${tip.colorName}\n\n" +
                    "آرامیس بیوتی | Aramis-Beauty.ir"
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, text)
                }
                startActivity(Intent.createChooser(intent, "اشتراک‌گذاری پیام"))
            }
        }

    /** Liquid-gloss bubble for the lucky color (same look as the lens
     * guide swatches): radial gradient, bright top-left, darker edge. */
    private fun glossDrawable(colorHex: String): GradientDrawable {
        val base = Color.parseColor(colorHex)
        val r = Color.red(base)
        val g = Color.green(base)
        val b = Color.blue(base)
        val light = Color.rgb(
            (r + (255 - r) * 0.55f).toInt(),
            (g + (255 - g) * 0.55f).toInt(),
            (b + (255 - b) * 0.55f).toInt()
        )
        val dark = Color.rgb(
            (r * 0.82f).toInt(), (g * 0.82f).toInt(), (b * 0.82f).toInt()
        )
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            gradientType = GradientDrawable.RADIAL_GRADIENT
            gradientRadius = 56f * resources.displayMetrics.density * 0.75f
            setGradientCenter(0.35f, 0.32f)
            colors = intArrayOf(light, base, dark)
            setStroke(dp(2), Color.WHITE)
        }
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

    private fun faDigits(s: String): String =
        s.map { c ->
            if (c in '0'..'9') "۰۱۲۳۴۵۶۷۸۹"[c - '0'] else c
        }.joinToString("")

    private fun formatPrice(toman: Int): String {
        val grouped = String.format(Locale.US, "%,d", toman)
        return "${faDigits(grouped)} تومان"
    }
}
