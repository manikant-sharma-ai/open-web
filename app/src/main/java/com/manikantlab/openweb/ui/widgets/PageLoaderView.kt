package com.manikantlab.openweb.ui.widgets

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import com.manikantlab.openweb.ui.PaletteManager
import kotlin.math.PI
import kotlin.math.sin

/**
 * Page loader: 3x3 minimal pulsing square grid shown while pages load.
 *
 * Micro-interaction adapted from Uiverse.io concept "ugly-shrimp-50" by JkHuger (MIT License).
 * Re-implemented natively in Kotlin Canvas.
 */
class PageLoaderView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var phase = 0f
    private var animator: ValueAnimator? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val rect = RectF()

    var running: Boolean = false
        private set

    fun start() {
        if (running) return
        running = true
        animator?.cancel()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1200L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                phase = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    fun stop() {
        running = false
        animator?.cancel()
        animator = null
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desired = UiDp.px(context, 56)
        setMeasuredDimension(resolveSize(desired, widthMeasureSpec), resolveSize(desired, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        val s = minOf(width, height).toFloat()
        if (s <= 0f) return
        val p = PaletteManager.current(context)
        val cell = s / 3f
        val baseSize = cell * 0.54f
        val corner = cell * 0.14f
        paint.color = p.accent

        for (row in 0 until 3) {
            for (col in 0 until 3) {
                val delay = (row + col) * 0.085f
                var local = (phase - delay) % 1f
                if (local < 0f) local += 1f
                val pulse = if (local < 0.5f) sin(local * 2.0 * PI).toFloat().coerceIn(0f, 1f) else 0f
                val scale = 0.55f + 0.45f * pulse
                val alpha = 0.22f + 0.78f * pulse
                val size = baseSize * scale
                val cx = cell * (col + 0.5f)
                val cy = cell * (row + 0.5f)
                rect.set(cx - size / 2f, cy - size / 2f, cx + size / 2f, cy + size / 2f)
                paint.alpha = (255 * alpha).toInt()
                canvas.drawRoundRect(rect, corner * scale, corner * scale, paint)
            }
        }
        paint.alpha = 255
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }
}
