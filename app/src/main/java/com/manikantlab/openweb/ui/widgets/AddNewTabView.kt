package com.manikantlab.openweb.ui.widgets

/*
 * Uiverse.io component: OnCloud125252/angry-dragonfly-77
 * https://uiverse.io/OnCloud125252/angry-dragonfly-77
 * MIT License — Copyright (c) Uiverse.io / OnCloud125252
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

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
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

class AddNewTabView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    /** Notified on every tap, after the wipe + rotation animation has been kicked off. */
    var onTabRequested: (() -> Unit)? = null

    private var wipe = 0f
    private var rotation = 0f
    private var wipeAnim: ValueAnimator? = null
    private var backAnim: ValueAnimator? = null
    private var rotAnim: ValueAnimator? = null

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val clipPath = Path()
    private val rect = RectF()
    private val insetRect = RectF()
    private val tri = Path()
    private val ease = PathInterpolator(0.2f, 0f, 0f, 1f)

    init {
        isClickable = true
        isFocusable = true
        contentDescription = "New tab"
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desired = UiDp.px(context, 40)
        setMeasuredDimension(resolveSize(desired, widthMeasureSpec), resolveSize(desired, heightMeasureSpec))
    }

    override fun performClick(): Boolean {
        play()
        val handled = super.performClick()
        onTabRequested?.invoke()
        return handled
    }

    private fun play() {
        wipeAnim?.cancel()
        backAnim?.cancel()
        rotAnim?.cancel()

        wipeAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 150L
            interpolator = ease
            addUpdateListener {
                wipe = it.animatedValue as Float
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                private var canceled = false
                override fun onAnimationCancel(animation: Animator) {
                    canceled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (canceled) return
                    backAnim = ValueAnimator.ofFloat(1f, 0f).apply {
                        duration = 240L
                        startDelay = 70L
                        interpolator = ease
                        addUpdateListener {
                            wipe = it.animatedValue as Float
                            invalidate()
                        }
                        start()
                    }
                }
            })
            start()
        }

        rotAnim = ValueAnimator.ofFloat(rotation, rotation + 180f).apply {
            duration = 300L
            interpolator = ease
            addUpdateListener {
                rotation = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val s = minOf(width, height).toFloat()
        if (s <= 0f) return
        val p = PaletteManager.current(context)
        val radius = s * 0.28f

        clipPath.reset()
        rect.set(0f, 0f, s, s)
        clipPath.addRoundRect(rect, radius, radius, Path.Direction.CW)
        val save = canvas.save()
        canvas.clipPath(clipPath)

        // Base square
        fill.style = Paint.Style.FILL
        fill.color = p.surface2
        canvas.drawRect(rect, fill)

        // Diagonal wipe: accent triangle sweeping in from the bottom-right corner
        if (wipe > 0.001f) {
            tri.reset()
            tri.moveTo(s, s)
            tri.lineTo(s - 2f * wipe * s, s)
            tri.lineTo(s, s - 2f * wipe * s)
            tri.close()
            fill.color = p.accent
            canvas.drawPath(tri, fill)
        }

        // Border
        stroke.strokeWidth = s * 0.055f
        stroke.color = p.accent
        val inset = stroke.strokeWidth / 2f
        insetRect.set(inset, inset, s - inset, s - inset)
        canvas.drawRoundRect(insetRect, radius - inset, radius - inset, stroke)

        // Rotating plus
        val center = s / 2f
        val arm = s * 0.17f
        stroke.color = if (wipe > 0.5f) p.onAccent else p.accent
        stroke.strokeWidth = s * 0.085f
        canvas.save()
        canvas.rotate(rotation, center, center)
        canvas.drawLine(center - arm, center, center + arm, center, stroke)
        canvas.drawLine(center, center - arm, center, center + arm, stroke)
        canvas.restore()

        canvas.restoreToCount(save)
    }

    override fun onDetachedFromWindow() {
        wipeAnim?.cancel()
        backAnim?.cancel()
        rotAnim?.cancel()
        super.onDetachedFromWindow()
    }
}
