package ir.aramisbeauty.app

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView

/**
 * v1.6.32: «امکانات دیگر» hub — one page with the fun features as
 * tiles, 2 per row (8 tiles since v1.6.36 added the lipstick guide;
 * with an odd count the last one is centered on its own row),
 * built to the approved mockup (fun-hub-mockup.webp; the mockup
 * still shows the old name «امکانات تفریحی», renamed by Mahdi
 * 2026-12-04). Each tile launches the SAME activity the drawer
 * used to launch — plain intents, no extras — so everything reached
 * through the hub behaves exactly as before (e.g. the occasions
 * screen's tap-to-gift-finder extras still work, because they live
 * inside OccasionsActivity itself).
 */
class FunHubActivity : AppCompatActivity() {

    private data class FunItem(
        val title: String,
        val subtitle: String,
        val iconRes: Int,
        val circleRes: Int,
        val iconColor: Int,
        val target: Class<*>,
        val mode: String? = null
    )

    // Order matches the mockup (RTL: first tile is top-right).
    // Circle tints alternate pink/gold; icon tints follow the mockup.
    private val items = listOf(
        FunItem(
            "گردونه‌ی شانس", "بچرخون، جایزه ببر",
            R.drawable.ic_wheel, R.drawable.fun_hub_circle_pink,
            Color.parseColor("#D6336C"), LuckyWheelActivity::class.java
        ),
        FunItem(
            "پیام روزانه‌ی زیبایی", "نکته‌ی امروز",
            R.drawable.ic_chat, R.drawable.fun_hub_circle_gold,
            Color.parseColor("#4A0819"), DailyMessageActivity::class.java
        ),
        FunItem(
            "استایل امروز", "پیشنهاد با آب‌وهوا",
            R.drawable.ic_sun, R.drawable.fun_hub_circle_gold,
            Color.parseColor("#C9A227"), WeatherStyleActivity::class.java
        ),
        FunItem(
            "پیشنهاد هدیه", "هدیه چی بخرم؟",
            R.drawable.ic_gift, R.drawable.fun_hub_circle_pink,
            Color.parseColor("#D6336C"), GiftGuideActivity::class.java
        ),
        FunItem(
            "یادآور مناسبت‌ها", "هیچ مناسبتی یادت نره",
            R.drawable.ic_calendar, R.drawable.fun_hub_circle_pink,
            Color.parseColor("#D6336C"), OccasionsActivity::class.java
        ),
        FunItem(
            "یادآوری روتین زیبایی", "روتین روزانه‌ات",
            R.drawable.ic_notification, R.drawable.fun_hub_circle_gold,
            Color.parseColor("#4A0819"), RoutineActivity::class.java
        ),
        FunItem(
            "راهنمای انتخاب لنز", "لنز مناسب چشمات",
            R.drawable.ic_eye, R.drawable.fun_hub_circle_pink,
            Color.parseColor("#D6336C"), LensGuideActivity::class.java
        ),
        // v1.6.36: lipstick shade guide, next to the lens guide.
        FunItem(
            "راهنمای رنگ رژ", "رژ مناسب پوستت",
            R.drawable.ic_lipstick, R.drawable.fun_hub_circle_gold,
            Color.parseColor("#D6336C"), LipstickGuideActivity::class.java
        ),
        FunItem("تقویم روتین پوستی", "صبح و شب، با تیک روزانه", R.drawable.ic_calendar, R.drawable.fun_hub_circle_pink, Color.parseColor("#D6336C"), NewFeaturesActivity::class.java, "routine"),
        FunItem("تاریخ انقضای محصول‌ها", "قبل تموم شدن خبرت می‌کنیم", R.drawable.ic_notification, R.drawable.fun_hub_circle_gold, Color.parseColor("#4A0819"), NewFeaturesActivity::class.java, "expiry"),
        FunItem("آزمون رنگ پوست", "ته‌رنگ پوستت چیه؟", R.drawable.ic_eye, R.drawable.fun_hub_circle_gold, Color.parseColor("#C9A227"), NewFeaturesActivity::class.java, "undertone"),
        FunItem("لیست خرید اشتراکی", "برای کادو بفرست", R.drawable.ic_gift, R.drawable.fun_hub_circle_pink, Color.parseColor("#D6336C"), NewFeaturesActivity::class.java, "wishlist"),
        FunItem("مقایسه دو محصول", "کدوم بهتره؟", R.drawable.ic_grid, R.drawable.fun_hub_circle_pink, Color.parseColor("#D6336C"), NewFeaturesActivity::class.java, "compare"),
        FunItem("جستجوی صوتی", "بگو، پیداش کن", R.drawable.ic_search, R.drawable.fun_hub_circle_gold, Color.parseColor("#4A0819"), NewFeaturesActivity::class.java, "voice"),
        FunItem("کارت وفاداری", "خرید کن، جایزه بگیر", R.drawable.ic_star, R.drawable.fun_hub_circle_gold, Color.parseColor("#C9A227"), NewFeaturesActivity::class.java, "loyalty"),
        FunItem("نظرسنجی هفته", "رأی بده", R.drawable.ic_chat, R.drawable.fun_hub_circle_pink, Color.parseColor("#D6336C"), NewFeaturesActivity::class.java, "poll"),
        FunItem("کاتالوگ آفلاین", "بدون اینترنت هم ببین", R.drawable.ic_home, R.drawable.fun_hub_circle_gold, Color.parseColor("#4A0819"), NewFeaturesActivity::class.java, "offline")
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_fun_hub)
        supportActionBar?.hide()
        // Explicit light cream status bar — the DayNight theme would
        // make it dark on a dark-mode phone while the screen is cream.
        window.statusBarColor = Color.parseColor("#FDF6F0")
        WindowCompat.getInsetsController(window, window.decorView)
            .isAppearanceLightStatusBars = true

        findViewById<View>(R.id.fun_hub_back).setOnClickListener { finish() }

        val grid = findViewById<RecyclerView>(R.id.fun_hub_grid)
        val layoutManager = GridLayoutManager(this, 2)
        // The last tile spans both columns and sits centered on its
        // own row ONLY when the count is odd, like the mockup (with
        // an even count every row is full — v1.6.36: 8 tiles).
        layoutManager.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(position: Int): Int =
                if (position == items.size - 1 && items.size % 2 == 1) 2 else 1
        }
        grid.layoutManager = layoutManager
        grid.adapter = FunHubAdapter(items) { item ->
            startActivity(Intent(this, item.target).apply { item.mode?.let { putExtra("mode", it) } })
        }
        // Even gaps between tiles (the grid padding supplies the outer
        // margin); no divider — the cards carry their own shadow.
        grid.addItemDecoration(object : RecyclerView.ItemDecoration() {
            override fun getItemOffsets(
                outRect: android.graphics.Rect,
                view: View,
                parent: RecyclerView,
                state: RecyclerView.State
            ) {
                val position = parent.getChildAdapterPosition(view)
                // Same odd-count rule as the span lookup: only the
                // centered last tile of an odd count loses side gaps.
                val span = if (position == items.size - 1 && items.size % 2 == 1) 2 else 1
                val gap = dp(6)
                outRect.left = gap
                outRect.right = gap
                outRect.top = gap
                outRect.bottom = gap
                if (span == 2) {
                    // Spanning row: the wide layout centers the tile
                    // itself, so no side gaps are needed here.
                    outRect.left = 0
                    outRect.right = 0
                }
            }
        })
    }

    private class FunHubAdapter(
        private val items: List<FunItem>,
        private val onClick: (FunItem) -> Unit
    ) : RecyclerView.Adapter<FunHubAdapter.Holder>() {

        private class Holder(view: View) : RecyclerView.ViewHolder(view) {
            val circle: FrameLayout = view.findViewById(R.id.fun_tile_circle)
            val icon: ImageView = view.findViewById(R.id.fun_tile_icon)
            val title: TextView = view.findViewById(R.id.fun_tile_title)
            val subtitle: TextView = view.findViewById(R.id.fun_tile_subtitle)
        }

        override fun getItemViewType(position: Int): Int =
            if (position == items.size - 1 && items.size % 2 == 1) 1 else 0

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val layout = if (viewType == 1) R.layout.item_fun_hub_wide
            else R.layout.item_fun_hub
            val view = LayoutInflater.from(parent.context)
                .inflate(layout, parent, false)
            return Holder(view)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val item = items[position]
            holder.circle.setBackgroundResource(item.circleRes)
            holder.icon.setImageResource(item.iconRes)
            holder.icon.setColorFilter(item.iconColor)
            holder.title.text = item.title
            holder.subtitle.text = item.subtitle
            holder.itemView.setOnClickListener { onClick(item) }
        }

        override fun getItemCount(): Int = items.size
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
