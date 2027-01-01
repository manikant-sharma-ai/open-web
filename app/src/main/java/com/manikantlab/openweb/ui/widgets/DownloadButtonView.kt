package com.manikantlab.openweb.ui.widgets

/*
 * Uiverse.io component: nazar-gavrylyk/evil-dragon-24
 * https://uiverse.io/nazar-gavrylyk/evil-dragon-24
 * MIT License — Copyright (c) Uiverse.io / nazar-gavrylyk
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
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import android.view.animation.PathInterpolator
import androidx.core.content.res.ResourcesCompat
import com.manikantlab.openweb.R
import com.manikantlab.openweb.ui.PaletteManager

class DownloadButtonView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    enum class State { DOWNLOAD, PROGRESS, OPEN }

    var state: State = State.DOWNLOAD
        private set
    var progress: Int = 0
        private set

    private var morph = 1f
    private var morphAnim: ValueAnimator? = null
    private var progressAnim: ValueAnimator? = null
    private var shownProgress = 0f

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.LEFT }
    private val pill = RectF()
    private val pillPath = Path()
    private val ease = PathInterpolator(0.2f, 0f, 0f, 1f)

    init {
        isClickable = true
        isFocusable = true
        contentDescription = "Download"
        val font = runCatching { ResourcesCompat.getFont(context, R.font.jakarta_semibold) }.getOrNull()
        textPaint.typeface = font ?: Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    fun setState(newState: State, newProgress: Int = 0, animate: Boolean = true) {
        val changed = newState != state
        state = newState
        val target = newProgress.coerceIn(0, 100)
        if (target != progress) {
            progress = target
            if (animate) {
                progressAnim?.cancel()
                progressAnim = ValueAnimator.ofFloat(shownProgress, target.toFloat()).apply {
                    duration = 220L
                    interpolator = ease
                    addUpdateListener {
                        shownProgress = it.animatedValue as Float
                        invalidate()
                    }
                    start()
                }
            } else {
                shownProgress = target.toFloat()
            }
        }
        if (changed && animate) {
            morphAnim?.cancel()
            morph = 0f
            morphAnim = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 190L
                interpolator = ease
                addUpdateListener {
                    morph = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        } else {
            morph = 1f
        }
        contentDescription = when (state) {
            State.DOWNLOAD -> "Download"
            State.PROGRESS -> "Downloading $progress percent"
            State.OPEN -> "Open"
        }
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = resolveSize(UiDp.px(context, 148), widthMeasureSpec)
        val h = resolveSize(UiDp.px(context, 42), heightMeasureSpec)
        setMeasuredDimension(w, h)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val p = PaletteManager.current(context)
        val radius = h / 2f
        pill.set(0f, 0f, w, h)

        // Track
        fill.style = Paint.Style.FILL
        fill.color = if (state == State.DOWNLOAD) p.accent else p.surface2
        canvas.drawRoundRect(pill, radius, radius, fill)
        if (state != State.DOWNLOAD) {
            stroke.strokeWidth = h * 0.045f
            stroke.color = p.accent
            val ins = stroke.strokeWidth / 2f
            pillPath.reset()
            pillPath.addRoundRect(RectF(ins, ins, w - ins, h - ins), radius - ins, radius - ins, Path.Direction.CW)
            canvas.drawPath(pillPath, stroke)
        }

        // Progress fill (clipped to the pill)
        if (state == State.PROGRESS && shownProgress > 0f) {
            val save = canvas.save()
            pillPath.reset()
            pillPath.addRoundRect(pill, radius, radius, Path.Direction.CW)
            canvas.clipPath(pillPath)
            fill.color = p.accent
            canvas.drawRect(0f, 0f, w * (shownProgress / 100f), h, fill)
            canvas.restoreToCount(save)
        }

        // Content (morphs in with a small vertical slide)
        val save = canvas.save()
        canvas.translate(0f, (1f - morph) * UiDp.px(context, 5).toFloat())
        canvas.saveLayerAlpha(0f, 0f, w, h, (255 * morph.coerceIn(0f, 1f)).toInt())

        textPaint.textSize = h * 0.34f
        val fm = textPaint.fontMetrics
        val baseline = h / 2f - (fm.ascent + fm.descent) / 2f
        val iconSize = h * 0.30f
        val gap = h * 0.14f

        when (state) {
            State.DOWNLOAD -> {
                val label = "Download"
                textPaint.color = p.onAccent
                val tw = textPaint.measureText(label)
                val total = iconSize + gap + tw
                val startX = (w - total) / 2f
                drawDownloadIcon(canvas, startX + iconSize / 2f, h / 2f, iconSize, p.onAccent)
                canvas.drawText(label, startX + iconSize + gap, baseline, textPaint)
            }
            State.PROGRESS -> {
                val label = "${shownProgress.toInt()}%"
                textPaint.color = if (shownProgress >= 55f) p.onAccent else p.text
                val tw = textPaint.measureText(label)
                canvas.drawText(label, (w - tw) / 2f, baseline, textPaint)
            }
            State.OPEN -> {
                val label = "Open"
                textPaint.color = p.accent
                val tw = textPaint.measureText(label)
                val total = tw + gap + iconSize
                val startX = (w - total) / 2f
                canvas.drawText(label, startX, baseline, textPaint)
                drawOpenIcon(canvas, startX + tw + gap + iconSize / 2f, h / 2f, iconSize, p.accent)
            }
        }

        canvas.restore()
        canvas.restoreToCount(save)
    }

    private fun drawDownloadIcon(canvas: Canvas, cx: Float, cy: Float, size: Float, color: Int) {
        stroke.color = color
        stroke.strokeWidth = size * 0.16f
        val half = size * 0.5f
        canvas.drawLine(cx, cy - half, cx, cy + half * 0.75f, stroke)
        canvas.drawLine(cx - half * 0.62f, cy + half * 0.12f, cx, cy + half * 0.75f, stroke)
        canvas.drawLine(cx + half * 0.62f, cy + half * 0.12f, cx, cy + half * 0.75f, stroke)
        canvas.drawLine(cx - half, cy + half, cx + half, cy + half, stroke)
    }

    private fun drawOpenIcon(canvas: Canvas, cx: Float, cy: Float, size: Float, color: Int) {
        stroke.color = color
        stroke.strokeWidth = size * 0.16f
        val half = size * 0.5f
        canvas.drawLine(cx - half * 0.7f, cy + half * 0.7f, cx + half * 0.7f, cy - half * 0.7f, stroke)
        canvas.drawLine(cx - half * 0.1f, cy - half * 0.7f, cx + half * 0.7f, cy - half * 0.7f, stroke)
        canvas.drawLine(cx + half * 0.7f, cy - half * 0.7f, cx + half * 0.7f, cy + half * 0.1f, stroke)
    }

    override fun onDetachedFromWindow() {
        morphAnim?.cancel()
        progressAnim?.cancel()
        super.onDetachedFromWindow()
    }
}
