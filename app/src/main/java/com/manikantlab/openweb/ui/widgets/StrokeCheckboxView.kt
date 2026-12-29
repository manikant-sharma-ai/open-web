package com.manikantlab.openweb.ui.widgets

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.PathInterpolator
import com.manikantlab.openweb.ui.PaletteManager

/**
 * Stroke checkbox: rounded square with an animated stroke checkmark that draws itself on check.
 *
 * Micro-interaction adapted from Uiverse.io concept "ancient-turtle-91" by andrew-manzyk (MIT License).
 * Re-implemented natively in Kotlin Canvas for crisp, fast rendering on Android.
 */
class StrokeCheckboxView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var checked: Boolean = false
        private set

    private var progress: Float = 0f
    private var animator: ValueAnimator? = null

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val interpolator = PathInterpolator(0.2f, 0f, 0f, 1f)

    init {
        isClickable = true
        isFocusable = true
    }

    fun setChecked(value: Boolean, animate: Boolean = false) {
        if (checked == value && (if (value) progress == 1f else progress == 0f)) return
        checked = value
        if (!animate) {
            animator?.cancel()
            progress = if (value) 1f else 0f
            invalidate()
            return
        }
        animateTo(if (value) 1f else 0f)
    }

    private fun animateTo(target: Float) {
        animator?.cancel()
        animator = ValueAnimator.ofFloat(progress, target).apply {
            duration = 200L
            interpolator = this@StrokeCheckboxView.interpolator
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desired = UiDp.px(context, 24)
        val w = resolveSize(desired, widthMeasureSpec)
        val h = resolveSize(desired, heightMeasureSpec)
        val s = minOf(w, h)
        setMeasuredDimension(s, s)
    }

    override fun onDraw(canvas: Canvas) {
        val s = minOf(width, height).toFloat()
        if (s <= 0f) return
        val p = PaletteManager.current(context)
        val pad = s * 0.12f
        val rect = RectF(pad, pad, s - pad, s - pad)
        val radius = s * 0.26f

        strokePaint.strokeWidth = s * 0.085f
        strokePaint.color = if (checked) p.accent else p.hint
        fillPaint.color = if (checked) p.accent else Color.TRANSPARENT
        canvas.drawRoundRect(rect, radius, radius, fillPaint)
        canvas.drawRoundRect(rect, radius, radius, strokePaint)

        if (progress > 0.01f) {
            val check = Path().apply {
                moveTo(s * 0.30f, s * 0.52f)
                lineTo(s * 0.44f, s * 0.66f)
                lineTo(s * 0.71f, s * 0.36f)
            }
            val measure = PathMeasure(check, false)
            val partial = Path()
            measure.getSegment(0f, measure.length * progress.coerceIn(0f, 1f), partial, true)
            strokePaint.color = p.onAccent
            strokePaint.strokeWidth = s * 0.10f
            canvas.drawPath(partial, strokePaint)
        }
    }

    override fun performClick(): Boolean {
        setChecked(!checked, animate = true)
        return super.performClick()
    }

    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        alpha = if (enabled) 1f else 0.45f
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }
}

/** Local density helper so widgets do not depend on Activity context. */
internal object UiDp {
    fun px(context: Context, dp: Number): Int =
        (dp.toFloat() * context.resources.displayMetrics.density + 0.5f).toInt()
}
