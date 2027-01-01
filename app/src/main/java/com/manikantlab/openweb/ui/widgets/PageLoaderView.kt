package com.manikantlab.openweb.ui.widgets

/*
 * Uiverse.io component: JkHuger/ugly-shrimp-50
 * https://uiverse.io/JkHuger/ugly-shrimp-50
 * MIT License — Copyright (c) Uiverse.io / JkHuger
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
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import com.manikantlab.openweb.ui.PaletteManager
import kotlin.math.PI
import kotlin.math.sin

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
            duration = 1275L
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
        val baseSize = cell * 0.56f
        val corner = cell * 0.14f
        paint.color = p.accent
        val cycleMs = 1275f // 675 ms pulse + up to 600 ms stagger delay
        val elapsed = phase * cycleMs

        for (row in 0 until 3) {
            for (col in 0 until 3) {
                val index = row * 3 + col
                val delay = index * 75f // 0, 75, ... 600 ms
                var t = (elapsed - delay) % cycleMs
                if (t < 0f) t += cycleMs
                val local = (t / 675f).coerceIn(0f, 1f)
                // Pulse up then settle over the 675 ms cell animation.
                val pulse = if (local < 1f) sin(local * PI).toFloat().coerceIn(0f, 1f) else 0f
                val scale = 0.58f + 0.42f * pulse
                val alpha = 0.24f + 0.76f * pulse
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
