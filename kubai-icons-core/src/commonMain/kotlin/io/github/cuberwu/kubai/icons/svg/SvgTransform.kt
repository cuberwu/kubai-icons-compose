package io.github.cuberwu.kubai.icons.svg

import androidx.compose.ui.graphics.Matrix
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * 2D affine matrix `[a, b, c, d, e, f]` matching SVG `matrix(a b c d e f)`:
 * `x' = a*x + c*y + e`, `y' = b*x + d*y + f`.
 */
data class SvgMatrix(
    val a: Float = 1f,
    val b: Float = 0f,
    val c: Float = 0f,
    val d: Float = 1f,
    val e: Float = 0f,
    val f: Float = 0f,
) {
    val isIdentity: Boolean
        get() = a == 1f && b == 0f && c == 0f && d == 1f && e == 0f && f == 0f

    operator fun times(other: SvgMatrix): SvgMatrix = SvgMatrix(
        a = a * other.a + c * other.b,
        b = b * other.a + d * other.b,
        c = a * other.c + c * other.d,
        d = b * other.c + d * other.d,
        e = a * other.e + c * other.f + e,
        f = b * other.e + d * other.f + f,
    )

    /** Converts this 2D SVG affine matrix to a Compose 4x4 column-major [Matrix]. */
    fun toComposeMatrix(): Matrix {
        val m = Matrix()
        val v = m.values
        v[0] = a
        v[1] = b
        v[4] = c
        v[5] = d
        v[12] = e
        v[13] = f
        return m
    }

    companion object {
        val IDENTITY = SvgMatrix()

        fun translate(tx: Float, ty: Float = 0f): SvgMatrix =
            SvgMatrix(e = tx, f = ty)

        fun scale(sx: Float, sy: Float = sx): SvgMatrix =
            SvgMatrix(a = sx, d = sy)

        fun rotate(deg: Float, cx: Float = 0f, cy: Float = 0f): SvgMatrix {
            val rad = deg * PI / 180.0
            val c = cos(rad).toFloat()
            val s = sin(rad).toFloat()
            return SvgMatrix(
                a = c,
                b = s,
                c = -s,
                d = c,
                e = cx - c * cx + s * cy,
                f = cy - s * cx - c * cy,
            )
        }

        fun skewX(deg: Float): SvgMatrix =
            SvgMatrix(c = tan(deg * PI / 180.0).toFloat())

        fun skewY(deg: Float): SvgMatrix =
            SvgMatrix(b = tan(deg * PI / 180.0).toFloat())
    }
}

/**
 * Parser for SVG `transform="..."` strings supporting `translate`, `scale`, `rotate`, `skewX`, `skewY`, and `matrix`.
 */
object SvgTransformParser {
    private val OP_REGEX = Regex("""(\w+)\s*\(([^)]*)\)""")
    private val NUM_REGEX = Regex("""[-+]?(?:\d+\.?\d*|\.\d+)(?:[eE][-+]?\d+)?""")

    fun parse(transform: String?): SvgMatrix {
        if (transform.isNullOrBlank()) return SvgMatrix.IDENTITY
        var acc = SvgMatrix.IDENTITY
        for (match in OP_REGEX.findAll(transform)) {
            val name = match.groupValues[1]
            val args = NUM_REGEX.findAll(match.groupValues[2]).map { it.value.toFloat() }.toList()
            val next = when (name) {
                "translate" -> SvgMatrix.translate(
                    tx = args.getOrElse(0) { 0f },
                    ty = args.getOrElse(1) { 0f },
                )

                "scale" -> SvgMatrix.scale(
                    sx = args.getOrElse(0) { 1f },
                    sy = args.getOrElse(1) { args.getOrElse(0) { 1f } },
                )

                "rotate" -> SvgMatrix.rotate(
                    deg = args.getOrElse(0) { 0f },
                    cx = args.getOrElse(1) { 0f },
                    cy = args.getOrElse(2) { 0f },
                )

                "skewX" -> SvgMatrix.skewX(args.getOrElse(0) { 0f })
                "skewY" -> SvgMatrix.skewY(args.getOrElse(0) { 0f })
                "matrix" -> if (args.size >= 6) {
                    SvgMatrix(args[0], args[1], args[2], args[3], args[4], args[5])
                } else {
                    SvgMatrix.IDENTITY
                }

                else -> SvgMatrix.IDENTITY
            }
            acc = acc * next
        }
        return acc
    }
}
