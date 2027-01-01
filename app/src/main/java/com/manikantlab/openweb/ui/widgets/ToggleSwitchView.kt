package com.manikantlab.openweb.ui.widgets

/*
 * Uiverse.io component: alexruix/silent-otter-72
 * https://uiverse.io/alexruix/silent-otter-72
 * MIT License — Copyright (c) Uiverse.io / alexruix
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy of this software
 * and associated documentation files (the "Software"), to deal in the Software without
 * restriction, including without limitation the rights to use, copy, modify, merge, publish,
 * distribute, sublicense, and/or sell copies of the Software, and to permit persons to whom the
 * Software is furnished to do so, subject to the following conditions: The above copyright
 * notice and this permission notice shall be included in all copies or substantial portions of
 * the Software. THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND.
 *
 * Re-implemented natively in Kotlin for Open Web (Black & White + Liquid Glass).
 */

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.PathInterpolator
import com.manikantlab.openweb.ui.PaletteManager

class ToggleSwitchView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var checked: Boolean = false
        private set

    /** Locked switches stay visually ON but can never be flipped by the user. */
    var locked: Boolean = false
        set(value) {
            field = value
            isClickable = !value && isEnabled
            alpha = if (value) 0.62f else 1f
            invalidate()
        }

    private var fraction: Float = 0f
    private var animator: ValueAnimator? = null

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val trackRect = RectF()
    private val thumbPath = Path()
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
            duration = 190L
            interpolator = this@ToggleSwitchView.interpolator
            addUpdateListener {
                fraction = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    /** Programmatic change used by row containers; respects the lock. */
    fun toggleFromRow() {
        if (locked) return
        setChecked(!checked, animate = true)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = resolveSize(UiDp.px(context, 48), widthMeasureSpec)
        val h = resolveSize(UiDp.px(context, 28), heightMeasureSpec)
        setMeasuredDimension(w, h)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val p = PaletteManager.current(context)
        val pad = h * 0.09f
        trackRect.set(pad, pad, w - pad, h - pad)
        val radius = trackRect.height() / 2f

        // Track
        paint.style = Paint.Style.FILL
        paint.color = if (checked) p.accent else p.surface2
        canvas.drawRoundRect(trackRect, radius, radius, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = h * 0.055f
        paint.color = if (checked) p.accent else p.line
        canvas.drawRoundRect(trackRect, radius, radius, paint)

        // Thumb
        val thumbR = radius - h * 0.11f
        val startX = trackRect.left + h * 0.11f + thumbR
        val endX = trackRect.right - h * 0.11f - thumbR
        val cx = startX + (endX - startX) * fraction
        val cy = h / 2f
        paint.style = Paint.Style.FILL
        paint.color = if (checked) p.onAccent else p.bg
        canvas.drawCircle(cx, cy, thumbR, paint)
        if (!checked) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = h * 0.045f
            paint.color = p.line
            canvas.drawCircle(cx, cy, thumbR, paint)
        }

        // Checkmark fades/scales in as the switch turns on
        val checkAlpha = ((fraction - 0.35f) / 0.65f).coerceIn(0f, 1f)
        if (checkAlpha > 0.01f) {
            val k = thumbR * 0.95f
            thumbPath.reset()
            thumbPath.moveTo(cx - k * 0.48f, cy + k * 0.02f)
            thumbPath.lineTo(cx - k * 0.12f, cy + k * 0.38f)
            thumbPath.lineTo(cx + k * 0.52f, cy - k * 0.34f)
            paint.style = Paint.Style.STROKE
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeJoin = Paint.Join.ROUND
            paint.strokeWidth = h * 0.075f
            paint.color = p.accent
            paint.alpha = (255 * checkAlpha).toInt()
            canvas.drawPath(thumbPath, paint)
            paint.alpha = 255
        }
    }

    override fun performClick(): Boolean {
        if (!locked) setChecked(!checked, animate = true)
        return super.performClick()
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }
}
