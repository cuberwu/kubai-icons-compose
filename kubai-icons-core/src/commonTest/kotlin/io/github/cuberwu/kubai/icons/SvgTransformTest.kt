package io.github.cuberwu.kubai.icons

import io.github.cuberwu.kubai.icons.svg.SvgMatrix
import io.github.cuberwu.kubai.icons.svg.SvgTransformParser
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

class SvgTransformTest {
    private fun assertNear(expected: Float, actual: Float, eps: Float = 1e-4f) {
        assertTrue(abs(expected - actual) <= eps, "Expected $expected but got $actual")
    }

    @Test
    fun parsesTranslateRotateScaleChain() {
        val m = SvgTransformParser.parse("translate(8 8) rotate(90) scale(2 0.5) translate(-8 -8)")
        // Point (10, 8) -> translate(-8,-8) => (2,0) -> scale(2,0.5) => (4,0) -> rotate(90) => (0,4) -> translate(8,8) => (8,12)
        val x = m.a * 10f + m.c * 8f + m.e
        val y = m.b * 10f + m.d * 8f + m.f
        assertNear(8f, x)
        assertNear(12f, y)
    }

    @Test
    fun parsesRotateAboutPivot() {
        val m = SvgTransformParser.parse("rotate(180 8 8)")
        val x = m.a * 10f + m.c * 9f + m.e
        val y = m.b * 10f + m.d * 9f + m.f
        assertNear(6f, x)
        assertNear(7f, y)
    }

    @Test
    fun emptyTransformReturnsIdentity() {
        val m = SvgTransformParser.parse("")
        assertTrue(m == SvgMatrix.IDENTITY)
    }
}
