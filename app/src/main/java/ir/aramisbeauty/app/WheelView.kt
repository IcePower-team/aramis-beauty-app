package ir.aramisbeauty.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import androidx.core.content.res.ResourcesCompat
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * v1.6.17: the lucky wheel. 8 equal slices, labels drawn tangentially
 * along each slice (Persian shaping is handled by Canvas). The wheel
 * itself never decides anything — the server rolls the segment and
 * the activity animates [rotation] so that slice lands on the pointer.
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
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#C9A227")
        strokeWidth = 5f * resources.displayMetrics.density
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

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (slices.isEmpty()) return
        val cx = width / 2f
        val cy = height / 2f
        val r = min(width, height) / 2f - ringPaint.strokeWidth
        val oval = RectF(cx - r, cy - r, cx + r, cy + r)
        val sweep = 360f / slices.size

        slices.forEachIndexed { i, slice ->
            slicePaint.color = slice.color
            canvas.drawArc(oval, -90f + i * sweep, sweep, true, slicePaint)
        }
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
        canvas.drawCircle(cx, cy, r, ringPaint)
    }
}
