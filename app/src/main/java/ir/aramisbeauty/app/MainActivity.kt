package ir.aramisbeauty.app

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.RenderEffect
import android.graphics.Shader
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.widget.SearchView
import androidx.core.content.ContextCompat
import java.net.URLEncoder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.ActionBarDrawerToggle
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import com.google.firebase.messaging.FirebaseMessaging
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.drawerlayout.widget.DrawerLayout
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.farsitel.bazaar.updater.AutoUpdateResult
import com.farsitel.bazaar.updater.AutoUpdateState
import com.farsitel.bazaar.updater.BazaarAutoUpdater
import com.farsitel.bazaar.updater.BazaarUpdater
import com.farsitel.bazaar.updater.OnAutoUpdateResult
import com.farsitel.bazaar.updater.OnUpdateResult
import com.farsitel.bazaar.updater.UpdateResult
import com.google.android.material.bottomsheet.BottomSheetDialog

class MainActivity : AppCompatActivity() {

    companion object {
        const val HOME_URL = "https://aramis-beauty.ir/"
        const val LOGIN_URL = "https://aramis-beauty.ir/login"
        const val REGISTER_URL = "https://aramis-beauty.ir/register"
        const val CART_URL = "https://aramis-beauty.ir/cart"
        const val PANEL_URL = "https://aramis-beauty.ir/panel"
        const val TELEGRAM_URL = "https://t.me/AramisBeauty_Ch"
        const val RUBIKA_URL = "https://rubika.ir/joing/HCIBADFA0JCEETLQHXTIJKEXVSMCNMYU"
        const val INSTAGRAM_URL = "https://www.instagram.com/aramisbeauty.shop"
    }

    private lateinit var drawer: DrawerLayout
    private lateinit var webView: WebView
    private lateinit var swipe: SwipeRefreshLayout
    private var headerView: View? = null
    // v1.6.29: in-app update state. The hamburger arrow paints a red
    // dot while an update is available; pendingUpdateInfo is the last
    // update.json result (drives the drawer row + the sheet); the
    // sheet itself is kept so the SDK callback can update it.
    private var updateDotArrow: UpdateDotArrowDrawable? = null
    private var pendingUpdateInfo: RemoteUpdate.UpdateInfo? = null
    private var updateSheet: BottomSheetDialog? = null
    // Product id of the page currently shown in the WebView, if any —
    // drives the "خبرم کن" toolbar button.
    private var currentProductId: Int? = null
    // True once a live check has confirmed the current product is out
    // of stock — the bell only shows then, never on in-stock pages.
    private var currentProductOutOfStock: Boolean = false
    // Generation counter so a slow live check for a page the user has
    // already left cannot flip the bell for the new page.
    private var notifyCheckGen: Int = 0
    // Animated launch splash (shown while the site loads, then fades out)
    private var splashView: View? = null
    private var splashHidden = false
    private var splashOffline = false
    private var splashStartTime = 0L
    private val splashHandler = Handler(Looper.getMainLooper())
    private val requestNotificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ -> }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val toolbar = findViewById<Toolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayShowTitleEnabled(true)

        drawer = findViewById(R.id.drawer_layout)
        val toggle = ActionBarDrawerToggle(
            this, drawer, toolbar,
            R.string.navigation_drawer_open,
            R.string.navigation_drawer_close
        )
        // v1.6.29: the toggle's arrow is our subclass, which paints a
        // red dot at the hamburger's top corner while an update is
        // available. The hamburger-to-arrow animation is untouched.
        val dotArrow = UpdateDotArrowDrawable(this)
        updateDotArrow = dotArrow
        toggle.setDrawerArrowDrawable(dotArrow)
        drawer.addDrawerListener(toggle)
        toggle.syncState()

        swipe = findViewById(R.id.swipe_refresh)
        swipe.setColorSchemeResources(R.color.burgundy)
        swipe.setOnRefreshListener { webView.reload() }

        webView = findViewById(R.id.webview)
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.databaseEnabled = true
        CookieManager.getInstance().setAcceptCookie(true)
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest
            ): Boolean {
                val url = request.url.toString()
                val host = request.url.host ?: ""
                // Payment gateways stay INSIDE the app's WebView: opening the
                // payment URL in an external browser strips the navigation
                // context (no referer from the shop), and the gateway rejects
                // it with "access from this domain is not allowed".
                // The chain is: shop -> zarinpal.com -> sep.shaparak.ir
                // (Shaparak switch) -> the card's bank PSP (*.shaparak.ir)
                // -> back to the shop, so every *.shaparak.ir host must stay
                // in-app too, or the payment page pops out to the browser.
                // Installment gateways: snapppay.ir and TorobPay
                // (torobpay.com / torob.com) likewise stay in-app (v1.6.39).
                return if (host == "aramis-beauty.ir" || host.endsWith(".aramis-beauty.ir")
                    || host.endsWith("zarinpal.com") || host.endsWith("snapppay.ir")
                    || host.endsWith("torobpay.com") || host.endsWith("torob.com")
                    || host == "shaparak.ir" || host.endsWith(".shaparak.ir")) {
                    // v1.6.21: record the tap for "دیده‌شده‌های اخیر"
                    // right away — the page-finish recording below
                    // stays as the second path.
                    maybeRecordProduct(url)
                    false // stay inside the app
                } else {
                    openExternal(url)
                    true
                }
            }

            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                swipe.isRefreshing = true
            }

            override fun onPageFinished(view: WebView, url: String) {
                swipe.isRefreshing = false
                checkLoginState()
                updateNotifyMenu()
                hideSplash()
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError
            ) {
                // Main-frame load failures only. Show the offline state when
                // there is no network, or the error itself is a connectivity
                // failure (unknown / host lookup / connect / I/O / timeout).
                if (request.isForMainFrame &&
                    (!isOnline() || error.errorCode in listOf(-1, -2, -6, -7, -8))
                ) {
                    showSplashOffline()
                }
            }
        }
        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                findViewById<ProgressBar>(R.id.splash_progress)?.progress = newProgress
            }
        }

        // Categories live on the site homepage, so the drawer has no
        // categories section (v1.6.9 fix: it was pushed below the fold
        // with no way to scroll to it).
        findViewById<View>(R.id.row_home).setOnClickListener {
            loadUrl(HOME_URL)
            drawer.closeDrawers()
        }
        findViewById<View>(R.id.row_cart).setOnClickListener {
            loadUrl(CART_URL)
            drawer.closeDrawers()
        }
        findViewById<View>(R.id.row_quiz).setOnClickListener {
            startActivity(Intent(this, QuizActivity::class.java))
            drawer.closeDrawers()
        }
        findViewById<View>(R.id.row_advisor).setOnClickListener {
            startActivity(Intent(this, ChatActivity::class.java))
            drawer.closeDrawers()
        }
        findViewById<View>(R.id.row_deals).setOnClickListener {
            startActivity(Intent(this, DealsActivity::class.java))
            drawer.closeDrawers()
        }
        // v1.6.32: the 7 fun rows (routine, lens guide, daily message,
        // lucky wheel, weather style, gift guide, occasions) were
        // removed from the drawer — they now live in the fun hub.
        findViewById<View>(R.id.row_fun_hub).setOnClickListener {
            startActivity(Intent(this, FunHubActivity::class.java))
            drawer.closeDrawers()
        }
        // v1.6.36: makeup tutorials — its own drawer row, above the
        // our-shop row.
        findViewById<View>(R.id.row_tutorials).setOnClickListener {
            startActivity(Intent(this, TutorialsActivity::class.java))
            drawer.closeDrawers()
        }
        // v1.6.37: our shop — its own drawer row, above the
        // voice-search and update rows.
        findViewById<View>(R.id.row_our_shop).setOnClickListener {
            startActivity(Intent(this, OurShopActivity::class.java))
            drawer.closeDrawers()
        }
        // v1.6.45: voice search — its own drawer row, directly above
        // the update row (which stays last).
        findViewById<View>(R.id.row_voice_search).setOnClickListener {
            startActivity(Intent(this, NewFeaturesActivity::class.java).putExtra("mode", "voice"))
            drawer.closeDrawers()
        }
        // v1.6.29: the drawer update row opens the update bottom
        // sheet (in both states — available and up to date).
        findViewById<View>(R.id.row_app_update).setOnClickListener {
            drawer.closeDrawers()
            openUpdateSheet()
        }

        val prefs = getSharedPreferences("aramis_prefs", MODE_PRIVATE)

        // App features group — collapsible header with a rotating
        // chevron, choice remembered in prefs. Default expanded on
        // first install.
        val featuresGroup = findViewById<View>(R.id.features_group)
        val featuresChevron = findViewById<ImageView>(R.id.features_chevron)
        fun setFeaturesExpanded(expanded: Boolean) {
            featuresGroup.visibility = if (expanded) View.VISIBLE else View.GONE
            featuresChevron.rotation = if (expanded) 180f else 0f
        }
        setFeaturesExpanded(prefs.getBoolean("drawer_features_expanded", true))
        findViewById<View>(R.id.features_header).setOnClickListener {
            val expanded = featuresGroup.visibility != View.VISIBLE
            featuresChevron.animate()
                .rotation(if (expanded) 180f else 0f)
                .setDuration(250).start()
            setFeaturesExpanded(expanded)
            prefs.edit().putBoolean("drawer_features_expanded", expanded).apply()
        }

        // Login / register buttons in the drawer header
        val header = findViewById<View>(R.id.drawer_header)
        headerView = header
        header.findViewById<Button>(R.id.btn_login).setOnClickListener {
            loadUrl(LOGIN_URL)
            drawer.closeDrawers()
        }
        header.findViewById<Button>(R.id.btn_register).setOnClickListener {
            loadUrl(REGISTER_URL)
            drawer.closeDrawers()
        }
        header.findViewById<Button>(R.id.btn_profile).setOnClickListener {
            loadUrl(PANEL_URL)
            drawer.closeDrawers()
        }

        // Re-check the login state every time the drawer opens, so the
        // header buttons are right even if the state changed without a
        // fresh page load in between. While the drawer is open the
        // content behind its frosted panel is really blurred (API 31+).
        drawer.addDrawerListener(object : DrawerLayout.DrawerListener {
            override fun onDrawerSlide(drawerView: View, slideOffset: Float) {}
            override fun onDrawerOpened(drawerView: View) {
                checkLoginState()
                setContentBlur(true)
            }
            override fun onDrawerClosed(drawerView: View) { setContentBlur(false) }
            override fun onDrawerStateChanged(newState: Int) {}
        })

        // Social links at the bottom of the drawer
        findViewById<View>(R.id.social_telegram).setOnClickListener {
            openExternal(TELEGRAM_URL)
        }
        findViewById<View>(R.id.social_rubika).setOnClickListener {
            openExternal(RUBIKA_URL)
        }
        findViewById<View>(R.id.social_instagram).setOnClickListener {
            openExternal(INSTAGRAM_URL)
        }
        // v1.6.2: Telegram-style press morph on the glass social circles.
        findViewById<View>(R.id.social_telegram).applyPressMorph()
        findViewById<View>(R.id.social_rubika).applyPressMorph()
        findViewById<View>(R.id.social_instagram).applyPressMorph()

        // Privacy policy (v1.6.3): Cafe Bazaar requires the full text
        // readable inside the app — opens the policy screen.
        findViewById<View>(R.id.row_privacy).setOnClickListener {
            startActivity(Intent(this, PrivacyPolicyActivity::class.java))
            drawer.closeDrawers()
        }

        // Installed version, shown at the bottom of the drawer
        findViewById<TextView>(R.id.drawer_version)?.text =
            "نسخه ${toFaDigits(currentVersionName())}"

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    drawer.isDrawerOpen(findViewById<View>(R.id.drawer_container)) ->
                        drawer.closeDrawers()
                    webView.canGoBack() -> webView.goBack()
                    else -> {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            }
        })

        val startUrl = intent?.data?.toString()?.takeIf {
            it.startsWith("https://aramis-beauty.ir/")
        } ?: HOME_URL
        if (savedInstanceState == null) {
            webView.loadUrl(startUrl)
        }

        // Animated launch splash: the logo fades/scales in over a gold
        // progress bar while the site loads; it fades out once the page
        // is ready (never later than 8s, so it can never trap the user).
        startSplash()

        // Push notifications: channel, topic subscription, permission.
        setupNotifications()

        // Check update.json for a newer version; shows the update dialog
        // only when one exists (silent when offline or already up to date).
        checkForUpdate()

        // v1.6.24: refresh the home-screen widget and check today's
        // occasions (the receiver dedupes, so this never double-notifies).
        AramisWidgetProvider.refreshAll(this)
        OccasionAlarmReceiver().checkToday(this)
    }

    // Push notifications (Firebase Cloud Messaging): create the channel,
    // join the "all" topic so console sends reach this device, and ask
    // for the runtime notification permission on Android 13+.
    private fun setupNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(
                NotificationChannel(
                    AramisMessagingService.CHANNEL_ID,
                    "اطلاع‌رسانی آرامیس بیوتی",
                    NotificationManager.IMPORTANCE_DEFAULT
                )
            )
        }
        FirebaseMessaging.getInstance().subscribeToTopic(AramisMessagingService.TOPIC_ALL)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(
                    this, Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    // Notification taps (and deep links) carry the shop URL in the intent;
    // load it when the activity is already running.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.data?.toString()?.takeIf {
            it.startsWith("https://aramis-beauty.ir/")
        }?.let { loadUrl(it) }
    }

    private fun startSplash() {
        val splash = findViewById<View>(R.id.splash_overlay) ?: return
        splashView = splash
        splashStartTime = SystemClock.uptimeMillis()
        val logo = findViewById<ImageView>(R.id.splash_logo)
        logo?.let {
            it.alpha = 0f
            it.scaleX = 0.92f
            it.scaleY = 0.92f
            it.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(700)
                .setInterpolator(DecelerateInterpolator()).start()
        }
        findViewById<TextView>(R.id.splash_text)?.let { text ->
            text.alpha = 0f
            text.animate().alpha(1f).setStartDelay(300).setDuration(500).start()
        }
        findViewById<Button>(R.id.splash_retry)?.setOnClickListener { retrySplashLoad() }
        if (!isOnline()) {
            showSplashOffline()
            return
        }
        splashHandler.postDelayed({ hideSplash() }, 8000)
    }

    private fun isOnline(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return true
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    // No-internet state on the launch screen: hide the loading UI, show the
    // warning + retry at the bottom, and keep the splash up until the user
    // retries (cancels any pending auto-hide).
    private fun showSplashOffline() {
        val splash = splashView ?: return
        splashOffline = true
        splashHandler.removeCallbacksAndMessages(null)
        splash.animate().cancel()
        splash.alpha = 1f
        splash.visibility = View.VISIBLE
        findViewById<View>(R.id.splash_progress)?.visibility = View.GONE
        findViewById<View>(R.id.splash_text)?.visibility = View.GONE
        findViewById<View>(R.id.splash_offline_box)?.visibility = View.VISIBLE
    }

    // Retry button: back to the loading state and reload the site.
    private fun retrySplashLoad() {
        val splash = splashView ?: return
        splashOffline = false
        splashHidden = false
        splashStartTime = SystemClock.uptimeMillis()
        findViewById<View>(R.id.splash_offline_box)?.visibility = View.GONE
        findViewById<ProgressBar>(R.id.splash_progress)?.let {
            it.visibility = View.VISIBLE
            it.progress = 0
        }
        findViewById<View>(R.id.splash_text)?.let {
            it.visibility = View.VISIBLE
            it.alpha = 1f
        }
        splashHandler.postDelayed({ hideSplash() }, 8000)
        webView.reload()
    }

    private fun hideSplash() {
        val splash = splashView ?: return
        if (splashHidden || splashOffline) return
        splashHidden = true
        // Let the intro animation be seen for at least 1.5s, then fade out.
        val elapsed = SystemClock.uptimeMillis() - splashStartTime
        val delay = (1500L - elapsed).coerceAtLeast(0L)
        splashHandler.postDelayed({
            splash.animate().alpha(0f).setDuration(400).withEndAction {
                splash.visibility = View.GONE
            }.start()
        }, delay)
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.toolbar_menu, menu)
        val searchItem = menu.findItem(R.id.action_search)
        val searchView = searchItem.actionView as SearchView
        searchView.queryHint = getString(R.string.search_hint)
        searchView.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
            override fun onQueryTextSubmit(query: String?): Boolean {
                val q = query?.trim()
                if (!q.isNullOrEmpty()) {
                    loadUrl(HOME_URL + "?search=" + URLEncoder.encode(q, "UTF-8"))
                }
                searchView.clearFocus()
                searchItem.collapseActionView()
                return true
            }
            override fun onQueryTextChange(newText: String?): Boolean = false
        })
        return true
    }

    // Detect whether the user is logged in to the shop and swap the drawer
    // header buttons accordingly. Two signals, either is enough: the
    // logged-in header carries a "خروج" (logout) link, and the header's
    // login link ("/login?backurl=") disappears once logged in. The footer
    // keeps a plain "/login" link either way, so only the backurl form is
    // used as the signal.
    private fun checkLoginState() {
        val currentUrl = try {
            webView.url
        } catch (_: Exception) {
            null
        } ?: return
        val host = try {
            android.net.Uri.parse(currentUrl).host ?: ""
        } catch (_: Exception) {
            ""
        }
        if (host != "aramis-beauty.ir" && !host.endsWith(".aramis-beauty.ir")) return
        webView.evaluateJavascript(
            "(function(){var h=document.body?document.body.innerHTML:'';return h.indexOf('خروج')!==-1||h.indexOf('login?backurl=')===-1;})()"
        ) { result -> updateAuthButtons(result == "true") }
    }

    // Swap the drawer header buttons by login state: logged in -> a single
    // "مشاهده پروفایل" button; logged out -> ورود / عضویت.
    private fun updateAuthButtons(loggedIn: Boolean) {
        val header = headerView ?: return
        header.findViewById<View>(R.id.auth_buttons_row)?.visibility =
            if (loggedIn) View.GONE else View.VISIBLE
        header.findViewById<View>(R.id.btn_profile)?.visibility =
            if (loggedIn) View.VISIBLE else View.GONE
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        val notifyItem = menu.findItem(R.id.action_notify)
        val id = currentProductId
        notifyItem?.isVisible = id != null && currentProductOutOfStock
        if (id != null) {
            notifyItem?.title =
                if (NotifyMe.isSubscribed(this, id)) "🔔 خبرت می‌کنم" else "🔔 خبرم کن"
        }
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_recent -> {
                startActivity(Intent(this, RecentActivity::class.java))
                true
            }
            R.id.action_home -> {
                loadUrl(HOME_URL)
                true
            }
            R.id.action_notify -> {
                currentProductId?.let { NotifyMe.toggle(this, it) }
                invalidateOptionsMenu()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    // v1.6.21: pull a product id out of a shop URL and record the
    // view for "دیده‌شده‌های اخیر". Recording is idempotent
    // (re-opening moves the product to the front), so calling it
    // both on tap and on page finish is safe.
    private fun maybeRecordProduct(url: String?) {
        val id = Regex("^https://aramis-beauty\\.ir/product/(\\d+)")
            .find(url?.trim() ?: return)
            ?.groupValues?.getOrNull(1)?.toIntOrNull() ?: return
        RecentViews.record(this, id)
    }

    // "خبرم کن": the toolbar bell is only visible on a product page
    // (https://aramis-beauty.ir/product/<id>) whose live stock check
    // says OUT of stock. In-stock pages never show it, and neither do
    // pages whose stock could not be confirmed (fetch failed) — the
    // bell only appears on a confirmed out-of-stock result.
    private fun updateNotifyMenu() {
        val url = try {
            webView.url
        } catch (_: Exception) {
            null
        } ?: return
        val match = Regex("^https://aramis-beauty\\.ir/product/(\\d+)")
            .find(url.trim())
        val id = match?.groupValues?.getOrNull(1)?.toIntOrNull()
        if (id != currentProductId) {
            currentProductId = id
            currentProductOutOfStock = false
            invalidateOptionsMenu()
            if (id != null) {
                // v1.6.11: record the product for "دیده‌شده‌های اخیر".
                RecentViews.record(this, id)
                val gen = ++notifyCheckGen
                Thread {
                    val live = LiveCheck.fetch(id)
                    runOnUiThread {
                        if (gen == notifyCheckGen && currentProductId == id) {
                            currentProductOutOfStock = live != null && !live.inStock
                            invalidateOptionsMenu()
                        }
                    }
                }.start()
            }
        }
    }

    // ---- In-app update (remote config -> Cafe Bazaar) ----
    //
    // v1.6.9: on every open, update.json is fetched from the repo (same
    // hosting as catalog.json). No APK is downloaded here — Bazaar
    // rejects REQUEST_INSTALL_PACKAGES, so updates come only from
    // Bazaar.
    // v1.6.29: the check ONLY refreshes the hamburger red dot and
    // the drawer's "به‌روزرسانی" row (update available, or
    // "به‌روز (X)" when current) — silently. There is NO popup on
    // app open any more (removed at Mahdi's call); the dot + row +
    // bottom sheet are the only update discovery path. The update
    // itself goes through Bazaar's official BazaarUpdater SDK from
    // the bottom sheet: its check confirms Bazaar really has the
    // update, then updateApplication hands off to Bazaar. A fetch
    // failure is silent: the app works normally. The update.json
    // "forced" flag is inert for now — nothing auto-opens.
    // v1.6.31: tapping the drawer's "به‌روزرسانی" row ALSO asks
    // Bazaar itself (getLastUpdateState) on every tap, so a
    // published update is still discovered when update.json is
    // unreachable (e.g. GitHub filtered in Iran). The on-open
    // check is unchanged: update.json only, no SDK call on open.

    private fun checkForUpdate() {
        Thread {
            val info = RemoteUpdate.fetch()
            pendingUpdateInfo = info
            val available = info != null &&
                info.latestVersionCode > currentVersionCode()
            // The hamburger dot + drawer row always reflect the check
            // result — even when up to date (row shows "به‌روز (X)").
            // Nothing else happens here: no popup, no nagging.
            runOnUiThread { updateUpdateRow(info, available) }
        }.start()
    }

    // v1.6.29: paints the hamburger red dot and the drawer update
    // row from the latest update.json result. Called on every open,
    // with or without an update available.
    private fun updateUpdateRow(info: RemoteUpdate.UpdateInfo?, available: Boolean) {
        updateDotArrow?.showDot = available
        val sub = findViewById<TextView>(R.id.row_app_update_sub) ?: return
        val dot = findViewById<View>(R.id.row_app_update_dot) ?: return
        dot.visibility = if (available) View.VISIBLE else View.GONE
        if (available && info != null) {
            val label = info.versionName.ifEmpty {
                info.latestVersionCode.toString()
            }
            sub.text = "نسخه‌ی جدید ${toFaDigits(label)}"
            sub.setTextColor(ContextCompat.getColor(this, R.color.deals_pink))
        } else {
            sub.text = "به‌روز (${toFaDigits(currentVersionName())})"
            sub.setTextColor(ContextCompat.getColor(this, R.color.gray_text))
        }
    }

    // v1.6.31: open the update bottom sheet from the drawer row.
    // Now ALSO asks Bazaar itself (BazaarUpdater SDK) on every tap:
    // update.json lives on GitHub, which may one day be filtered in
    // Iran — if it is unreachable, the SDK check is the only way
    // the user still learns about a published update. The two
    // checks run in parallel and the sheet opens once they settle,
    // or after ~8s with whatever arrived; a hung GitHub fetch or
    // a hung SDK callback never leaves the user staring at nothing.
    // Merge rule: available = update.json says so OR the SDK says
    // NeedUpdate. If the SDK errors, behaviour falls back exactly
    // to the old update.json path (Bazaar page when that fails too).
    private fun openUpdateSheet() {
        // Kick off the SDK check on every tap, even when update.json
        // is cached — the store is the authority on what is live.
        val latch = CountDownLatch(1)
        val sdkResult = arrayOfNulls<UpdateResult>(1)
        try {
            BazaarUpdater.getLastUpdateState(this, object : OnUpdateResult {
                override fun onResult(result: UpdateResult) {
                    sdkResult[0] = result
                    latch.countDown()
                }
            })
        } catch (_: Exception) {
            // The call itself threw (service binding failed) —
            // treat as no SDK answer; update.json decides alone.
            latch.countDown()
        }
        Thread {
            val started = SystemClock.uptimeMillis()
            val jsonInfo: RemoteUpdate.UpdateInfo? = pendingUpdateInfo
                ?: RemoteUpdate.fetch().also { if (it != null) pendingUpdateInfo = it }
            // Total tap-to-sheet budget ~8s: the SDK wait gets
            // whatever is left after the update.json fetch.
            val remaining = 8_000L - (SystemClock.uptimeMillis() - started)
            try {
                if (remaining > 0) latch.await(remaining, TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
                // Proceed with whatever arrived.
            }
            runOnUiThread { finishOpenUpdateSheet(jsonInfo, sdkResult[0]) }
        }.start()
    }

    // v1.6.31: merge the update.json result with the SDK result
    // from a drawer-row tap and show the sheet (or the old Bazaar
    // page fallback when neither check answered at all).
    private fun finishOpenUpdateSheet(
        jsonInfo: RemoteUpdate.UpdateInfo?,
        sdkResult: UpdateResult?
    ) {
        if (isFinishing || isDestroyed) return
        val sdkNeed = sdkResult as? UpdateResult.NeedUpdate
        val jsonAvailable = jsonInfo != null &&
            jsonInfo.latestVersionCode > currentVersionCode()
        val available = jsonAvailable || sdkNeed != null
        val merged: RemoteUpdate.UpdateInfo? = when {
            jsonInfo != null -> {
                // The SDK knows a newer code than update.json does
                // (json stale or flipped late): the SDK code wins,
                // with a generic message — the json name/message
                // belong to the older version.
                val sdkCode = sdkNeed?.getTargetVersionCode()?.toInt()
                if (sdkCode != null && sdkCode > jsonInfo.latestVersionCode) {
                    jsonInfo.copy(
                        latestVersionCode = sdkCode,
                        versionName = "",
                        message = "نسخه‌ی جدید آرامیس بیوتی در کافه بازار منتشر شده."
                    )
                } else jsonInfo
            }
            sdkNeed != null -> RemoteUpdate.UpdateInfo(
                // update.json unreachable, but Bazaar says an update
                // is live: show the new-version sheet anyway.
                latestVersionCode = sdkNeed.getTargetVersionCode().toInt(),
                versionName = "",
                message = "نسخه‌ی جدید آرامیس بیوتی در کافه بازار منتشر شده.",
                bazaarUrl = RemoteUpdate.DEFAULT_BAZAAR_URL,
                forced = false
            )
            sdkResult is UpdateResult.AlreadyUpdated -> RemoteUpdate.UpdateInfo(
                // Bazaar itself says we are current (and update.json
                // was unreachable): show the up-to-date sheet.
                latestVersionCode = currentVersionCode(),
                versionName = "",
                message = "",
                bazaarUrl = RemoteUpdate.DEFAULT_BAZAAR_URL,
                forced = false
            )
            else -> null
        }
        if (merged == null) {
            // Neither check answered: keep the old fallback.
            openExternal(RemoteUpdate.DEFAULT_BAZAAR_URL)
            return
        }
        // Keep the drawer row in sync with what the tap found, so a
        // store-found update lights the dot even when update.json
        // was unreachable.
        updateUpdateRow(merged, available)
        showUpdateSheet(merged)
    }

    // v1.6.29: the update bottom sheet (see bottom_sheet_update.xml
    // and the approved mockup). Two states: an update is available
    // (rocket, version pill, changelog from update.json, pink
    // "دانلود و نصب" button) or the app is up to date (same sheet,
    // "به‌روز هستید", no download button). The sheet is light cream
    // on purpose — the DayNight theme would make it near-black on a
    // dark-mode phone while every label is dark burgundy.
    // v1.6.34: the sheet also shows the Auto Update state when
    // Bazaar reports it (button when DISABLED, quiet line when
    // ENABLED, nothing when NOT_SUPPORTED) — best effort, never
    // blocking the sheet.
    private fun showUpdateSheet(info: RemoteUpdate.UpdateInfo) {
        if (isFinishing || isDestroyed) return
        updateSheet?.dismiss()
        val available = info.latestVersionCode > currentVersionCode()
        val dialog = BottomSheetDialog(this)
        updateSheet = dialog
        val view = layoutInflater.inflate(R.layout.bottom_sheet_update, null)
        val title = view.findViewById<TextView>(R.id.update_sheet_title)
        val versionPill = view.findViewById<TextView>(R.id.update_sheet_version)
        val message = view.findViewById<TextView>(R.id.update_sheet_message)
        val status = view.findViewById<TextView>(R.id.update_sheet_status)
        val downloadBtn = view.findViewById<Button>(R.id.btn_update_download)
        val caption = view.findViewById<TextView>(R.id.update_sheet_caption)
        if (available) {
            val label = info.versionName.ifEmpty {
                info.latestVersionCode.toString()
            }
            title.text = "نسخه‌ی جدید رسید!"
            versionPill.text = "نسخه ${toFaDigits(label)}"
            message.text = info.message.trim().take(400)
            downloadBtn.visibility = View.VISIBLE
            caption.text = "بدون خروج از برنامه؛ دانلود و نصب با کافه بازار انجام می‌شود"
        } else {
            title.text = "به‌روز هستید"
            versionPill.text = "نسخه ${toFaDigits(currentVersionName())}"
            message.text = "شما آخرین نسخه‌ی آرامیس بیوتی را دارید."
            downloadBtn.visibility = View.GONE
            caption.text = "نسخه‌ی فعلی: ${toFaDigits(currentVersionName())}"
        }
        status.visibility = View.GONE
        // v1.6.34: Auto Update state (BazaarUpdater SDK 1.2.0).
        // Best effort only — any failure leaves the sheet exactly
        // as before: DISABLED shows the "فعال‌سازی آپدیت خودکار"
        // button (opens Bazaar's settings page for this app; the
        // user flips the switch there, the app cannot enable it
        // silently), ENABLED shows a quiet line, NOT_SUPPORTED
        // shows nothing extra. Runs in both sheet states (update
        // available and up-to-date) because the sheet opens from
        // the drawer row either way.
        val autoBtn = view.findViewById<TextView>(R.id.btn_update_auto)
        val autoState = view.findViewById<TextView>(R.id.update_sheet_auto_state)
        autoBtn.setOnClickListener {
            try {
                BazaarAutoUpdater.enableAutoUpdate(this)
            } catch (_: Exception) {
                // Opening Bazaar's settings failed — stay in the
                // sheet, nothing to report.
            }
        }
        try {
            // Object expression (not a SAM lambda): OnAutoUpdateResult
            // is a plain Kotlin interface, like OnUpdateResult.
            BazaarAutoUpdater.getLastAutoUpdateState(this, object : OnAutoUpdateResult {
                override fun onResult(result: AutoUpdateResult) {
                    runOnUiThread {
                        if (isFinishing || isDestroyed || updateSheet !== dialog) return@runOnUiThread
                        when (result.getState()) {
                            AutoUpdateState.DISABLED -> {
                                autoBtn.visibility = View.VISIBLE
                                autoState.visibility = View.GONE
                            }
                            AutoUpdateState.ENABLED -> {
                                autoBtn.visibility = View.GONE
                                autoState.visibility = View.VISIBLE
                            }
                            AutoUpdateState.NOT_SUPPORTED -> {
                                autoBtn.visibility = View.GONE
                                autoState.visibility = View.GONE
                            }
                        }
                    }
                }
            })
        } catch (_: Exception) {
            // Auto Update check unavailable — sheet as before.
        }
        downloadBtn.setOnClickListener {
            // Confirm with Bazaar itself that the update really exists
            // for this exact package + signature before handing off.
            // The SDK exposes no download progress, so the sheet only
            // ever shows state text — never a fake percentage.
            downloadBtn.isEnabled = false
            status.visibility = View.VISIBLE
            status.text = "در حال بررسی بازار…"
            try {
                // Object expression (not a SAM lambda): OnUpdateResult
                // is a plain Kotlin interface, so a lambda would not
                // compile against it.
                BazaarUpdater.getLastUpdateState(this, object : OnUpdateResult {
                    override fun onResult(result: UpdateResult) {
                        runOnUiThread { onBazaarUpdateState(result, info, dialog) }
                    }
                })
            } catch (_: Exception) {
                openExternal(info.bazaarUrl)
                dialog.dismiss()
            }
        }
        // v1.6.29: the update.json "forced" flag is inert for now —
        // the sheet is always dismissible (drag down / back / tap
        // outside), even for a forced update. Nothing auto-opens.
        dialog.setCancelable(true)
        dialog.setCanceledOnTouchOutside(true)
        dialog.setOnShowListener {
            // The dialog's own container (design_bottom_sheet) also
            // gets the light background explicitly — the sheet layout's
            // background alone does not cover the container's rounded
            // corners, and the container follows the DayNight theme.
            dialog.findViewById<View>(
                com.google.android.material.R.id.design_bottom_sheet
            )?.let { sheetView ->
                sheetView.background = ContextCompat.getDrawable(
                    this, R.drawable.bottom_sheet_light_bg
                )
            }
        }
        dialog.setContentView(view)
        dialog.setOnDismissListener { updateSheet = null }
        dialog.show()
    }

    // v1.6.29: result of Bazaar's own update check (bound service,
    // no UI of its own). NeedUpdate hands off to Bazaar's updater;
    // anything else falls back to the Bazaar page or stays in the
    // sheet with an honest status line.
    private fun onBazaarUpdateState(
        result: UpdateResult,
        info: RemoteUpdate.UpdateInfo,
        dialog: BottomSheetDialog
    ) {
        if (isFinishing || isDestroyed) return
        val status = dialog.findViewById<TextView>(R.id.update_sheet_status)
        val downloadBtn = dialog.findViewById<Button>(R.id.btn_update_download)
        when (result) {
            is UpdateResult.NeedUpdate -> {
                try {
                    BazaarUpdater.updateApplication(this)
                    dialog.dismiss()
                } catch (_: Exception) {
                    openExternal(info.bazaarUrl)
                    dialog.dismiss()
                }
            }
            UpdateResult.AlreadyUpdated -> {
                // update.json flipped before the Bazaar listing went
                // live (or vice versa) — say so, keep the sheet open.
                status?.visibility = View.VISIBLE
                status?.text = "نسخه‌ی جدید هنوز در بازار منتشر نشده؛ کمی بعد دوباره امتحان کنید."
                downloadBtn?.isEnabled = true
            }
            is UpdateResult.Error -> {
                // Bazaar not installed, or its service unreachable —
                // fall back to the Bazaar page, the old behaviour.
                openExternal(info.bazaarUrl)
                dialog.dismiss()
            }
        }
    }

    private fun currentVersionCode(): Int {
        return try {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, 0).versionCode
        } catch (_: Exception) {
            0
        }
    }

    private fun currentVersionName(): String {
        return try {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, 0).versionName ?: "0.0.0"
        } catch (_: Exception) {
            "0.0.0"
        }
    }

    private fun toFaDigits(s: String): String {
        val fa = charArrayOf('۰', '۱', '۲', '۳', '۴', '۵', '۶', '۷', '۸', '۹')
        return s.map { if (it in '0'..'9') fa[it - '0'] else it }.joinToString("")
    }

    // Real backdrop blur while the drawer is open (API 31+): the content
    // behind the frosted drawer panel is blurred; cleared on close so
    // the WebView is never left blurred.
    private fun setContentBlur(blur: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val content = findViewById<View>(R.id.main_content) ?: return
        try {
            content.setRenderEffect(
                if (blur) RenderEffect.createBlurEffect(18f, 18f, Shader.TileMode.CLAMP)
                else null
            )
        } catch (_: Exception) {
            // RenderEffect unsupported on this device; the drawer scrim
            // and its frosted fill still apply.
        }
    }

    private fun loadUrl(url: String) {
        webView.loadUrl(url)
    }

    private fun openExternal(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Exception) {
            // No app can handle it; ignore.
        }
    }

    override fun onDestroy() {
        updateSheet?.dismiss()
        webView.destroy()
        super.onDestroy()
    }
}
