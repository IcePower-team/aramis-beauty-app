package ir.aramisbeauty.app

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatButton
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.WindowCompat
import coil.load
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.FloatBuffer
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * v1.6.16: "جستجو با عکس" — find a product from a photo.
 *
 * How it works: the user takes a photo or picks one from the gallery.
 * A CLIP ViT-B/32 vision model (quantized, ~89MB, downloaded once from
 * the app's GitHub release and cached) embeds the photo on-device with
 * ONNX Runtime — no server, no API key, no cost — and the embedding is
 * compared against visual_index.json (one 512-dim vector per product
 * photo, built offline, refreshed like catalog.json). The best match
 * is shown big when it is in stock ("محصول پیدا شد"); otherwise the
 * closest in-stock products are shown as "محصولات مرتبط".
 *
 * Accuracy was tested on real product photos before building: the
 * quantized CLIP-B/32 ranked a simulated "outside photo" top-1
 * correctly twice (scores 0.84 / 0.95), while the small MobileCLIP
 * models got one of the two wrong — that is why the 89MB model was
 * chosen over the 12MB one. EXACT_THRESHOLD (0.72) sits between the
 * true-match scores and the best wrong-match score (0.67) in that test.
 */
class PhotoSearchActivity : AppCompatActivity() {

    companion object {
        private const val MODEL_URL =
            "https://github.com/IcePower-team/aramis-beauty-app/releases/download/v1.6.16/clip_vision_quantized.onnx"
        private const val MODEL_NAME = "clip_vision_quantized.onnx"
        private const val MODEL_SIZE = 89117001L
        private const val EXACT_THRESHOLD = 0.72f
        private const val TOP_CANDIDATES = 12
        private const val MAX_RELATED = 8
    }

    private val handler = Handler(Looper.getMainLooper())
    private var quizFont: Typeface? = null
    private var quizFontBold: Typeface? = null

    private lateinit var content: LinearLayout
    private lateinit var statusText: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var downloadButton: AppCompatButton
    private lateinit var cameraButton: AppCompatButton
    private lateinit var galleryButton: AppCompatButton
    private lateinit var previewCard: LinearLayout
    private lateinit var previewImage: ImageView
    private lateinit var resultsHolder: LinearLayout

    private var ortSession: OrtSession? = null
    private var visualIndex: VisualIndex.Index? = null
    private var byId: Map<Int, Catalog.ShopProduct> = emptyMap()
    private var modelReady = false
    private var searching = false
    private var downloading = false
    private var photoUri: Uri? = null

    private val pickImage =
        registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) onPhotoChosen(uri)
        }
    private val takePhoto =
        registerForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
            if (ok) photoUri?.let { onPhotoChosen(it) }
        }
    private val requestCamera =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) launchCamera()
            else setStatus("برای گرفتن عکس، دسترسی به دوربین لازم است.")
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_photo_search)
        supportActionBar?.hide()
        window.statusBarColor = Color.parseColor("#FDF6F0")
        WindowCompat.getInsetsController(window, window.decorView)
            .isAppearanceLightStatusBars = true
        quizFont = ResourcesCompat.getFont(this, R.font.vazirmatn)
        quizFontBold = ResourcesCompat.getFont(this, R.font.vazirmatn_bold)

        content = findViewById(R.id.photo_content)
        findViewById<View>(R.id.photo_close).setOnClickListener { finish() }

        var list: List<Catalog.ShopProduct> = Catalog.products
        RemoteCatalog.loadCached(this)?.let { list = Catalog.merge(it) }
        byId = list.associateBy { it.id }

        buildButtonsCard()
        buildStatusViews()
        buildPreviewCard()
        resultsHolder = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        }
        content.addView(resultsHolder)

        Thread { prepare() }.start()
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            ortSession?.close()
        } catch (_: Exception) {
        }
    }

    // ---- UI construction -------------------------------------------------

    private fun buildButtonsCard() {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(
                this@PhotoSearchActivity, R.drawable.lens_card_bg
            )
            elevation = dp(3).toFloat()
            setPadding(dp(14), dp(16), dp(14), dp(16))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        cameraButton = AppCompatButton(this).apply {
            text = "گرفتن عکس"
            background = ContextCompat.getDrawable(
                this@PhotoSearchActivity, R.drawable.lens_cta_button
            )
            backgroundTintList = null
            setTextColor(Color.WHITE)
            textSize = 15f
            typeface = quizFontBold
            isAllCaps = false
            setCompoundDrawablesRelativeWithIntrinsicBounds(
                R.drawable.ic_camera_white, 0, 0, 0
            )
            compoundDrawablePadding = dp(8)
            isEnabled = false
            alpha = 0.5f
            layoutParams = LinearLayout.LayoutParams(
                0, dp(52), 1f
            ).apply {
                marginStart = dp(3)
                marginEnd = dp(3)
            }
            setOnClickListener {
                if (ContextCompat.checkSelfPermission(
                        this@PhotoSearchActivity, Manifest.permission.CAMERA
                    ) == PackageManager.PERMISSION_GRANTED
                ) {
                    launchCamera()
                } else {
                    requestCamera.launch(Manifest.permission.CAMERA)
                }
            }
        }
        galleryButton = AppCompatButton(this).apply {
            text = "انتخاب از گالری"
            background = ContextCompat.getDrawable(
                this@PhotoSearchActivity, R.drawable.quiz_option_default
            )
            setTextColor(ContextCompat.getColor(this@PhotoSearchActivity, R.color.burgundy_dark))
            textSize = 15f
            typeface = quizFontBold
            isAllCaps = false
            setCompoundDrawablesRelativeWithIntrinsicBounds(
                R.drawable.ic_gallery, 0, 0, 0
            )
            compoundDrawablePadding = dp(8)
            isEnabled = false
            alpha = 0.5f
            layoutParams = LinearLayout.LayoutParams(
                0, dp(52), 1f
            ).apply {
                marginStart = dp(3)
                marginEnd = dp(3)
            }
            setOnClickListener {
                pickImage.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            }
        }
        row.addView(cameraButton)
        row.addView(galleryButton)
        card.addView(row)
        content.addView(card)

        downloadButton = AppCompatButton(this).apply {
            text = "دانلود مدل هوش مصنوعی (۸۹ مگابایت)"
            background = ContextCompat.getDrawable(
                this@PhotoSearchActivity, R.drawable.lens_cta_button
            )
            backgroundTintList = null
            setTextColor(Color.WHITE)
            textSize = 15f
            typeface = quizFontBold
            isAllCaps = false
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48)
            ).apply { topMargin = dp(12) }
            setOnClickListener { Thread { downloadModel() }.start() }
        }
        content.addView(downloadButton)
    }

    private fun buildStatusViews() {
        statusText = TextView(this).apply {
            setTextColor(ContextCompat.getColor(this@PhotoSearchActivity, R.color.gray_text))
            textSize = 13f
            typeface = quizFont
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(12)
                bottomMargin = dp(4)
            }
        }
        content.addView(statusText)
        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        content.addView(progressBar)
    }

    private fun buildPreviewCard() {
        previewCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ContextCompat.getDrawable(
                this@PhotoSearchActivity, R.drawable.lens_card_bg
            )
            elevation = dp(3).toFloat()
            setPadding(dp(14), dp(14), dp(14), dp(14))
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        }
        previewImage = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(96), dp(96))
            background = ContextCompat.getDrawable(
                this@PhotoSearchActivity, R.drawable.quiz_image_bg
            )
            clipToOutline = true
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        val label = TextView(this).apply {
            text = "عکس شما"
            setTextColor(ContextCompat.getColor(this@PhotoSearchActivity, R.color.burgundy_dark))
            textSize = 14f
            typeface = quizFontBold
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(12) }
        }
        previewCard.addView(previewImage)
        previewCard.addView(label)
        content.addView(previewCard)
    }

    private fun setStatus(text: String) {
        statusText.text = text
    }

    // ---- Model + index preparation ---------------------------------------

    private fun modelFile(): File = File(File(filesDir, "models"), MODEL_NAME)

    private fun prepare() {
        val file = modelFile()
        if (!file.exists() || file.length() != MODEL_SIZE) {
            handler.post { showDownloadState() }
            return
        }
        handler.post { setStatus("در حال آماده‌سازی مدل هوش مصنوعی...") }
        val session = loadSession(file)
        if (session == null) {
            file.delete()
            handler.post {
                showDownloadState()
                setStatus("مدل خراب دانلود شده بود — دوباره دانلودش کن.")
            }
            return
        }
        ortSession = session
        val index = VisualIndex.loadCached(this) ?: VisualIndex.fetch(this)
        if (index == null) {
            handler.post {
                setStatus("فهرست محصولات دانلود نشد — اینترنت را چک کن و دوباره وارد شو.")
            }
            return
        }
        visualIndex = index
        handler.post { setReady() }
    }

    private fun showDownloadState() {
        setStatus(
            "برای جستجو با عکس، اول مدل هوش مصنوعی (۸۹ مگابایت) یک‌بار دانلود می‌شود — " +
                "بعد از آن همه‌چیز روی گوشی انجام می‌شود."
        )
        downloadButton.visibility = View.VISIBLE
        progressBar.visibility = View.GONE
        setButtonsEnabled(false)
    }

    private fun setReady() {
        modelReady = true
        downloadButton.visibility = View.GONE
        progressBar.visibility = View.GONE
        setStatus("مدل آماده‌ست — عکس بگیر یا از گالری انتخاب کن.")
        setButtonsEnabled(true)
    }

    private fun setButtonsEnabled(enabled: Boolean) {
        cameraButton.isEnabled = enabled
        galleryButton.isEnabled = enabled
        cameraButton.alpha = if (enabled) 1f else 0.5f
        galleryButton.alpha = if (enabled) 1f else 0.5f
    }

    private fun loadSession(file: File): OrtSession? {
        return try {
            val env = OrtEnvironment.getEnvironment()
            env.createSession(file.absolutePath, OrtSession.SessionOptions())
        } catch (_: Exception) {
            null
        }
    }

    private fun downloadModel() {
        if (downloading) return
        downloading = true
        handler.post {
            downloadButton.visibility = View.GONE
            progressBar.visibility = View.VISIBLE
            progressBar.progress = 0
            setStatus("در حال دانلود مدل هوش مصنوعی...")
            setButtonsEnabled(false)
        }
        var ok = false
        try {
            val conn = URL(MODEL_URL).openConnection() as HttpURLConnection
            conn.connectTimeout = 15_000
            conn.readTimeout = 60_000
            conn.setRequestProperty("User-Agent", "AramisBeautyApp")
            if (conn.responseCode == 200) {
                val total = conn.contentLengthLong
                val dir = File(filesDir, "models").apply { mkdirs() }
                val tmp = File(dir, "$MODEL_NAME.tmp")
                var read = 0L
                conn.inputStream.use { input ->
                    FileOutputStream(tmp).use { out ->
                        val buf = ByteArray(8192)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            read += n
                            if (total > 0) {
                                val pct = (read * 100 / total).toInt()
                                handler.post { progressBar.progress = pct }
                            }
                        }
                    }
                }
                if (tmp.length() == MODEL_SIZE) {
                    tmp.renameTo(modelFile())
                    ok = true
                } else {
                    tmp.delete()
                }
            }
        } catch (_: Exception) {
            ok = false
        }
        downloading = false
        if (ok) {
            handler.post { setStatus("مدل دانلود شد — در حال آماده‌سازی...") }
            Thread { prepare() }.start()
        } else {
            handler.post {
                progressBar.visibility = View.GONE
                setStatus("دانلود کامل نشد — دوباره تلاش کن.")
                downloadButton.visibility = View.VISIBLE
            }
        }
    }

    // ---- Photo capture / picking ------------------------------------------

    private fun launchCamera() {
        try {
            val dir = File(cacheDir, "camera").apply { mkdirs() }
            val file = File(dir, "photo.jpg")
            val uri = FileProvider.getUriForFile(
                this, "ir.aramisbeauty.app.fileprovider", file
            )
            photoUri = uri
            takePhoto.launch(uri)
        } catch (_: Exception) {
            setStatus("دوربین باز نشد — از گالری انتخاب کن.")
        }
    }

    private fun onPhotoChosen(uri: Uri) {
        if (!modelReady) {
            setStatus("صبر کن تا مدل آماده شود.")
            return
        }
        if (searching) return
        photoUri = uri
        previewCard.visibility = View.VISIBLE
        previewImage.load(uri) {
            crossfade(true)
            placeholder(R.drawable.quiz_image_bg)
            error(R.drawable.quiz_image_bg)
        }
        resultsHolder.removeAllViews()
        searching = true
        setStatus("در حال جستجو...")
        Thread { runSearch(uri) }.start()
    }

    // ---- Search ------------------------------------------------------------

    private fun decodeBitmap(uri: Uri): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
            var sample = 1
            while (maxDim / sample > 1024) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * CLIP preprocessing, exactly like the offline index build: resize
     * shortest edge to 224, center crop 224, mean/std normalize.
     */
    private fun preprocess(bitmap: Bitmap): FloatArray {
        val scale = 224f / min(bitmap.width, bitmap.height)
        val scaled = Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * scale).roundToInt(),
            (bitmap.height * scale).roundToInt(),
            true
        )
        val x = (scaled.width - 224) / 2
        val y = (scaled.height - 224) / 2
        val cropped = Bitmap.createBitmap(scaled, x, y, 224, 224)
        val pixels = IntArray(224 * 224)
        cropped.getPixels(pixels, 0, 224, 0, 0, 224, 224)
        val mean = floatArrayOf(0.48145466f, 0.4578275f, 0.40821073f)
        val std = floatArrayOf(0.26862954f, 0.26130258f, 0.27577711f)
        val input = FloatArray(3 * 224 * 224)
        for (i in pixels.indices) {
            val p = pixels[i]
            val r = ((p shr 16) and 0xFF) / 255f
            val g = ((p shr 8) and 0xFF) / 255f
            val b = (p and 0xFF) / 255f
            input[i] = (r - mean[0]) / std[0]
            input[224 * 224 + i] = (g - mean[1]) / std[1]
            input[2 * 224 * 224 + i] = (b - mean[2]) / std[2]
        }
        return input
    }

    private fun embed(bitmap: Bitmap, session: OrtSession): FloatArray? {
        return try {
            val input = preprocess(bitmap)
            val env = OrtEnvironment.getEnvironment()
            val tensor = OnnxTensor.createTensor(
                env, FloatBuffer.wrap(input), longArrayOf(1, 3, 224, 224)
            )
            tensor.use {
                val result = session.run(mapOf(session.inputNames.first() to it))
                result.use {
                    val out = (it[0].value as Array<FloatArray>)[0]
                    var norm = 0f
                    for (v in out) norm += v * v
                    norm = sqrt(norm)
                    FloatArray(out.size) { i -> out[i] / norm }
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun runSearch(uri: Uri) {
        val bitmap = decodeBitmap(uri)
        val session = ortSession
        val index = visualIndex
        if (bitmap == null || session == null || index == null) {
            handler.post {
                searching = false
                setStatus("عکس خوانده نشد — یک عکس دیگر انتخاب کن.")
            }
            return
        }
        val query = embed(bitmap, session)
        if (query == null) {
            handler.post {
                searching = false
                setStatus("جستجو انجام نشد — دوباره تلاش کن.")
            }
            return
        }
        val ranked = index.search(query, TOP_CANDIDATES)
        // Live stock check for the top candidates, like the lens guide.
        val pool = Executors.newFixedThreadPool(4)
        val liveById = try {
            val futures = ranked.map { (id, _) ->
                id to pool.submit<LiveCheck.LiveInfo?> { LiveCheck.fetch(id) }
            }
            futures.mapNotNull { (id, future) ->
                val info = try {
                    future.get(8, TimeUnit.SECONDS)
                } catch (e: Exception) {
                    null
                }
                if (info == null) null else id to info
            }.toMap()
        } finally {
            pool.shutdown()
        }
        handler.post {
            searching = false
            renderResults(ranked, liveById)
        }
    }

    // ---- Results -----------------------------------------------------------

    private data class Hit(
        val product: Catalog.ShopProduct,
        val score: Float,
        val live: LiveCheck.LiveInfo?
    ) {
        val inStock: Boolean get() = live?.inStock ?: product.inStock
        val displayName: String get() = live?.name ?: product.name
        val displayPrice: Int get() = live?.priceToman ?: product.priceToman
    }

    private fun renderResults(
        ranked: List<Pair<Int, Float>>,
        liveById: Map<Int, LiveCheck.LiveInfo>
    ) {
        resultsHolder.removeAllViews()
        if (ranked.isEmpty()) {
            setStatus("چیزی پیدا نشد — یک عکس واضح‌تر بگیر.")
            return
        }
        val hits = ranked.mapNotNull { (id, score) ->
            byId[id]?.let { Hit(it, score, liveById[id]) }
        }
        if (hits.isEmpty()) {
            setStatus("چیزی پیدا نشد — یک عکس واضح‌تر بگیر.")
            return
        }
        val top = hits[0]
        val exact = top.score >= EXACT_THRESHOLD
        var heroShown = false
        if (exact && top.inStock) {
            resultsHolder.addView(heroCard(top))
            heroShown = true
            setStatus("")
        } else {
            val note = TextView(this).apply {
                text = if (exact) {
                    "دقیق‌ترین تطابق (${top.displayName}) فعلاً ناموجوده — شبیه‌ترین‌های موجود:"
                } else {
                    "محصول دقیق پیدا نشد — شبیه‌ترین‌ها:"
                }
                setTextColor(ContextCompat.getColor(this@PhotoSearchActivity, R.color.gray_text))
                textSize = 13f
                typeface = quizFont
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
            }
            resultsHolder.addView(note)
            setStatus("")
        }
        val related = hits
            .drop(if (heroShown) 1 else 0)
            .filter { it.inStock }
            .take(MAX_RELATED)
        if (related.isNotEmpty()) {
            resultsHolder.addView(relatedTitle())
            resultsHolder.addView(relatedGrid(related))
        } else if (!heroShown) {
            // Nothing in stock among the top hits — show the closest
            // ones anyway, marked ناموجود.
            resultsHolder.addView(relatedTitle())
            resultsHolder.addView(relatedGrid(hits.take(4)))
        }
    }

    private fun relatedTitle(): TextView =
        TextView(this).apply {
            text = "محصولات مرتبط"
            setTextColor(ContextCompat.getColor(this@PhotoSearchActivity, R.color.burgundy_dark))
            textSize = 15f
            typeface = quizFontBold
            gravity = Gravity.START
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(16)
                bottomMargin = dp(12)
            }
        }

    /** The mockup's hero card: pink-bordered, label inside, glossy photo
     * + name/price/match, then the full-width pink CTA. */
    private fun heroCard(hit: Hit): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(
                this@PhotoSearchActivity, R.drawable.lens_result_card_bg
            )
            elevation = dp(3).toFloat()
            setPadding(dp(16), dp(14), dp(16), dp(16))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            isClickable = true
            isFocusable = true
            setOnClickListener { openProduct(hit.product.url) }
        }
        val label = TextView(this).apply {
            text = "محصول پیدا شد"
            setTextColor(ContextCompat.getColor(this@PhotoSearchActivity, R.color.deals_pink))
            textSize = 13f
            typeface = quizFontBold
            gravity = Gravity.START
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        card.addView(label)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val photo = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(88), dp(88))
            background = ContextCompat.getDrawable(
                this@PhotoSearchActivity, R.drawable.quiz_image_bg
            )
            clipToOutline = true
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        photo.load(hit.product.imageUrl) {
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
            text = hit.displayName
            setTextColor(ContextCompat.getColor(this@PhotoSearchActivity, R.color.burgundy_dark))
            textSize = 16f
            typeface = quizFontBold
            maxLines = 2
        }
        val price = TextView(this).apply {
            text = formatPrice(hit.displayPrice)
            setTextColor(ContextCompat.getColor(this@PhotoSearchActivity, R.color.burgundy_dark))
            textSize = 16f
            typeface = quizFontBold
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        }
        val match = TextView(this).apply {
            text = "تطابق ${faDigits("%.0f".format(Locale.US, hit.score * 100))}٪"
            setTextColor(ContextCompat.getColor(this@PhotoSearchActivity, R.color.gray_text))
            textSize = 12f
            typeface = quizFont
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(2) }
        }
        middle.addView(name)
        middle.addView(price)
        middle.addView(match)
        row.addView(photo)
        row.addView(middle)
        card.addView(row)
        val cta = AppCompatButton(this).apply {
            text = "مشاهده محصول"
            background = ContextCompat.getDrawable(
                this@PhotoSearchActivity, R.drawable.lens_cta_button
            )
            backgroundTintList = null
            setTextColor(Color.WHITE)
            textSize = 15f
            typeface = quizFontBold
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48)
            ).apply { topMargin = dp(12) }
            setOnClickListener { openProduct(hit.product.url) }
        }
        card.addView(cta)
        return card
    }

    /** Two-column grid of small product cards. */
    private fun relatedGrid(hits: List<Hit>): LinearLayout {
        val grid = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        var i = 0
        while (i < hits.size) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }
            for (k in 0 until 2) {
                if (i + k >= hits.size) break
                row.addView(relatedCard(hits[i + k]))
            }
            grid.addView(row)
            i += 2
        }
        return grid
    }

    private fun relatedCard(hit: Hit): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(
                this@PhotoSearchActivity, R.drawable.quiz_card_bg
            )
            elevation = dp(2).toFloat()
            setPadding(dp(10), dp(10), dp(10), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
            ).apply {
                marginStart = dp(4)
                marginEnd = dp(4)
                bottomMargin = dp(8)
            }
            isClickable = true
            isFocusable = true
            setOnClickListener { openProduct(hit.product.url) }
        }
        val photo = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(120)
            )
            background = ContextCompat.getDrawable(
                this@PhotoSearchActivity, R.drawable.quiz_image_bg
            )
            clipToOutline = true
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        photo.load(hit.product.imageUrl) {
            crossfade(true)
            placeholder(R.drawable.quiz_image_bg)
            error(R.drawable.quiz_image_bg)
        }
        val name = TextView(this).apply {
            text = hit.displayName
            setTextColor(ContextCompat.getColor(this@PhotoSearchActivity, R.color.burgundy_dark))
            textSize = 12.5f
            typeface = quizFontBold
            maxLines = 2
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        val price = TextView(this).apply {
            text = formatPrice(hit.displayPrice)
            setTextColor(ContextCompat.getColor(this@PhotoSearchActivity, R.color.burgundy_dark))
            textSize = 12.5f
            typeface = quizFontBold
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(2) }
        }
        card.addView(photo)
        card.addView(name)
        card.addView(price)
        if (!hit.inStock) {
            val badge = TextView(this).apply {
                text = "ناموجود"
                setTextColor(Color.parseColor("#C62828"))
                textSize = 12f
                typeface = quizFont
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(2) }
            }
            card.addView(badge)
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

    private fun faDigits(s: String): String =
        s.map { c ->
            if (c in '0'..'9') "۰۱۲۳۴۵۶۷۸۹"[c - '0'] else c
        }.joinToString("")

    private fun formatPrice(toman: Int): String {
        val grouped = String.format(Locale.US, "%,d", toman)
        return "${faDigits(grouped)} تومان"
    }
}
