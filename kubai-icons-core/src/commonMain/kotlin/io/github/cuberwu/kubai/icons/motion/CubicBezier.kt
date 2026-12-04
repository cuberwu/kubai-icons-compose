package io.github.cuberwu.kubai.icons.motion

import kotlin.math.abs

/**
 * Exact double-precision port of upstream `bezier(x1, y1, x2, y2)` from
 * `upstream/kubai-icons/packages/core/src/duotone.js`.
 *
 * Solves `x(t) = x` via up to 8 Newton-Raphson iterations (`|e| < 1e-5`, `|dx/dt| >= 1e-6`)
 * and evaluates `y(t)`, matching CSS / upstream JS IEEE-754 arithmetic including overshoot curves
 * where `y1` or `y2` lies outside `[0, 1]` (e.g. `cubic-bezier(0.34, 1.56, 0.64, 1)`).
 */
class CubicBezierEasing(
    val x1: Double,
    val y1: Double,
    val x2: Double,
    val y2: Double,
) {
    private val cx: Double = 3.0 * x1
    private val bx: Double = 3.0 * (x2 - x1) - cx
    private val ax: Double = 1.0 - cx - bx

    private val cy: Double = 3.0 * y1
    private val by: Double = 3.0 * (y2 - y1) - cy
    private val ay: Double = 1.0 - cy - by

    private fun sampleX(t: Double): Double = ((ax * t + bx) * t + cx) * t

    private fun sampleY(t: Double): Double = ((ay * t + by) * t + cy) * t

    private fun sampleDerivativeX(t: Double): Double = (3.0 * ax * t + 2.0 * bx) * t + cx

    fun transform(x: Double): Double {
        if (x <= 0.0) return 0.0
        if (x >= 1.0) return 1.0
        var t = x
        for (i in 0 until 8) {
            val e = sampleX(t) - x
            if (abs(e) < 1e-5) break
            val d = sampleDerivativeX(t)
            if (abs(d) < 1e-6) break
            t -= e / d
        }
        return sampleY(t)
    }
}
