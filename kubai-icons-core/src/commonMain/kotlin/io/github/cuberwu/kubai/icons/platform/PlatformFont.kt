package io.github.cuberwu.kubai.icons.platform

import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.font.FontFamily

/**
 * Unhinted vector outline for a single SVG `<text>` run anchored at baseline `(0, 0)`
 * in reference [emSize] units, paired with its shaped advance [width] in the same units.
 */
internal class PlatformTextOutline(
    val path: Path,
    val width: Float,
    val emSize: Float,
)

/**
 * Returns the platform UI sans-serif font family matching upstream SVG `FONT`
 * (`ui-sans-serif, system-ui, -apple-system, 'Segoe UI', sans-serif`).
 */
expect fun platformUiSansFontFamily(): FontFamily

/**
 * Optional unhinted vector outline extraction for SVG `<text>` nodes on platforms whose
 * default paragraph rasterizer applies integer vertical hinting (e.g. Windows DirectWrite).
 * Returns `null` when the platform should fall back to `TextMeasurer` + `drawText`.
 */
internal expect fun platformTextOutline(
    text: String,
    fontWeight: Int,
): PlatformTextOutline?
