package io.github.cuberwu.kubai.icons.color

import androidx.compose.ui.graphics.Color
import io.github.cuberwu.kubai.icons.KubaiBadgeColor
import kotlin.math.abs
import kotlin.math.floor

/**
 * Color derivation engine ported faithfully from upstream `packages/core/src/color.js`
 * as well as duotone (`duotone.js`) and line (`line.js`) color-mix rules.
 */
object KubaiColorEngine {
    // Reference blue (#5393FF) used by upstream color.js
    const val REF_R: Int = 83
    const val REF_G: Int = 147
    const val REF_B: Int = 255

    /** Default monochrome disc color for layered badges (`BADGE_TONE` in compose.js). */
    val LAYERED_BADGE_DEFAULT: Color = Color(0xFF33363D)

    /** Deep white-mark source tone used in layered `soft` variant (`#2F6FE0` in render.js). */
    private val SOFT_WHITE_SRC: Color = Color(47, 111, 224)

    /** Resolved palette for layered icons matching upstream `palette()` / `renderSVG()`. */
    data class LayeredPalette(
        val fill: Color,
        val edge: Color,
        val deep: Boolean,
    )

    private fun jsRound(v: Double): Int = floor(v + 0.5).toInt().coerceIn(0, 255)

    private fun Color.toRgbBytes(): IntArray = intArrayOf(
        jsRound(red * 255.0),
        jsRound(green * 255.0),
        jsRound(blue * 255.0),
    )

    private fun rgbColor(r: Int, g: Int, b: Int, alpha: Float = 1f): Color =
        Color(
            red = r.coerceIn(0, 255),
            green = g.coerceIn(0, 255),
            blue = b.coerceIn(0, 255),
            alpha = jsRound(alpha * 255.0),
        )

    /**
     * Exact tint from upstream `color.js`: moves a reference color [src] to the chosen accent [sel]
     * by its relative lightness against the reference blue.
     */
    fun tint(src: Color, sel: Color): Color {
        val s = src.toRgbBytes()
        val a = sel.toRgbBytes()
        val ref = intArrayOf(REF_R, REF_G, REF_B)
        val out = IntArray(3) { i ->
            val amt = if (i == 2) {
                (s[0] - ref[0]).toDouble() / (255 - ref[0])
            } else {
                (s[i] - ref[i]).toDouble() / (255 - ref[i])
            }
            val v = if (amt >= 0.0) {
                a[i] + (255 - a[i]) * amt
            } else {
                a[i] * (1.0 + amt)
            }
            jsRound(v)
        }
        return rgbColor(out[0], out[1], out[2], sel.alpha)
    }

    /** Lifts [color] toward white by [k] (`soften` in color.js). */
    fun soften(color: Color, k: Float): Color {
        val c = color.toRgbBytes()
        val kd = k.toDouble()
        return rgbColor(
            jsRound(c[0] + (255 - c[0]) * kd),
            jsRound(c[1] + (255 - c[1]) * kd),
            jsRound(c[2] + (255 - c[2]) * kd),
            color.alpha,
        )
    }

    /** Pulls [color] toward its luminance grey by [sat], then darkens by [dark] (`mute` in color.js). */
    fun mute(color: Color, sat: Float, dark: Float): Color {
        val c = color.toRgbBytes()
        val g = 0.3 * c[0] + 0.59 * c[1] + 0.11 * c[2]
        val sd = sat.toDouble()
        val dd = dark.toDouble()
        return rgbColor(
            jsRound((c[0] + (g - c[0]) * sd) * (1.0 - dd)),
            jsRound((c[1] + (g - c[1]) * sd) * (1.0 - dd)),
            jsRound((c[2] + (g - c[2]) * sd) * (1.0 - dd)),
            color.alpha,
        )
    }

    /** Outlines and deep marks follow the edge color; lighter colors follow the fill (`usesEdge` in color.js). */
    fun usesEdge(src: Color): Boolean = src.toRgbBytes()[0] <= REF_R

    /**
     * Exact sRGB color mixing equivalent to CSS `color-mix(in srgb, [color] (share*100)%, [target])`.
     */
    fun mixSrgb(color: Color, share: Float, target: Color): Color {
        val c = color.toRgbBytes()
        val t = target.toRgbBytes()
        val s = share.toDouble()
        val inv = 1.0 - s
        return rgbColor(
            jsRound(c[0] * s + t[0] * inv),
            jsRound(c[1] * s + t[1] * inv),
            jsRound(c[2] * s + t[2] * inv),
            color.alpha,
        )
    }

    /** CSS-form tint matching upstream `cssTint()` in color.js. */
    fun cssTint(src: Color, base: Color): Color {
        val s = src.toRgbBytes()
        val amt = (
            (s[0] - REF_R).toDouble() / (255 - REF_R) +
                (s[1] - REF_G).toDouble() / (255 - REF_G)
            ) / 2.0
        if (abs(amt) < 0.005) return base
        return if (amt > 0.0) {
            mixSrgb(base, (1.0 - amt).toFloat(), Color.White)
        } else {
            mixSrgb(base, (1.0 + amt).toFloat(), Color.Black)
        }
    }

    /**
     * Resolved layered palette matching upstream `palette()` / `renderSVG()`.
     */
    fun layeredPalette(accent: Color, soft: Boolean): LayeredPalette =
        if (soft) {
            LayeredPalette(
                fill = soften(accent, 0.1f),
                edge = mute(accent, 0f, 0.16f),
                deep = true,
            )
        } else {
            LayeredPalette(
                fill = accent,
                edge = accent,
                deep = false,
            )
        }

    /** Resolves white marks (`data-w`) on layered icons for the active palette. */
    fun layeredWhite(palette: LayeredPalette): Color =
        if (palette.deep) tint(SOFT_WHITE_SRC, palette.edge) else Color.White

    /** Resolves top stop of a `pure` layered gradient (`pureTop` in render.js). */
    fun layeredPureTop(base: Color, palette: LayeredPalette): Color =
        if (palette.deep) soften(base, 0.72f) else base

    /** Duotone light tone: `color-mix(in srgb, currentColor 40%, #fff)` (`duotone.js`). */
    fun duotoneLightTone(primary: Color): Color = mixSrgb(primary, 0.40f, Color.White)

    /** Line light tone: `color-mix(in srgb, currentColor 42%, #fff)` (`line.js`). */
    fun lineLightTone(primary: Color, background: Color = Color.White): Color =
        mixSrgb(primary, 0.42f, background)

    /** Line solid-tint fill tone: `color-mix(in srgb, currentColor 20%, #fff)` (`line.js`). */
    fun lineFillTone(primary: Color, background: Color = Color.White): Color =
        mixSrgb(primary, 0.20f, background)

    /**
     * Resolves corner badge color for duotone and line icons (R6, A26):
     * - [KubaiBadgeColor.Custom]: uses the provided custom color
     * - [KubaiBadgeColor.Semantic]: uses [semanticTone] if present, else [fallback]
     * - [KubaiBadgeColor.Default]: uses [fallback] (icon primary color for duotone/line, monochrome disc for layered)
     */
    fun resolveBadgeColor(
        badgeColor: KubaiBadgeColor,
        semanticTone: Long?,
        fallback: Color,
    ): Color = when (badgeColor) {
        KubaiBadgeColor.Default -> fallback
        KubaiBadgeColor.Semantic -> semanticTone?.let { Color(it) } ?: fallback
        is KubaiBadgeColor.Custom -> badgeColor.color
    }
}
