package ir.aramisbeauty.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StrikethroughSpan
import android.view.View
import android.widget.RemoteViews
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Home-screen widget ("ویجت صفحه اصلی", v1.6.24): today's beauty tip
 * (DailyTips, picked by Jalali day) + the product related to that
 * tip (DailyTips.productId). Text only — no images, no Coil — so it
 * stays light.
 *
 * v1.6.33: the product row used to show the top discount
 * (RemoteDiscounts, first active item) — so a shampoo tip could sit
 * above a foundation product. Now the tip picks the product: whatever
 * the day's tip is about, the product below it is the one tied to
 * that tip. The «٪X تخفیف» badge and the struck old price show only
 * when THAT product itself has an active panel discount.
 *
 * Fast update from cached data first, then a background thread
 * refreshes the discount list + the live price and pushes a fresh
 * update. Whole widget opens the app; the product section opens that
 * product's page in the main WebView (same openProduct pattern as
 * LensGuideActivity / DealsActivity).
 *
 * v1.6.26: the old price used to be struck through with
 * RemoteViews.setInt("setPaintFlags") — RemoteViews reflection may
 * only call methods annotated with @RemotableViewMethod (Android
 * 12+), and TextView.setPaintFlags is not one, so the host threw
 * while applying the views and the widget showed "couldn't add
 * widget". The strikethrough is now a StrikethroughSpan in the
 * text, and onUpdate never throws (safe placeholder fallback).
 */
class AramisWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        if (appWidgetIds.isEmpty()) return
        // Fast pass: cached discounts + catalog snapshot prices.
        // Never throw: a failed pass pushes the safe placeholder
        // widget instead of the host's "couldn't add widget" error.
        for (id in appWidgetIds) {
            appWidgetManager.updateAppWidget(id, safeViews(context))
        }
        // Fresh pass on a background thread: network only here.
        Thread {
            try {
                val config = RemoteDiscounts.fetch(context)
                    ?: RemoteDiscounts.loadCached(context)
                // The tip's product — live-checked; the discount
                // config is only consulted for its badge, so the
                // pass goes on even when the config is unavailable.
                val product = resolveProducts(context)[DailyTips.today().productId]
                val live = product?.let { LiveCheck.fetch(it.id) }
                val views = safeViews(context, config, live)
                val manager = AppWidgetManager.getInstance(context)
                for (id in appWidgetIds) {
                    manager.updateAppWidget(id, views)
                }
            } catch (_: Exception) {
                // A failed refresh leaves the fast-pass content in place.
            }
        }.start()
    }

    companion object {
        private const val REQ_OPEN_APP = 1001
        private const val REQ_OPEN_PRODUCT = 1002
        private const val TIP_MAX_CHARS = 90

        /** Re-push every widget instance (called from MainActivity when
         * the app opens, so the widget picks up fresh data). */
        fun refreshAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(
                ComponentName(context, AramisWidgetProvider::class.java)
            )
            if (ids.isNotEmpty()) AramisWidgetProvider().onUpdate(context, manager, ids)
        }

        /** Build the widget views, falling back to the safe
         * placeholder when anything in the data path fails — a widget
         * must never throw, or the host shows "couldn't add widget". */
        private fun safeViews(
            context: Context,
            config: RemoteDiscounts.DiscountsConfig? = null,
            live: LiveCheck.LiveInfo? = null
        ): RemoteViews {
            return try {
                buildViews(context, config, live)
            } catch (_: Exception) {
                minimalViews(context)
            }
        }

        /** Placeholder widget: the layout's own placeholder tip text,
         * no product section, still opens the app. Only plain
         * RemoteViews ops — no reflection, no data lookups. */
        private fun minimalViews(context: Context): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_aramis)
            views.setViewVisibility(R.id.widget_deal_section, View.GONE)
            views.setViewVisibility(R.id.widget_no_deal, View.VISIBLE)
            val openApp = Intent(context, MainActivity::class.java)
            val openAppPending = PendingIntent.getActivity(
                context, REQ_OPEN_APP, openApp,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, openAppPending)
            return views
        }

        /** Strikethrough via a span, not via setPaintFlags: see the
         * class KDoc — the span parcels with the text and renders
         * the same way, with no reflection involved. */
        private fun strikeThrough(text: String): CharSequence =
            SpannableString(text).apply {
                setSpan(
                    StrikethroughSpan(), 0, length,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }

        /** The active panel discount for ONE product id, if any —
         * same active filter as before (endsAtMillis == 0 or in the
         * future). The widget no longer picks a product from the
         * discount list; the tip picks the product, this only decides
         * whether the badge + old price show for it. */
        private fun activeDiscount(
            config: RemoteDiscounts.DiscountsConfig?,
            productId: Int
        ): RemoteDiscounts.DiscountItem? {
            if (config == null) return null
            val now = System.currentTimeMillis()
            return config.items.firstOrNull {
                it.id == productId &&
                    (it.endsAtMillis == 0L || it.endsAtMillis > now)
            }
        }

        private fun resolveProducts(context: Context): Map<Int, Catalog.ShopProduct> {
            var list: List<Catalog.ShopProduct> = Catalog.products
            RemoteCatalog.loadCached(context)?.let { list = Catalog.merge(it) }
            return list.associateBy { it.id }
        }

        private fun buildViews(
            context: Context,
            config: RemoteDiscounts.DiscountsConfig? = null,
            live: LiveCheck.LiveInfo? = null
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_aramis)

            // Tip — always shown, fully offline.
            val tip = DailyTips.today()
            views.setTextViewText(
                R.id.widget_tip_text, truncateTip(tip.text)
            )

            // Whole widget opens the app.
            val openApp = Intent(context, MainActivity::class.java)
            val openAppPending = PendingIntent.getActivity(
                context, REQ_OPEN_APP, openApp,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, openAppPending)

            // Product row — the TIP's product (DailyTips.productId),
            // not the top discount: the product under the tip must be
            // related to what the tip is about. Unknown id (should not
            // happen — all 31 ids were verified) hides the section.
            val product = resolveProducts(context)[tip.productId]
            if (product == null) {
                views.setViewVisibility(R.id.widget_deal_section, View.GONE)
                views.setViewVisibility(R.id.widget_no_deal, View.VISIBLE)
                return views
            }
            views.setViewVisibility(R.id.widget_deal_section, View.VISIBLE)
            views.setViewVisibility(R.id.widget_no_deal, View.GONE)
            views.setTextViewText(
                R.id.widget_deal_name, live?.name ?: product.name
            )
            // Selling price: live when the background fetch succeeded,
            // else the catalog snapshot price.
            val selling = live?.priceToman ?: product.priceToman
            views.setTextViewText(R.id.widget_deal_price, formatPrice(selling))
            // Badge + struck old price ONLY when THIS product has an
            // active panel discount; otherwise plain name + live
            // price, no badge, no old price.
            val discount = activeDiscount(
                config ?: RemoteDiscounts.loadCached(context), product.id
            )
            if (discount != null) {
                views.setViewVisibility(R.id.widget_deal_badge, View.VISIBLE)
                views.setTextViewText(
                    R.id.widget_deal_badge, "٪${faDigits(discount.discountPct)} تخفیف"
                )
                val old = oldPrice(selling, discount.discountPct)
                if (old != null && old > selling) {
                    views.setViewVisibility(R.id.widget_deal_old_price, View.VISIBLE)
                    views.setTextViewText(
                        R.id.widget_deal_old_price, strikeThrough(formatPrice(old))
                    )
                } else {
                    views.setViewVisibility(R.id.widget_deal_old_price, View.GONE)
                }
            } else {
                views.setViewVisibility(R.id.widget_deal_badge, View.GONE)
                views.setViewVisibility(R.id.widget_deal_old_price, View.GONE)
            }

            // Product section opens the product page in the main WebView.
            val openProduct = Intent(context, MainActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                data = Uri.parse(product.url)
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val productPending = PendingIntent.getActivity(
                context, REQ_OPEN_PRODUCT, openProduct,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_deal_section, productPending)
            return views
        }

        /**
         * Pre-discount price, derived from the selling price and the
         * panel percent — the same derivation DealsActivity uses.
         * Shown only when the product resolved in the catalog (a real
         * snapshot price exists, so the deal itself is real) and the
         * derived price is higher than the selling price; never
         * invented from thin air.
         */
        private fun oldPrice(selling: Int, discountPct: Int): Int? {
            if (discountPct <= 0 || discountPct >= 100) return null
            return (selling / (1.0 - discountPct / 100.0)).roundToInt()
        }

        private fun truncateTip(text: String): String =
            if (text.length > TIP_MAX_CHARS) {
                text.take(TIP_MAX_CHARS).trimEnd() + "…"
            } else {
                text
            }

        private fun faDigits(value: Int): String = faDigits(value.toString())

        private fun faDigits(s: String): String =
            s.map { c ->
                if (c in '0'..'9') "۰۱۲۳۴۵۶۷۸۹"[c - '0'] else c
            }.joinToString("")

        private fun formatPrice(toman: Int): String {
            val grouped = String.format(Locale.US, "%,d", toman)
            return "${faDigits(grouped)} تومان"
        }
    }
}
