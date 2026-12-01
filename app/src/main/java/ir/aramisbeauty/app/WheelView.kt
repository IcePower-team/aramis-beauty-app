package ir.aramisbeauty.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import androidx.core.content.res.ResourcesCompat
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * v1.6.18: the lucky wheel, rebuilt to match the approved mockup —
 * glossy slices (light pooling at the hub, fading out, same
 * lighten-toward-white radial math as the lens swatches), a layered
 * gold ring with sparkle dots, white separators and tangential
 * labels. The wheel itself never decides anything — the server rolls
 * the segment and the activity animates [rotation] so that slice
 * lands on the pointer. The top-left sheen is NOT drawn here: it
 * lives in a separate overlay View (wheel_gloss) so it stays put
 * while the wheel rotates.
 */
class WheelView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    data class Slice(val label: String, val color: Int)

    var slices: List<Slice> = emptyList()
        set(value) {
            field = value
            invalidate()
        }

    private val slicePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val glossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val ringBasePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#A67C1A")
    }
    private val ringMidPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#C9A227")
    }
    private val ringHiPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#F6D98A")
    }
    private val sparklePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#FFF3C4")
    }
    private val sepPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
        strokeWidth = 2f * resources.displayMetrics.density
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#3A2A2E")
        textSize = 13f * resources.displayMetrics.density
        textAlign = Paint.Align.CENTER
        typeface = ResourcesCompat.getFont(context, R.font.vazirmatn)
            ?: android.graphics.Typeface.DEFAULT
    }

    // Cached hub gloss, rebuilt only when the view size changes.
    private var innerGloss: Shader? = null
    private var glossW = 0
    private var glossH = 0
    private val starPath = Path()

    // Fixed sparkle positions on the ring (degrees, pointer at 270
    // is kept clear).
    private val sparkleAngles = floatArrayOf(
        10f, 45f, 80f, 115f, 150f, 185f, 220f, 300f, 335f
    )

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (slices.isEmpty()) return
        val density = resources.displayMetrics.density
        val cx = width / 2f
        val cy = height / 2f
        val outer = min(width, height) / 2f - 2f * density
        val ringW = 13f * density
        val r = outer - ringW
        val ringC = r + ringW / 2f
        val oval = RectF(cx - r, cy - r, cx + r, cy + r)
        val sweep = 360f / slices.size

        slices.forEachIndexed { i, slice ->
            slicePaint.color = slice.color
            canvas.drawArc(oval, -90f + i * sweep, sweep, true, slicePaint)
        }

        // Glossy hub: light pooling at the center, fading out toward
        // the rim — rotation-invariant, so it stays correct while
        // the wheel spins.
        if (innerGloss == null || glossW != width || glossH != height) {
            innerGloss = RadialGradient(
                cx, cy, r,
                intArrayOf(
                    Color.argb(70, 255, 255, 255),
                    Color.argb(18, 255, 255, 255),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 0.45f, 0.8f),
                Shader.TileMode.CLAMP
            )
            glossW = width
            glossH = height
        }
        glossPaint.shader = innerGloss
        canvas.drawCircle(cx, cy, r, glossPaint)

        for (i in slices.indices) {
            val a = Math.toRadians((-90.0 + i * sweep).toDouble())
            canvas.drawLine(
                cx, cy,
                cx + r * cos(a).toFloat(), cy + r * sin(a).toFloat(),
                sepPaint
            )
        }
        slices.forEachIndexed { i, slice ->
            val center = -90f + i * sweep + sweep / 2f
            canvas.save()
            canvas.rotate(center, cx, cy)
            canvas.drawText(slice.label, cx, cy - r * 0.62f, textPaint)
            canvas.restore()
        }

        // Layered gold rim: dark base, bright band, thin light edges.
        ringBasePaint.strokeWidth = ringW
        canvas.drawCircle(cx, cy, ringC, ringBasePaint)
        ringMidPaint.strokeWidth = ringW * 0.62f
        canvas.drawCircle(cx, cy, ringC, ringMidPaint)
        ringHiPaint.strokeWidth = 2f * density
        canvas.drawCircle(cx, cy, ringC - ringW * 0.30f, ringHiPaint)
        canvas.drawCircle(cx, cy, ringC + ringW * 0.30f, ringHiPaint)

        // Sparkle dots along the rim (every third one a 4-point star).
        sparkleAngles.forEachIndexed { idx, deg ->
            val a = Math.toRadians(deg.toDouble())
            val sx = cx + ringC * cos(a).toFloat()
            val sy = cy + ringC * sin(a).toFloat()
            if (idx % 3 == 0) {
                drawStar(canvas, sx, sy, 4.5f * density)
            } else {
                canvas.drawCircle(sx, sy, 2f * density, sparklePaint)
            }
        }
    }

    private fun drawStar(canvas: Canvas, x: Float, y: Float, s: Float) {
        starPath.reset()
        starPath.moveTo(x, y - s)
        starPath.lineTo(x + s * 0.28f, y - s * 0.28f)
        starPath.lineTo(x + s, y)
        starPath.lineTo(x + s * 0.28f, y + s * 0.28f)
        starPath.lineTo(x, y + s)
        starPath.lineTo(x - s * 0.28f, y + s * 0.28f)
        starPath.lineTo(x - s, y)
        starPath.lineTo(x - s * 0.28f, y - s * 0.28f)
        starPath.close()
        canvas.drawPath(starPath, sparklePaint)
    }
}
