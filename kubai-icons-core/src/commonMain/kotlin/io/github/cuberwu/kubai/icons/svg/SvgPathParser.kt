package io.github.cuberwu.kubai.icons.svg

import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.PathMeasure
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

private const val MEASURE_SCALE = 64f

/**
 * Parsed SVG path ready for Compose Canvas rendering, including per-subpath breakdown
 * for accurate total path-length computation with `pathLength="1"` dash effects.
 */
class ParsedSvgPath(
    val path: Path,
    val subpaths: List<Path>,
) {
    /** Total length summed across all contours/subpaths (measured at 64x scale for small viewBox accuracy). */
    val totalLength: Float by lazy(LazyThreadSafetyMode.NONE) {
        measureSubpathsWithMatrix(Matrix().apply { scale(MEASURE_SCALE, MEASURE_SCALE) })
    }

    /**
     * Measures the total arc length of this path after applying [transformMatrix] across all subpaths,
     * used for stroke-draw dash calculations on geometry-bent (`gx`/`gy`) line paths without reparsing SVG `d`.
     */
    internal fun measureTransformedLength(transformMatrix: SvgMatrix): Float {
        val combined = (SvgMatrix.scale(MEASURE_SCALE, MEASURE_SCALE) * transformMatrix).toComposeMatrix()
        return measureSubpathsWithMatrix(combined)
    }

    private fun measureSubpathsWithMatrix(matrix: Matrix): Float {
        val measure = PathMeasure()
        val scaled = Path()
        var total = 0f
        for (sp in subpaths) {
            scaled.reset()
            scaled.addPath(sp)
            scaled.transform(matrix)
            measure.setPath(scaled, false)
            total += measure.length / MEASURE_SCALE
        }
        return total
    }
}

/**
 * Complete SVG 1.1 / SVG 2 path `d` parser supporting all commands
 * (`M, m, L, l, H, h, V, v, C, c, S, s, Q, q, T, t, A, a, Z, z`)
 * including compact arc flags, scientific notation, and implicit command repetition (R7).
 */
object SvgPathParser {
    fun parse(
        d: String,
        fillType: PathFillType = PathFillType.NonZero,
    ): ParsedSvgPath {
        val fullPath = Path().apply { this.fillType = fillType }
        val subpaths = mutableListOf<Path>()
        var currentSubpath: Path? = null

        fun addToBoth(block: Path.() -> Unit) {
            fullPath.block()
            currentSubpath?.block()
        }

        val len = d.length
        var idx = 0

        fun skipSeparators() {
            while (idx < len) {
                val c = d[idx]
                if (c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == ',') {
                    idx++
                } else {
                    break
                }
            }
        }

        fun isCommandChar(c: Char): Boolean =
            c == 'M' || c == 'm' || c == 'L' || c == 'l' ||
                c == 'H' || c == 'h' || c == 'V' || c == 'v' ||
                c == 'C' || c == 'c' || c == 'S' || c == 's' ||
                c == 'Q' || c == 'q' || c == 'T' || c == 't' ||
                c == 'A' || c == 'a' || c == 'Z' || c == 'z'

        fun hasNextNumber(): Boolean {
            skipSeparators()
            if (idx >= len) return false
            val c = d[idx]
            return (c in '0'..'9') || c == '+' || c == '-' || c == '.'
        }

        fun readNumber(): Float {
            skipSeparators()
            val start = idx
            if (idx < len && (d[idx] == '+' || d[idx] == '-')) idx++
            while (idx < len && d[idx] in '0'..'9') idx++
            if (idx < len && d[idx] == '.') {
                idx++
                while (idx < len && d[idx] in '0'..'9') idx++
            }
            if (idx < len && (d[idx] == 'e' || d[idx] == 'E')) {
                val expPos = idx
                idx++
                if (idx < len && (d[idx] == '+' || d[idx] == '-')) idx++
                val digitStart = idx
                while (idx < len && d[idx] in '0'..'9') idx++
                if (idx == digitStart) {
                    idx = expPos
                }
            }
            if (idx == start) {
                throw IllegalArgumentException("Expected number at index $idx in SVG path: '$d'")
            }
            return d.substring(start, idx).toFloat()
        }

        fun readFlag(): Boolean {
            skipSeparators()
            if (idx >= len) {
                throw IllegalArgumentException("Unexpected end of SVG path while reading arc flag: '$d'")
            }
            val c = d[idx++]
            return when (c) {
                '0' -> false
                '1' -> true
                else -> throw IllegalArgumentException("Invalid SVG arc flag '$c' at index ${idx - 1} in '$d'")
            }
        }

        var curX = 0f
        var curY = 0f
        var startX = 0f
        var startY = 0f
        var lastCtrlX = 0f
        var lastCtrlY = 0f
        var prevCmd = '\u0000'
        var cmd = '\u0000'

        while (true) {
            skipSeparators()
            if (idx >= len) break
            val ch = d[idx]
            if (isCommandChar(ch)) {
                cmd = ch
                idx++
            } else if (cmd == '\u0000') {
                throw IllegalArgumentException("Expected SVG path command at index $idx in '$d'")
            }

            when (cmd) {
                'M', 'm' -> {
                    val rel = cmd == 'm'
                    var first = true
                    while (first || hasNextNumber()) {
                        val x = readNumber()
                        val y = readNumber()
                        val nx = if (rel) curX + x else x
                        val ny = if (rel) curY + y else y
                        if (first) {
                            val sp = Path().apply { this.fillType = fillType }
                            subpaths.add(sp)
                            currentSubpath = sp
                            addToBoth { moveTo(nx, ny) }
                            startX = nx
                            startY = ny
                            first = false
                            prevCmd = cmd
                            cmd = if (rel) 'l' else 'L'
                        } else {
                            addToBoth { lineTo(nx, ny) }
                            prevCmd = if (rel) 'l' else 'L'
                        }
                        curX = nx
                        curY = ny
                        lastCtrlX = curX
                        lastCtrlY = curY
                    }
                }

                'L', 'l' -> {
                    val rel = cmd == 'l'
                    do {
                        val x = readNumber()
                        val y = readNumber()
                        val nx = if (rel) curX + x else x
                        val ny = if (rel) curY + y else y
                        addToBoth { lineTo(nx, ny) }
                        curX = nx
                        curY = ny
                        lastCtrlX = curX
                        lastCtrlY = curY
                        prevCmd = cmd
                    } while (hasNextNumber())
                }

                'H', 'h' -> {
                    val rel = cmd == 'h'
                    do {
                        val x = readNumber()
                        val nx = if (rel) curX + x else x
                        addToBoth { lineTo(nx, curY) }
                        curX = nx
                        lastCtrlX = curX
                        lastCtrlY = curY
                        prevCmd = cmd
                    } while (hasNextNumber())
                }

                'V', 'v' -> {
                    val rel = cmd == 'v'
                    do {
                        val y = readNumber()
                        val ny = if (rel) curY + y else y
                        addToBoth { lineTo(curX, ny) }
                        curY = ny
                        lastCtrlX = curX
                        lastCtrlY = curY
                        prevCmd = cmd
                    } while (hasNextNumber())
                }

                'C', 'c' -> {
                    val rel = cmd == 'c'
                    do {
                        val x1 = readNumber()
                        val y1 = readNumber()
                        val x2 = readNumber()
                        val y2 = readNumber()
                        val x = readNumber()
                        val y = readNumber()
                        val ax1 = if (rel) curX + x1 else x1
                        val ay1 = if (rel) curY + y1 else y1
                        val ax2 = if (rel) curX + x2 else x2
                        val ay2 = if (rel) curY + y2 else y2
                        val ax = if (rel) curX + x else x
                        val ay = if (rel) curY + y else y
                        addToBoth { cubicTo(ax1, ay1, ax2, ay2, ax, ay) }
                        lastCtrlX = ax2
                        lastCtrlY = ay2
                        curX = ax
                        curY = ay
                        prevCmd = cmd
                    } while (hasNextNumber())
                }

                'S', 's' -> {
                    val rel = cmd == 's'
                    do {
                        val x2 = readNumber()
                        val y2 = readNumber()
                        val x = readNumber()
                        val y = readNumber()
                        val reflect = prevCmd == 'C' || prevCmd == 'c' || prevCmd == 'S' || prevCmd == 's'
                        val ax1 = if (reflect) 2f * curX - lastCtrlX else curX
                        val ay1 = if (reflect) 2f * curY - lastCtrlY else curY
                        val ax2 = if (rel) curX + x2 else x2
                        val ay2 = if (rel) curY + y2 else y2
                        val ax = if (rel) curX + x else x
                        val ay = if (rel) curY + y else y
                        addToBoth { cubicTo(ax1, ay1, ax2, ay2, ax, ay) }
                        lastCtrlX = ax2
                        lastCtrlY = ay2
                        curX = ax
                        curY = ay
                        prevCmd = cmd
                    } while (hasNextNumber())
                }

                'Q', 'q' -> {
                    val rel = cmd == 'q'
                    do {
                        val x1 = readNumber()
                        val y1 = readNumber()
                        val x = readNumber()
                        val y = readNumber()
                        val ax1 = if (rel) curX + x1 else x1
                        val ay1 = if (rel) curY + y1 else y1
                        val ax = if (rel) curX + x else x
                        val ay = if (rel) curY + y else y
                        addToBoth { quadraticTo(ax1, ay1, ax, ay) }
                        lastCtrlX = ax1
                        lastCtrlY = ay1
                        curX = ax
                        curY = ay
                        prevCmd = cmd
                    } while (hasNextNumber())
                }

                'T', 't' -> {
                    val rel = cmd == 't'
                    do {
                        val x = readNumber()
                        val y = readNumber()
                        val reflect = prevCmd == 'Q' || prevCmd == 'q' || prevCmd == 'T' || prevCmd == 't'
                        val ax1 = if (reflect) 2f * curX - lastCtrlX else curX
                        val ay1 = if (reflect) 2f * curY - lastCtrlY else curY
                        val ax = if (rel) curX + x else x
                        val ay = if (rel) curY + y else y
                        addToBoth { quadraticTo(ax1, ay1, ax, ay) }
                        lastCtrlX = ax1
                        lastCtrlY = ay1
                        curX = ax
                        curY = ay
                        prevCmd = cmd
                    } while (hasNextNumber())
                }

                'A', 'a' -> {
                    val rel = cmd == 'a'
                    do {
                        val rx = readNumber()
                        val ry = readNumber()
                        val xAxisRotation = readNumber()
                        val largeArc = readFlag()
                        val sweep = readFlag()
                        val x = readNumber()
                        val y = readNumber()
                        val ax = if (rel) curX + x else x
                        val ay = if (rel) curY + y else y
                        appendArc(
                            x1 = curX.toDouble(),
                            y1 = curY.toDouble(),
                            rxIn = rx.toDouble(),
                            ryIn = ry.toDouble(),
                            phiDeg = xAxisRotation.toDouble(),
                            largeArc = largeArc,
                            sweep = sweep,
                            x2 = ax.toDouble(),
                            y2 = ay.toDouble(),
                        ) { x1c, y1c, x2c, y2c, xec, yec ->
                            addToBoth { cubicTo(x1c, y1c, x2c, y2c, xec, yec) }
                        }
                        curX = ax
                        curY = ay
                        lastCtrlX = curX
                        lastCtrlY = curY
                        prevCmd = cmd
                    } while (hasNextNumber())
                }

                'Z', 'z' -> {
                    addToBoth { close() }
                    curX = startX
                    curY = startY
                    lastCtrlX = curX
                    lastCtrlY = curY
                    prevCmd = cmd
                }
            }
        }

        return ParsedSvgPath(fullPath, subpaths)
    }

    /**
     * Exact SVG 1.1 F.6.5–F.6.6 endpoint-to-center elliptical arc conversion
     * subdivided into cubic Bézier curves (<= 90° per segment).
     */
    private inline fun appendArc(
        x1: Double,
        y1: Double,
        rxIn: Double,
        ryIn: Double,
        phiDeg: Double,
        largeArc: Boolean,
        sweep: Boolean,
        x2: Double,
        y2: Double,
        emitCubic: (Float, Float, Float, Float, Float, Float) -> Unit,
    ) {
        if (x1 == x2 && y1 == y2) return
        var rx = abs(rxIn)
        var ry = abs(ryIn)
        if (rx == 0.0 || ry == 0.0) {
            emitCubic(x1.toFloat(), y1.toFloat(), x2.toFloat(), y2.toFloat(), x2.toFloat(), y2.toFloat())
            return
        }

        val phi = phiDeg * PI / 180.0
        val cosPhi = cos(phi)
        val sinPhi = sin(phi)

        val dx2 = (x1 - x2) / 2.0
        val dy2 = (y1 - y2) / 2.0
        val x1p = cosPhi * dx2 + sinPhi * dy2
        val y1p = -sinPhi * dx2 + cosPhi * dy2

        val lambda = (x1p * x1p) / (rx * rx) + (y1p * y1p) / (ry * ry)
        if (lambda > 1.0) {
            val scale = sqrt(lambda)
            rx *= scale
            ry *= scale
        }

        val rx2 = rx * rx
        val ry2 = ry * ry
        val x1p2 = x1p * x1p
        val y1p2 = y1p * y1p

        val num = max(0.0, rx2 * ry2 - rx2 * y1p2 - ry2 * x1p2)
        val den = rx2 * y1p2 + ry2 * x1p2
        val sq = if (den == 0.0) 0.0 else sqrt(num / den)
        val sign = if (largeArc == sweep) -1.0 else 1.0
        val cxp = sign * sq * (rx * y1p / ry)
        val cyp = sign * sq * (-ry * x1p / rx)

        val cx = cosPhi * cxp - sinPhi * cyp + (x1 + x2) / 2.0
        val cy = sinPhi * cxp + cosPhi * cyp + (y1 + y2) / 2.0

        val ux = (x1p - cxp) / rx
        val uy = (y1p - cyp) / ry
        val vx = (-x1p - cxp) / rx
        val vy = (-y1p - cyp) / ry

        val theta1 = atan2(uy, ux)
        var dTheta = atan2(ux * vy - uy * vx, ux * vx + uy * vy)
        if (!sweep && dTheta > 0.0) {
            dTheta -= 2.0 * PI
        } else if (sweep && dTheta < 0.0) {
            dTheta += 2.0 * PI
        }

        val segments = max(1, ceil(abs(dTheta) / (PI / 2.0)).toInt())
        val delta = dTheta / segments
        val alpha = (4.0 / 3.0) * tan(delta / 4.0)

        for (i in 0 until segments) {
            val t1 = theta1 + i * delta
            val t2 = t1 + delta
            val cos1 = cos(t1)
            val sin1 = sin(t1)
            val cos2 = cos(t2)
            val sin2 = sin(t2)

            val cp1u = cos1 - alpha * sin1
            val cp1v = sin1 + alpha * cos1
            val cp2u = cos2 + alpha * sin2
            val cp2v = sin2 - alpha * cos2

            val cp1x = (cx + cosPhi * (rx * cp1u) - sinPhi * (ry * cp1v)).toFloat()
            val cp1y = (cy + sinPhi * (rx * cp1u) + cosPhi * (ry * cp1v)).toFloat()
            val cp2x = (cx + cosPhi * (rx * cp2u) - sinPhi * (ry * cp2v)).toFloat()
            val cp2y = (cy + sinPhi * (rx * cp2u) + cosPhi * (ry * cp2v)).toFloat()
            val ex = if (i == segments - 1) x2.toFloat() else (cx + cosPhi * (rx * cos2) - sinPhi * (ry * sin2)).toFloat()
            val ey = if (i == segments - 1) y2.toFloat() else (cy + sinPhi * (rx * cos2) + cosPhi * (ry * sin2)).toFloat()

            emitCubic(cp1x, cp1y, cp2x, cp2y, ex, ey)
        }
    }
}
