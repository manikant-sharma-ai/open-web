package com.manikantlab.openweb.ui.widgets

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.PathInterpolator
import com.manikantlab.openweb.ui.PaletteManager
import kotlin.math.cos
import kotlin.math.sin

/**
 * Dark mode switch: pill toggle with a sun / moon knob that rotates while sliding.
 *
 * Micro-interaction adapted from Uiverse.io concept "honest-stingray-90" by andrew-demchenk0 (MIT License).
 * Re-implemented natively in Kotlin Canvas.
 */
class DarkModeSwitchView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var checked: Boolean = false
        private set

    private var fraction: Float = 0f
    private var animator: ValueAnimator? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val trackRect = RectF()
    private val interpolator = PathInterpolator(0.2f, 0f, 0f, 1f)

    init {
        isClickable = true
        isFocusable = true
    }

    fun setChecked(value: Boolean, animate: Boolean = true) {
        if (checked == value && (if (value) fraction == 1f else fraction == 0f)) return
        checked = value
        if (!animate) {
            animator?.cancel()
            fraction = if (value) 1f else 0f
            invalidate()
            return
        }
        animator?.cancel()
        animator = ValueAnimator.ofFloat(fraction, if (value) 1f else 0f).apply {
            duration = 260L
            interpolator = this@DarkModeSwitchView.interpolator
            addUpdateListener {
                fraction = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = resolveSize(UiDp.px(context, 64), widthMeasureSpec)
        val h = resolveSize(UiDp.px(context, 34), heightMeasureSpec)
        setMeasuredDimension(w, h)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val p = PaletteManager.current(context)
        val pad = h * 0.08f
        trackRect.set(pad, pad, w - pad, h - pad)
        val radius = trackRect.height() / 2f

        paint.style = Paint.Style.FILL
        paint.color = if (checked) p.accent else p.surface2
        canvas.drawRoundRect(trackRect, radius, radius, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = h * 0.05f
        paint.color = if (checked) p.accent else p.line
        canvas.drawRoundRect(trackRect, radius, radius, paint)

        val thumbR = radius - h * 0.11f
        val startX = trackRect.left + h * 0.11f + thumbR
        val endX = trackRect.right - h * 0.11f - thumbR
        val cx = startX + (endX - startX) * fraction
        val cy = h / 2f

        drawKnob(canvas, cx, cy, thumbR, p.accent, p.onAccent, checked)
        val iconColor = if (checked) p.accent else p.onAccent
        val cutColor = if (checked) p.onAccent else p.accent

        // Rotating icon: sun rays turn into a moon crescent while crossing over
        canvas.save()
        canvas.rotate(fraction * 180f, cx, cy)
        if (fraction < 0.5f) {
            drawSun(canvas, cx, cy, thumbR, iconColor, 1f - fraction * 2f)
        } else {
            drawMoon(canvas, cx, cy, thumbR, iconColor, cutColor, (fraction - 0.5f) * 2f)
        }
        canvas.restore()
    }

    private fun drawKnob(canvas: Canvas, cx: Float, cy: Float, r: Float, uncheckedColor: Int, checkedColor: Int, isChecked: Boolean) {
        paint.style = Paint.Style.FILL
        paint.color = if (isChecked) checkedColor else uncheckedColor
        canvas.drawCircle(cx, cy, r, paint)
    }

    private fun drawSun(canvas: Canvas, cx: Float, cy: Float, r: Float, color: Int, alpha: Float) {
        if (alpha <= 0.01f) return
        paint.style = Paint.Style.FILL
        paint.color = color
        paint.alpha = (255 * alpha).toInt()
        canvas.drawCircle(cx, cy, r * 0.36f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = r * 0.13f
        for (i in 0 until 8) {
            val a = Math.toRadians((i * 45).toDouble())
            val sx = cx + cos(a).toFloat() * r * 0.56f
            val sy = cy + sin(a).toFloat() * r * 0.56f
            val ex = cx + cos(a).toFloat() * r * 0.78f
            val ey = cy + sin(a).toFloat() * r * 0.78f
            canvas.drawLine(sx, sy, ex, ey, paint)
        }
        paint.alpha = 255
    }

    private fun drawMoon(canvas: Canvas, cx: Float, cy: Float, r: Float, color: Int, cutColor: Int, alpha: Float) {
        if (alpha <= 0.01f) return
        paint.style = Paint.Style.FILL
        paint.color = color
        paint.alpha = (255 * alpha).toInt()
        canvas.drawCircle(cx, cy, r * 0.62f, paint)
        // Cut-out circle creates the crescent; uses the knob background color.
        paint.color = cutColor
        canvas.drawCircle(cx + r * 0.28f, cy - r * 0.2f, r * 0.5f, paint)
        paint.alpha = 255
    }

    override fun performClick(): Boolean {
        setChecked(!checked, animate = true)
        return super.performClick()
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }
}
