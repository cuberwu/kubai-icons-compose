package io.github.cuberwu.kubai.icons.platform

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path as ComposePath
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import org.jetbrains.skia.Font as SkFont
import org.jetbrains.skia.FontHinting
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle
import org.jetbrains.skia.Typeface
import org.jetbrains.skia.shaper.Shaper
import java.io.File
import java.util.concurrent.ConcurrentHashMap

private const val OUTLINE_EM_SIZE = 100f

private val cachedDesktopUiSans: FontFamily by lazy {
    val winDir = System.getenv("WINDIR") ?: System.getenv("SystemRoot")
    if (winDir != null) {
        val fontsDir = File(winDir, "Fonts")
        val regular = File(fontsDir, "segoeui.ttf")
        val bold = File(fontsDir, "segoeuib.ttf")
        if (regular.isFile && bold.isFile) {
            return@lazy FontFamily(
                Font(file = regular, weight = FontWeight.Normal),
                Font(file = bold, weight = FontWeight.Bold),
            )
        }
    }
    FontFamily.SansSerif
}

private data class DesktopTypefaces(
    val regular: Typeface?,
    val bold: Typeface?,
    val fallbackRegular: Typeface?,
    val fallbackBold: Typeface?,
)

private val cachedTypefaces: DesktopTypefaces by lazy {
    val mgr = FontMgr.default
    val winDir = System.getenv("WINDIR") ?: System.getenv("SystemRoot")
    fun loadFile(name: String): Typeface? {
        if (winDir == null) return null
        val f = File(File(winDir, "Fonts"), name)
        return if (f.isFile) mgr.makeFromFile(f.absolutePath) else null
    }
    val regular = loadFile("segoeui.ttf")
        ?: mgr.matchFamilyStyle("Segoe UI", FontStyle.NORMAL)
        ?: mgr.matchFamilyStyle(null, FontStyle.NORMAL)
    val bold = loadFile("segoeuib.ttf")
        ?: mgr.matchFamilyStyle("Segoe UI", FontStyle.BOLD)
        ?: mgr.matchFamilyStyle(null, FontStyle.BOLD)
        ?: regular
    val fallbackRegular = loadFile("msyh.ttc")
    val fallbackBold = loadFile("msyhbd.ttc") ?: fallbackRegular
    DesktopTypefaces(regular, bold, fallbackRegular, fallbackBold)
}

private data class OutlineKey(val text: String, val bold: Boolean)

private val outlineCache = ConcurrentHashMap<OutlineKey, PlatformTextOutline>()

private fun makeUnhintedFont(typeface: Typeface): SkFont =
    SkFont(typeface, OUTLINE_EM_SIZE).apply {
        hinting = FontHinting.NONE
        isLinearMetrics = true
        isSubpixel = true
        isBaselineSnapped = false
    }

private fun resolveTypefaceForRun(text: String, bold: Boolean): Typeface? {
    val tfs = cachedTypefaces
    val primary = if (bold) tfs.bold else tfs.regular
    if (primary != null) {
        val testFont = makeUnhintedFont(primary)
        val glyphs = testFont.getStringGlyphs(text)
        testFont.close()
        if (glyphs.isNotEmpty() && glyphs.all { it.toInt() != 0 }) {
            return primary
        }
    }
    val fallback = if (bold) tfs.fallbackBold else tfs.fallbackRegular
    if (fallback != null) {
        val testFont = makeUnhintedFont(fallback)
        val glyphs = testFont.getStringGlyphs(text)
        testFont.close()
        if (glyphs.isNotEmpty() && glyphs.all { it.toInt() != 0 }) {
            return fallback
        }
    }
    val cp = text.codePointAt(0)
    val style = if (bold) FontStyle.BOLD else FontStyle.NORMAL
    return FontMgr.default.matchFamilyStyleCharacter(null, style, null, cp) ?: primary
}

actual fun platformUiSansFontFamily(): FontFamily = cachedDesktopUiSans

internal actual fun platformTextOutline(
    text: String,
    fontWeight: Int,
): PlatformTextOutline? {
    if (text.isEmpty()) return null
    val bold = fontWeight >= 600
    val key = OutlineKey(text, bold)
    outlineCache[key]?.let { return it }

    val typeface = resolveTypefaceForRun(text, bold) ?: return null
    val skFont = makeUnhintedFont(typeface)
    val shaper = Shaper.make()
    try {
        val line = shaper.shapeLine(text, skFont)
        try {
            val glyphs = line.glyphs
            val positions = line.positions
            val width = line.width
            if (glyphs.isEmpty() || positions.size < glyphs.size * 2) return null

            val combined = ComposePath()
            for (i in glyphs.indices) {
                val glyphPath = skFont.getPath(glyphs[i]) ?: continue
                try {
                    val gx = positions[i * 2]
                    val gy = positions[i * 2 + 1]
                    combined.addPath(glyphPath.asComposePath(), Offset(gx, gy))
                } finally {
                    glyphPath.close()
                }
            }
            val result = PlatformTextOutline(
                path = combined,
                width = width,
                emSize = OUTLINE_EM_SIZE,
            )
            outlineCache.putIfAbsent(key, result)
            return outlineCache[key] ?: result
        } finally {
            line.close()
        }
    } finally {
        shaper.close()
        skFont.close()
    }
}
