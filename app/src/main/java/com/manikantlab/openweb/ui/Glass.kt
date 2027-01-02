package com.manikantlab.openweb.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import com.manikantlab.openweb.data.Prefs
import kotlin.math.max

/**
 * Liquid Glass visual system.
 *
 *  - Translucent layered glass drawable: tinted fill + vertical sheen + hairline border and an
 *    optional specular top-edge highlight.
 *  - Android 13+ (API 33): cached AGSL RuntimeShader + RenderEffect.createChainEffect blur/lensing
 *    tier with graceful fallback to the API 31 blur tier if shader compilation/effect setup fails.
 *  - Android 12 (API 31–32): blurred backdrop layer driven by RenderEffect.createBlurEffect with a
 *    configurable 0–24dp radius (default 20dp, recommended 16–24dp).
 *  - Android 11 and lower (API 26–30), or when "Pure Solid OLED / Reduce Transparency" is on: an
 *    opaque or semi-opaque solid surface fallback with no blur.
 */
object Glass {

    const val DEFAULT_BLUR_DP = 20

    data class Spec(
        val blurDp: Int,
        val opacity: Int,
        val specular: Boolean,
        val solid: Boolean
    )

    fun spec(context: Context): Spec {
        val prefs = Prefs.get(context)
        return Spec(
            blurDp = prefs.blurIntensityDp,
            opacity = prefs.glassOpacity,
            specular = prefs.specularBorder,
            solid = prefs.reduceTransparency
        )
    }

    fun blurRadiusPx(context: Context): Float {
        val spec = spec(context)
        if (spec.solid || spec.blurDp <= 0 || Build.VERSION.SDK_INT < 31) return 0f
        return spec.blurDp * context.resources.displayMetrics.density
    }

    /** Applies the backdrop blur/lensing effect to a view using the current glass preferences. */
    fun applyBlur(context: Context, view: View) {
        applyBlurRadius(view, blurRadiusPx(context))
    }

    /**
     * Applies the best available backdrop effect for API 26–35:
     * API 33+ cached AGSL RuntimeShader chain, API 31–32 RenderEffect blur, else no blur.
     * Any shader/effect failure falls back safely and clears the effect if nothing can be applied.
     */
    fun applyBlurRadius(view: View, radiusPx: Float) {
        if (Build.VERSION.SDK_INT < 31 || radiusPx <= 0f) {
            clearBlur(view)
            return
        }
        runCatching { view.setLayerType(View.LAYER_TYPE_HARDWARE, null) }
        var applied = false
        if (Build.VERSION.SDK_INT >= 33) {
            applied = runCatching { RenderEffectTier.applyAgsShader(view, radiusPx) }.getOrDefault(false)
        }
        if (!applied) {
            applied = runCatching { RenderEffectTier.applyBlur(view, radiusPx) }.getOrDefault(false)
        }
        if (!applied) clearBlur(view)
    }

    /** Clears any RenderEffect/blur layer on API 31+ without throwing on unsupported devices. */
    fun clearBlur(view: View) {
        if (Build.VERSION.SDK_INT < 31) return
        runCatching { RenderEffectTier.clear(view) }
        runCatching { view.setLayerType(View.LAYER_TYPE_NONE, null) }
    }

    fun glassColor(context: Context, palette: Palette, solid: Boolean = false, level: Int = 0): Int {
        val spec = spec(context)
        if (solid || spec.solid) {
            return when {
                palette.isLight -> if (level > 0) 0xFFF2F2F2.toInt() else 0xFFF7F7F7.toInt()
                else -> if (level > 0) 0xFF1A1A1A.toInt() else 0xFF111111.toInt()
            }
        }
        val alpha = (spec.opacity.coerceIn(35, 100) * 255 / 100)
        return if (palette.isLight) {
            Color.argb(alpha, 255, 255, 255)
        } else {
            Color.argb(alpha, 18, 18, 18)
        }
    }

    fun drawable(context: Context, radiusDp: Float, palette: Palette, solid: Boolean = false, level: Int = 0): GlassDrawable =
        GlassDrawable(
            context = context.applicationContext ?: context,
            paletteMode = palette.mode,
            radiusPx = radiusDp * context.resources.displayMetrics.density,
            solid = solid || spec(context).solid,
            level = level
        )

    /** Applies a glass background to an existing view (without a blur backdrop). */
    fun style(context: Context, view: View, radiusDp: Float, palette: Palette = PaletteManager.current(context), solid: Boolean = false, level: Int = 0) {
        view.background = drawable(context, radiusDp, palette, solid, level)
        if (Build.VERSION.SDK_INT >= 21) {
            view.clipToOutline = true
            view.outlineProvider = roundOutline(radiusDp * context.resources.displayMetrics.density)
        }
    }

    fun roundOutline(radiusPx: Float): ViewOutlineProvider = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: android.graphics.Outline) {
            outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
        }
    }
}

/**
 * API 31+ RenderEffect helpers, isolated so API 26–30 class verification never needs RenderEffect.
 * The AGSL shader is compiled lazily once and reused; any failure returns false so callers can
 * fall back to the API 31 blur tier or the flat-frosted surface.
 */
private object RenderEffectTier {
    fun applyBlur(view: View, radiusPx: Float): Boolean {
        val effect = RenderEffect.createBlurEffect(radiusPx, radiusPx, Shader.TileMode.CLAMP)
        view.setRenderEffect(effect)
        return true
    }

    fun applyAgsShader(view: View, radiusPx: Float): Boolean {
        if (Build.VERSION.SDK_INT < 33) return false
        val shader = AgslShader.shader ?: return false
        val width = max(view.width, 1).toFloat()
        val height = max(view.height, 1).toFloat()
        shader.setFloatUniform("resolution", width, height)
        val blur = RenderEffect.createBlurEffect(radiusPx, radiusPx, Shader.TileMode.CLAMP)
        val lens = RenderEffect.createRuntimeShaderEffect(shader, "content")
        view.setRenderEffect(RenderEffect.createChainEffect(lens, blur))
        return true
    }

    fun clear(view: View) {
        view.setRenderEffect(null)
    }
}

/** Lazy singleton cache for the monochrome AGSL specular/lensing shader (dispersion = 0.0). */
private object AgslShader {
    private const val SOURCE = """
        uniform shader content;
        uniform float2 resolution;
        half4 main(float2 fragCoord) {
            half4 c = content.eval(fragCoord);
            float2 uv = fragCoord / max(resolution, float2(1.0, 1.0));
            float sheen = 0.05 * (1.0 - clamp(uv.y, 0.0, 1.0));
            c.rgb = c.rgb + half(sheen);
            return c;
        }
    """

    val shader: android.graphics.RuntimeShader? by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        runCatching { android.graphics.RuntimeShader(SOURCE) }.getOrNull()
    }
}

/** Custom layered glass drawable: tinted base, vertical sheen, hairline border, specular edge. */
class GlassDrawable(
    private val context: Context,
    private val paletteMode: Int,
    private val radiusPx: Float,
    private val solid: Boolean,
    private val level: Int
) : Drawable() {

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val highlight = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val rect = RectF()
    private val path = Path()
    private var alphaValue = 255
    private var colorFilterValue: ColorFilter? = null

    private fun palette(): Palette = PaletteManager.forMode(paletteMode)

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val p = palette()
        val ctx = context
        val spec = Glass.spec(ctx)
        val density = ctx.resources.displayMetrics.density
        val radius = minOf(radiusPx, minOf(b.width(), b.height()) / 2f)
        rect.set(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat())
        path.reset()
        path.addRoundRect(rect, radius, radius, Path.Direction.CW)

        val glass = Glass.glassColor(ctx, p, solid, level)
        val modAlpha = (Color.alpha(glass) * alphaValue / 255).coerceIn(0, 255)
        fill.shader = null
        fill.color = Color.argb(modAlpha, Color.red(glass), Color.green(glass), Color.blue(glass))
        canvas.drawPath(path, fill)

        // Soft vertical sheen — the "liquid" light pass across the glass.
        val sheenTop = if (p.isLight) 0x55FFFFFF else 0x14FFFFFF
        val sheenBottom = if (p.isLight) 0x00FFFFFF else 0x00FFFFFF
        fill.shader = LinearGradient(
            rect.left, rect.top, rect.left, rect.bottom,
            intArrayOf(sheenTop, sheenBottom, sheenBottom),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        fill.alpha = alphaValue
        canvas.drawPath(path, fill)
        fill.shader = null
        fill.alpha = 255

        // Hairline outer border.
        val strokeW = 1f * density
        border.strokeWidth = strokeW
        border.shader = null
        border.color = if (p.isLight) 0x1F000000 else 0x1FFFFFFF
        border.alpha = alphaValue
        val inset = strokeW / 2f
        rect.inset(inset, inset)
        path.reset()
        path.addRoundRect(rect, radius - inset, radius - inset, Path.Direction.CW)
        canvas.drawPath(path, border)
        border.shader = null
        border.alpha = 255

        // Specular top-edge highlight (dark: white 0.18 -> 0.05, light: inner white highlight).
        if (spec.specular && !solid) {
            val topColor = if (p.isLight) 0xFFFFFFFF.toInt() else 0x2EFFFFFF
            val midColor = if (p.isLight) 0x33FFFFFF else 0x0DFFFFFF
            highlight.strokeWidth = strokeW
            highlight.shader = LinearGradient(
                rect.left, rect.top, rect.left, rect.top + max(rect.height() * 0.55f, 1f),
                intArrayOf(topColor, midColor, Color.TRANSPARENT),
                floatArrayOf(0f, 0.35f, 1f),
                Shader.TileMode.CLAMP
            )
            highlight.alpha = alphaValue
            val inner = strokeW * 1.6f
            rect.inset(inner, inner)
            path.reset()
            path.addRoundRect(rect, (radius - inset - inner).coerceAtLeast(0f), (radius - inset - inner).coerceAtLeast(0f), Path.Direction.CW)
            canvas.drawPath(path, highlight)
            highlight.shader = null
            highlight.alpha = 255
        }
    }

    override fun setAlpha(alpha: Int) {
        alphaValue = alpha.coerceIn(0, 255)
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        colorFilterValue = colorFilter
        fill.colorFilter = colorFilter
        border.colorFilter = colorFilter
        highlight.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    override fun getConstantState(): Drawable.ConstantState? = null
}

/**
 * Blurred decorative backdrop layer that sits behind glass content. On Android 12+ this view is
 * blurred with RenderEffect at the user's chosen 0–24dp intensity.
 */
class GlassBackdropView @JvmOverloads constructor(
    context: Context,
    attrs: android.util.AttributeSet? = null
) : View(context, attrs) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var appliedKey = ""

    init {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        isClickable = false
        isFocusable = false
        refreshEffect()
    }

    fun refreshEffect() {
        val spec = Glass.spec(context)
        val key = "${spec.blurDp}_${spec.solid}"
        if (key == appliedKey) return
        appliedKey = key
        Glass.applyBlur(context, this)
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        appliedKey = ""
        refreshEffect()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w != oldw || h != oldh) {
            appliedKey = ""
            refreshEffect()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val spec = Glass.spec(context)
        if (spec.solid || spec.blurDp <= 0) return
        val p = PaletteManager.current(context)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val span = max(w, h)
        val c1 = if (p.isLight) 0x28000000 else 0x26FFFFFF
        val c2 = if (p.isLight) 0x18000000 else 0x1AFFFFFF
        val c3 = if (p.isLight) 0x10000000 else 0x14FFFFFF

        paint.shader = RadialGradient(w * 0.12f, h * 0.08f, span * 0.95f, c1, 0, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = RadialGradient(w * 0.92f, h * 0.22f, span * 0.8f, c2, 0, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = RadialGradient(w * 0.55f, h * 1.02f, span * 0.9f, c3, 0, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null
    }
}

/**
 * Rounded glass container: blurred backdrop + translucent glass drawable + optional content.
 * Used for sheets, dialogs, floating toolbars, settings group cards and tab cards.
 */
class GlassCard @JvmOverloads constructor(
    context: Context,
    val radiusDp: Float = 22f,
    private val solid: Boolean = false,
    private val level: Int = 0,
    private val withBackdrop: Boolean = true
) : FrameLayout(context) {

    private val palette = PaletteManager.current(context)
    private val backdrop: GlassBackdropView?

    init {
        background = Glass.drawable(context, radiusDp, palette, solid, level)
        clipToOutline = true
        outlineProvider = Glass.roundOutline(radiusDp * context.resources.displayMetrics.density)
        if (withBackdrop) {
            backdrop = GlassBackdropView(context)
            addView(backdrop, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        } else {
            backdrop = null
        }
    }

    fun refreshGlass() {
        val p = PaletteManager.current(context)
        background = Glass.drawable(context, radiusDp, p, solid, level)
        backdrop?.refreshEffect()
    }

    /** Adds content above the backdrop layer using FrameLayout.LayoutParams. */
    fun addContent(view: View, lp: LayoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)) {
        addView(view, lp)
    }
}
