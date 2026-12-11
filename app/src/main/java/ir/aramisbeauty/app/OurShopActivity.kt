package ir.aramisbeauty.app

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat

/**
 * v1.6.37: "فروشگاه ما" — the shop info screen, built to the approved
 * mockup (our-shop-mockup.webp): pink header, shop-name card, address
 * card, working-hours card, Leaflet map card (OSM tiles in a WebView,
 * same lightweight approach as the ariovila invitation — no native map
 * SDK), call button (dialer only), Neshan routing button, and the
 * three social buttons. Own drawer row, directly above «به‌روزرسانی».
 *
 * The map needs internet for Leaflet + tiles: if it fails, a fallback
 * note is shown in the map card instead, and the routing button still
 * opens Neshan. Tapping the map pin calls back here (Android bridge)
 * and opens Neshan routing too.
 */
class OurShopActivity : AppCompatActivity() {

    companion object {
        // Working hours, CONFIRMED by Mahdi 2026-12-11 (single line —
        // the mockup's two-line version is superseded). One-line change.
        const val WORKING_HOURS_TEXT = "همه روزه ۱۰ صبح تا ۱۰ شب"

        // Canonical shop address, from the shop site's own FAQ.
        const val SHOP_ADDRESS = "تبریز، سه‌راه شمس تبریزی، جنب قنادی فرهنگ"
        const val SHOP_PHONE = "09100988985"
        const val NESHAN_URL =
            "https://neshan.org/maps/places/aadf29a2c9a605273e83a67186077085"
        const val INSTAGRAM_URL = "https://www.instagram.com/aramisbeauty.shop"
        const val TELEGRAM_URL = "https://t.me/AramisBeauty_Ch"
        const val RUBIKA_URL = "https://rubika.ir/joing/HCIBADFA0JCEETLQHXTIJKEXVSMCNMYU"

        // Shop coordinates, decoded from the shop's plus code
        // 8HC838Q3+3GJ on its Bertina listing.
        const val SHOP_LAT = 38.087713
        const val SHOP_LNG = 46.303766
    }

    private lateinit var mapView: WebView
    private lateinit var mapFallback: View

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_our_shop)
        supportActionBar?.hide()
        // Pink header bar, so the status bar matches it (white icons).
        window.statusBarColor = Color.parseColor("#D6336C")
        WindowCompat.getInsetsController(window, window.decorView)
            .isAppearanceLightStatusBars = false

        findViewById<View>(R.id.our_shop_back).setOnClickListener { finish() }
        findViewById<TextView>(R.id.our_shop_hours).text = WORKING_HOURS_TEXT

        mapView = findViewById(R.id.our_shop_map)
        mapFallback = findViewById(R.id.our_shop_map_fallback)
        mapView.settings.javaScriptEnabled = true
        mapView.settings.domStorageEnabled = true
        mapView.addJavascriptInterface(MapBridge(), "Android")
        mapView.webViewClient = object : WebViewClient() {
            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError
            ) {
                // Only the main frame failing means the map page itself
                // did not load (no network); tile failures still leave
                // a usable map frame behind.
                if (request.isForMainFrame) showMapFallback()
            }

            @Suppress("DEPRECATION")
            override fun onReceivedError(
                view: WebView,
                errorCode: Int,
                description: String?,
                failingUrl: String?
            ) {
                showMapFallback()
            }
        }
        mapView.loadUrl("file:///android_asset/our_shop_map.html")

        findViewById<View>(R.id.our_shop_map_route).setOnClickListener { openNeshan() }
        findViewById<View>(R.id.our_shop_call).setOnClickListener { openDialer() }
        findViewById<View>(R.id.our_shop_route).setOnClickListener { openNeshan() }
        findViewById<View>(R.id.our_shop_instagram).setOnClickListener { openUrl(INSTAGRAM_URL) }
        findViewById<View>(R.id.our_shop_telegram).setOnClickListener { openUrl(TELEGRAM_URL) }
        findViewById<View>(R.id.our_shop_rubika).setOnClickListener { openUrl(RUBIKA_URL) }
    }

    private fun showMapFallback() {
        mapView.visibility = View.GONE
        mapFallback.visibility = View.VISIBLE
    }

    private fun openNeshan() {
        openUrl(NESHAN_URL)
    }

    /** ACTION_DIAL only — never a direct call. */
    private fun openDialer() {
        startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$SHOP_PHONE")))
    }

    private fun openUrl(url: String) {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }

    /** Called from the map page when the user taps the shop pin. */
    private inner class MapBridge {
        @JavascriptInterface
        fun openNeshan() {
            runOnUiThread { openNeshan() }
        }
    }
}
