package ir.aramisbeauty.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.sin
import kotlin.random.Random

/**
 * v1.6.17: lightweight confetti overlay for a discount win — no
 * dependency, ~90 colored pieces falling with sway and rotation.
 * Non-clickable, so it never blocks touches; the prize dialog is a
 * separate window on top of it.
 */
class ConfettiView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private data class Piece(
        val startX: Float,
        val startY: Float,
        val size: Float,
        val color: Int,
        val rot: Float,
        val rotSpeed: Float,
        val speed: Float,
        val sway: Float,
        val swaySpeed: Float,
        val circle: Boolean
    )

    private var pieces: List<Piece> = emptyList()
    private var progress = 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var animator: ValueAnimator? = null

    init {
        isClickable = false
    }

    fun start() {
        animator?.cancel()
        val w = width.toFloat()
        val h = height.toFloat()
        if (w == 0f || h == 0f) return
        val density = resources.displayMetrics.density
        val colors = intArrayOf(
            0xFFD6336C.toInt(), 0xFFC9A227.toInt(), 0xFF7ED9A7.toInt(),
            0xFF6EC1E8.toInt(), 0xFFFFB347.toInt(), 0xFFB39DDB.toInt(),
            0xFFFF7A6B.toInt()
        )
        val rnd = Random(System.currentTimeMillis())
        pieces = List(90) {
            Piece(
                startX = rnd.nextFloat() * w,
                startY = -rnd.nextFloat() * 300f * density - 20f,
                size = (7 + rnd.nextFloat() * 9) * density,
                color = colors[rnd.nextInt(colors.size)],
                rot = rnd.nextFloat() * 360f,
                rotSpeed = (rnd.nextFloat() - 0.5f) * 720f,
                speed = 0.7f + rnd.nextFloat() * 0.6f,
                sway = (16 + rnd.nextFloat() * 36) * density,
                swaySpeed = 1f + rnd.nextFloat() * 2f,
                circle = rnd.nextBoolean()
            )
        }
        progress = 0f
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 3200
            interpolator = LinearInterpolator()
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (pieces.isEmpty()) return
        val h = height.toFloat()
        for (p in pieces) {
            val y = p.startY + progress * p.speed * (h + 400f)
            if (y > h + 60f) continue
            val x = p.startX + sin(progress * p.swaySpeed * 6.28f) * p.sway
            val rot = p.rot + progress * p.rotSpeed
            paint.color = p.color
            canvas.save()
            canvas.translate(x, y)
            canvas.rotate(rot)
            if (p.circle) {
                canvas.drawCircle(0f, 0f, p.size / 2f, paint)
            } else {
                canvas.drawRect(
                    -p.size / 2f, -p.size / 4f, p.size / 2f, p.size / 4f, paint
                )
            }
            canvas.restore()
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }
}
