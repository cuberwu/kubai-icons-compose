package io.github.cuberwu.kubai.icons

import io.github.cuberwu.kubai.icons.svg.SvgPathParser
import kotlin.math.PI
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SvgPathParserTest {
    private fun assertNear(expected: Float, actual: Float, eps: Float = 0.05f) {
        assertTrue(abs(expected - actual) <= eps, "Expected $expected +- $eps, got $actual")
    }

    @Test
    fun supportsAllSvgPathCommands() {
        val allCmds = buildString {
            append("M1 2 l3 4 L6 2 H10 h2 V8 v2 ")
            append("C12 12 10 14 8 14 c-2 0 -3 -1 -4 -2 ")
            append("S2 10 2 8 s1 -2 2 -2 ")
            append("Q6 4 8 6 q2 2 4 0 ")
            append("T14 6 t-2 -2 ")
            append("A2 2 0 0112 2 a1.5 1.5 0 10-3 0 Z ")
            append("m1 1 l2 0 z")
        }
        val parsed = SvgPathParser.parse(allCmds)
        assertEquals(2, parsed.subpaths.size)
        assertTrue(parsed.totalLength > 10f)
        val bounds = parsed.path.getBounds()
        assertTrue(bounds.width > 0f && bounds.height > 0f)
    }

    @Test
    fun arcLengthMatchesCircleCircumference() {
        val r = 5f
        val d = "M${8 - r} 8A$r $r 0 1 1 ${8 + r} 8A$r $r 0 1 1 ${8 - r} 8Z"
        val parsed = SvgPathParser.parse(d)
        assertNear((2.0 * PI * r).toFloat(), parsed.totalLength, eps = 0.1f)
    }

    @Test
    fun parsesScientificNotationAndCompactNumbers() {
        val d = "M1e0-2.5L.5.5A3 3 0 106.5.5Z"
        val parsed = SvgPathParser.parse(d)
        assertEquals(1, parsed.subpaths.size)
        assertTrue(parsed.totalLength > 1f)
    }
}
