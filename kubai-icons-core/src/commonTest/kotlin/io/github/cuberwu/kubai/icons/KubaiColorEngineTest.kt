package io.github.cuberwu.kubai.icons

import androidx.compose.ui.graphics.Color
import io.github.cuberwu.kubai.icons.color.KubaiColorEngine
import kotlin.math.floor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class KubaiColorEngineTest {
    private fun Color.toHex(): String {
        val r = floor(red * 255.0 + 0.5).toInt().coerceIn(0, 255)
        val g = floor(green * 255.0 + 0.5).toInt().coerceIn(0, 255)
        val b = floor(blue * 255.0 + 0.5).toInt().coerceIn(0, 255)
        return "#" + listOf(r, g, b).joinToString("") { it.toString(16).padStart(2, '0').uppercase() }
    }

    @Test
    fun tintMatchesUpstreamColorJs() {
        val refBlue = Color(0xFF5393FF)
        val pink = Color(0xFFEC4899)
        val lightBlue = Color(0xFF93BBFF)
        val deepBlue = Color(0xFF2F6FE0)

        // Exact expected values produced by upstream packages/core/src/color.js
        assertEquals("#EC4899", KubaiColorEngine.tint(refBlue, pink).toHex())
        assertEquals("#F38CBF", KubaiColorEngine.tint(lightBlue, pink).toHex())
        assertEquals("#BB3079", KubaiColorEngine.tint(deepBlue, pink).toHex())
    }

    @Test
    fun softenAndMuteMatchUpstreamColorJs() {
        val blue = Color(0xFF5393FF)
        // Exact expected values produced by upstream color.js / duotone.js / line.js
        assertEquals("#649EFF", KubaiColorEngine.soften(blue, 0.1f).toHex())
        assertEquals("#467BD6", KubaiColorEngine.mute(blue, 0f, 0.16f).toHex())
        assertEquals("#BAD4FF", KubaiColorEngine.duotoneLightTone(blue).toHex())
        assertEquals("#B7D2FF", KubaiColorEngine.lineLightTone(blue).toHex())
        assertEquals("#DDE9FF", KubaiColorEngine.lineFillTone(blue).toHex())
    }

    @Test
    fun usesEdgeMatchesUpstreamColorJs() {
        assertTrue(KubaiColorEngine.usesEdge(Color(0xFF5393FF)))
        assertTrue(KubaiColorEngine.usesEdge(Color(0xFF2F6FE0)))
        assertFalse(KubaiColorEngine.usesEdge(Color(0xFF89B5FF)))
    }

    @Test
    fun resolveBadgeColorRespectsDefaultSemanticAndCustom() {
        val primary = Color(0xFF112233)
        val semantic = 0xFF16A34AL
        val custom = Color(0xFFFF00AA)

        assertEquals(primary, KubaiColorEngine.resolveBadgeColor(KubaiBadgeColor.Default, semantic, primary))
        assertEquals(Color(semantic), KubaiColorEngine.resolveBadgeColor(KubaiBadgeColor.Semantic, semantic, primary))
        assertEquals(primary, KubaiColorEngine.resolveBadgeColor(KubaiBadgeColor.Semantic, null, primary))
        assertEquals(custom, KubaiColorEngine.resolveBadgeColor(KubaiBadgeColor.Custom(custom), semantic, primary))
    }
}
