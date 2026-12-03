package ir.aramisbeauty.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.appcompat.graphics.drawable.DrawerArrowDrawable

/**
 * v1.6.29: the toolbar hamburger that paints a small red dot at its
 * top corner when an app update is available (set via [showDot]).
 *
 * It subclasses the toggle's own DrawerArrowDrawable, so the
 * hamburger-to-arrow animation keeps working exactly as before —
 * the dot is just painted on top of the icon. The dot sits at the
 * top-right corner of the 24dp icon box, matching the approved
 * mockup; it stays visible while the drawer is open, and it is
 * only ever shown when the drawer is closed that it matters.
 */
class UpdateDotArrowDrawable(context: Context) : DrawerArrowDrawable(context) {

    var showDot: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidateSelf()
            }
        }

    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E53935")
    }

    override fun draw(canvas: Canvas) {
        super.draw(canvas)
        if (!showDot) return
        val b = bounds
        if (b.width() <= 0) return
        // Dot diameter ~9dp inside the 24dp icon box, tucked into
        // the top corner.
        val r = b.width() * 0.19f
        val cx = b.right - r * 0.9f
        val cy = b.top + r * 0.9f
        canvas.drawCircle(cx, cy, r, dotPaint)
    }
}
