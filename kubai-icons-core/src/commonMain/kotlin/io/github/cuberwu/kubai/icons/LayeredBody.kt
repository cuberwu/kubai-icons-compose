package io.github.cuberwu.kubai.icons

/**
 * Named color roles for layered icons (R5, A6).
 *
 * Generated layered icon data stores ONLY these semantic palette roles rather than
 * hardcoded primary color hexes. At draw time [io.github.cuberwu.kubai.icons.render.LayeredRenderer]
 * resolves each role dynamically from the active `color`, `variant` (`COLOR` / `SOFT`),
 * and `badgeColor` (`Default` / `Semantic` / `Custom`).
 */
enum class LayeredColorRole {
    /** Primary outline / accent edge shade (`#5393FF`, follows edge color). */
    EDGE_PRIMARY,

    /** Deep mark fill/stroke (`#2F6FE0`, follows edge color). */
    DEEP,

    /** Darker edge shade (`#4389FF`, follows edge color). */
    DARK_EDGE,

    /** Darker banded gradient fill shade (`#4389FF`, follows fill color). */
    DARK_FILL,

    /** Mid fill shade (`#6BA2FF`, follows fill color). */
    MID_FILL,

    /** Lower gradient bottom stop (`#7FAEFF`, follows fill color). */
    LO_BOT,

    /** Lower banded gradient mid stop (`#81B0FF`, follows fill color). */
    LO_MID,

    /** Upper banded gradient band stop / soft mark (`#89B5FF`, follows fill color). */
    UP_BAND,

    /** Lower gradient top stop (`#93BBFF`, follows fill color). */
    LO_TOP,

    /** Banded gradient final stop (`#97BEFF`, follows fill color). */
    BAND_END,

    /** Upper gradient bottom stop (`#ADCBFF`, follows fill color). */
    UP_BOT,

    /** Upper banded gradient mid stop (`#B2CEFF`, follows fill color). */
    UP_MID,

    /** Upper gradient top stop (`#CCDFFF`, follows fill color). */
    UP_TOP,

    /** Light content line stroke (`#D3E2FC`, follows fill color). */
    LINE,

    /** Top stop of a `pure(#2F6FE0)` gradient (lifted toward white in `soft` variant). */
    PURE_DEEP,

    /** Top stop of a `pure(#4389FF)` gradient (lifted toward white in `soft` variant). */
    PURE_DARK,

    /** Top stop of a `pure(#5393FF)` gradient (lifted toward white in `soft` variant). */
    PURE_PRIMARY,

    /** Top stop of a `pure(#6BA2FF)` gradient (lifted toward white in `soft` variant). */
    PURE_MID,

    /** Corner badge disc color (monochrome `#33363D` by default, or `semantic` / custom `badgeColor`). */
    BADGE,

    /** White mark on mid-tone body (`data-w`: white in `color` variant, deep tint in `soft` variant). */
    WHITE_MARK,
}

/**
 * Paint role for any layered SVG fill, stroke, or gradient stop.
 */
sealed interface LayeredColor {
    data object None : LayeredColor
    data object Black : LayeredColor

    /** Literal `#FFFFFF` surface (e.g. paper sheet or mask background) that remains white in `soft` variant. */
    data object PureWhite : LayeredColor

    data class Role(val role: LayeredColorRole) : LayeredColor

    /** References `LayeredBody.gradients[index]`. */
    data class Gradient(val index: Int) : LayeredColor

    /**
     * General dimensionless lightness-shift fallback for any future upstream tint shade
     * not in the standard 20-entry [LayeredColorRole] table (stores zero hex literals).
     */
    data class CustomTint(
        val amtR: Float,
        val amtG: Float,
        val edge: Boolean,
        val pureTop: Boolean = false,
        val badge: Boolean = false,
    ) : LayeredColor
}

enum class LayeredStrokeCap {
    BUTT,
    ROUND,
    SQUARE,
}

enum class LayeredStrokeJoin {
    MITER,
    ROUND,
    BEVEL,
}

enum class LayeredTextAnchor {
    START,
    MIDDLE,
    END,
}

data class LayeredGradientStop(
    val offset: Float,
    val color: LayeredColor,
)

data class LayeredGradient(
    val x1: Float = 0f,
    val y1: Float = 0f,
    val x2: Float = 0f,
    val y2: Float = 1f,
    val userSpaceOnUse: Boolean = false,
    val stops: List<LayeredGradientStop>,
)

data class LayeredClipPath(
    val nodes: List<LayeredNode>,
)

data class LayeredMask(
    val x: Float = -40f,
    val y: Float = -40f,
    val width: Float = 111f,
    val height: Float = 109f,
    val nodes: List<LayeredNode>,
)

/**
 * Filter-free SVG element node for layered icons (R5, R7, A24).
 */
sealed interface LayeredNode {
    /** Index for animated channel lookup, or `-1` if this node has no animated attributes. */
    val animId: Int
    val transformSkeleton: String
    val transformValues: FloatArray
    val opacity: Float
    val clipPathIndex: Int
    val maskIndex: Int

    class Group(
        val children: List<LayeredNode>,
        override val animId: Int = -1,
        override val transformSkeleton: String = "",
        override val transformValues: FloatArray = EMPTY_FLOAT_ARRAY,
        override val opacity: Float = 1f,
        override val clipPathIndex: Int = -1,
        override val maskIndex: Int = -1,
    ) : LayeredNode

    class Path(
        val pathSkeleton: String,
        val pathNumbers: FloatArray,
        val fill: LayeredColor = LayeredColor.None,
        val fillOpacity: Float = 1f,
        val fillRuleEvenOdd: Boolean = false,
        val stroke: LayeredColor = LayeredColor.None,
        val strokeWidth: Float = 1f,
        val strokeOpacity: Float = 1f,
        val strokeCap: LayeredStrokeCap = LayeredStrokeCap.BUTT,
        val strokeJoin: LayeredStrokeJoin = LayeredStrokeJoin.MITER,
        val dashArray: FloatArray? = null,
        val dashOffset: Float = 0f,
        val pathLength: Float? = null,
        override val animId: Int = -1,
        override val transformSkeleton: String = "",
        override val transformValues: FloatArray = EMPTY_FLOAT_ARRAY,
        override val opacity: Float = 1f,
        override val clipPathIndex: Int = -1,
        override val maskIndex: Int = -1,
    ) : LayeredNode

    class Circle(
        val cx: Float = 0f,
        val cy: Float = 0f,
        val r: Float = 0f,
        val fill: LayeredColor = LayeredColor.None,
        val fillOpacity: Float = 1f,
        val stroke: LayeredColor = LayeredColor.None,
        val strokeWidth: Float = 1f,
        val strokeOpacity: Float = 1f,
        val strokeCap: LayeredStrokeCap = LayeredStrokeCap.BUTT,
        val dashArray: FloatArray? = null,
        val dashOffset: Float = 0f,
        override val animId: Int = -1,
        override val transformSkeleton: String = "",
        override val transformValues: FloatArray = EMPTY_FLOAT_ARRAY,
        override val opacity: Float = 1f,
        override val clipPathIndex: Int = -1,
        override val maskIndex: Int = -1,
    ) : LayeredNode

    class Ellipse(
        val cx: Float = 0f,
        val cy: Float = 0f,
        val rx: Float = 0f,
        val ry: Float = 0f,
        val fill: LayeredColor = LayeredColor.None,
        val fillOpacity: Float = 1f,
        val stroke: LayeredColor = LayeredColor.None,
        val strokeWidth: Float = 1f,
        val strokeOpacity: Float = 1f,
        override val animId: Int = -1,
        override val transformSkeleton: String = "",
        override val transformValues: FloatArray = EMPTY_FLOAT_ARRAY,
        override val opacity: Float = 1f,
        override val clipPathIndex: Int = -1,
        override val maskIndex: Int = -1,
    ) : LayeredNode

    class Rect(
        val x: Float = 0f,
        val y: Float = 0f,
        val width: Float = 0f,
        val height: Float = 0f,
        val rx: Float = 0f,
        val ry: Float = 0f,
        val fill: LayeredColor = LayeredColor.None,
        val fillOpacity: Float = 1f,
        val stroke: LayeredColor = LayeredColor.None,
        val strokeWidth: Float = 1f,
        val strokeOpacity: Float = 1f,
        override val animId: Int = -1,
        override val transformSkeleton: String = "",
        override val transformValues: FloatArray = EMPTY_FLOAT_ARRAY,
        override val opacity: Float = 1f,
        override val clipPathIndex: Int = -1,
        override val maskIndex: Int = -1,
    ) : LayeredNode

    class Text(
        val text: String,
        val x: Float = 0f,
        val y: Float = 0f,
        val fontSize: Float = 8.4f,
        val fontWeight: Int = 700,
        val textAnchor: LayeredTextAnchor = LayeredTextAnchor.MIDDLE,
        val fill: LayeredColor = LayeredColor.None,
        val fillOpacity: Float = 1f,
        override val animId: Int = -1,
        override val transformSkeleton: String = "",
        override val transformValues: FloatArray = EMPTY_FLOAT_ARRAY,
        override val opacity: Float = 1f,
        override val clipPathIndex: Int = -1,
        override val maskIndex: Int = -1,
    ) : LayeredNode
}

/**
 * Classified animated SVG attributes supported by recorded layered tracks (R8 Step 2).
 */
enum class LayeredAttr {
    D,
    TRANSFORM,
    OPACITY,
    FILL_OPACITY,
    STROKE_OPACITY,
    CX,
    CY,
    R,
    RX,
    RY,
    X,
    Y,
    WIDTH,
    HEIGHT,
    STROKE_WIDTH,
    STROKE_DASHOFFSET,
    STROKE_DASHARRAY,
}

/**
 * Declares one animated attribute channel shared across one or more [animIds].
 * Deduplicating identical channels (e.g. fill + seam underlap + outline + mask path)
 * keeps generated icon data compact without changing runtime semantics.
 */
class LayeredChannel(
    val animIds: IntArray,
    val attr: LayeredAttr,
)

/**
 * Sampled numeric keyframes for a single [channelIndex] along one [LayeredTrack].
 *
 * - If [constant] is `true`, [values] holds a single pose and [skeletonId] identifies its skeleton.
 * - If [skeletonIds] is `null` (and not [constant]), the skeleton is fixed to [skeletonId] across
 *   all `S = track.times.size` samples and [values] packs `S` equal-sized slices consecutively.
 * - If [skeletonIds] is non-null, sample `s` uses `body.skeletons[skeletonIds[s]]` and slice
 *   `values[offsets[s] until offsets[s + 1]]`.
 */
class LayeredChannelTrack(
    val channelIndex: Int,
    val constant: Boolean = false,
    val skeletonId: Int = -1,
    val skeletonIds: IntArray? = null,
    val offsets: IntArray? = null,
    val values: FloatArray = EMPTY_FLOAT_ARRAY,
)

/**
 * Adaptively sampled motion track between pose [fromPose] and pose [toPose] over 460 ms (R8, R9).
 *
 * Pose encoding:
 * - Normal icon (`tap == false`): `0 = rest (hover=false)`, `1 = triggered (hover=true)`
 * - Tap icon (`tap == true`): `bit 0 = hover`, `bit 1 = active` (`0..3`)
 */
class LayeredTrack(
    val fromPose: Int,
    val toPose: Int,
    val reversible: Boolean = false,
    val times: FloatArray,
    val breakpoints: IntArray = EMPTY_INT_ARRAY,
    val channels: List<LayeredChannelTrack>,
)

/**
 * Complete filter-free element tree and recorded adaptive-sampled motion tracks
 * for one layered icon (R5, R7, R8, R9, A24).
 */
class LayeredBody(
    val gradients: List<LayeredGradient> = emptyList(),
    val clipPaths: List<LayeredClipPath> = emptyList(),
    val masks: List<LayeredMask> = emptyList(),
    val nodes: List<LayeredNode>,
    val skeletons: List<String> = emptyList(),
    val channels: List<LayeredChannel> = emptyList(),
    val tracks: List<LayeredTrack> = emptyList(),
) : KubaiIconBody

internal val EMPTY_FLOAT_ARRAY: FloatArray = FloatArray(0)
internal val EMPTY_INT_ARRAY: IntArray = IntArray(0)

/**
 * Decodes space-separated float chunks into a packed [FloatArray].
 * Chunked strings keep generated Kotlin data files fast to compile and well below
 * JVM method bytecode & constant-pool string limits.
 */
fun layeredFloats(vararg chunks: String): FloatArray {
    var totalCount = 0
    for (chunk in chunks) {
        totalCount += countWhitespaceTokens(chunk)
    }
    if (totalCount == 0) return EMPTY_FLOAT_ARRAY
    val out = FloatArray(totalCount)
    var outIdx = 0
    for (chunk in chunks) {
        val len = chunk.length
        var i = 0
        while (i < len) {
            while (i < len && chunk[i] <= ' ') i++
            if (i >= len) break
            val start = i
            while (i < len && chunk[i] > ' ') i++
            out[outIdx++] = chunk.substring(start, i).toFloat()
        }
    }
    return out
}

/** Decodes space-separated integer chunks into a packed [IntArray]. */
fun layeredInts(vararg chunks: String): IntArray {
    var totalCount = 0
    for (chunk in chunks) {
        totalCount += countWhitespaceTokens(chunk)
    }
    if (totalCount == 0) return EMPTY_INT_ARRAY
    val out = IntArray(totalCount)
    var outIdx = 0
    for (chunk in chunks) {
        val len = chunk.length
        var i = 0
        while (i < len) {
            while (i < len && chunk[i] <= ' ') i++
            if (i >= len) break
            val start = i
            while (i < len && chunk[i] > ' ') i++
            out[outIdx++] = chunk.substring(start, i).toInt()
        }
    }
    return out
}

private fun countWhitespaceTokens(s: String): Int {
    val len = s.length
    var count = 0
    var i = 0
    while (i < len) {
        while (i < len && s[i] <= ' ') i++
        if (i >= len) break
        count++
        while (i < len && s[i] > ' ') i++
    }
    return count
}

/**
 * Decodes a compact pre-recorded layered icon payload into a full [LayeredBody] instance.
 *
 * Called lazily once per referenced icon property; keeps all 3,105 generated layered files
 * fast to compile on both Android and Desktop while preserving full tree-shaking (R5, A6, A7).
 */
fun decodeLayeredBody(
    spec: String,
    vararg floatChunks: String,
): LayeredBody {
    val tokens = splitPipeEscaped(spec)
    val floats = layeredFloats(*floatChunks)
    var ti = 0
    var fi = 0

    fun nextStr(): String = tokens[ti++]
    fun nextInt(): Int = tokens[ti++].toInt()
    fun nextFloat(): Float = floats[fi++]
    fun nextFloatArray(count: Int): FloatArray {
        if (count <= 0) return EMPTY_FLOAT_ARRAY
        val arr = floats.copyOfRange(fi, fi + count)
        fi += count
        return arr
    }

    fun nextColor(): LayeredColor {
        val tok = nextStr()
        return when (tok[0]) {
            'N' -> LayeredColor.None
            'K' -> LayeredColor.Black
            'W' -> LayeredColor.PureWhite
            'R' -> LayeredColor.Role(LayeredColorRole.entries[tok.substring(1).toInt()])
            'G' -> LayeredColor.Gradient(tok.substring(1).toInt())
            'C' -> {
                val flags = tok.substring(1).toInt()
                val amtR = nextFloat()
                val amtG = nextFloat()
                LayeredColor.CustomTint(
                    amtR = amtR,
                    amtG = amtG,
                    edge = (flags and 1) != 0,
                    pureTop = (flags and 2) != 0,
                    badge = (flags and 4) != 0,
                )
            }

            else -> throw IllegalArgumentException("Unknown layered color token: '$tok'")
        }
    }

    fun transformArity(skel: String): Int {
        var total = 0
        for (i in skel.indices) {
            total += when (skel[i]) {
                'T', 'S' -> 2
                'R' -> 3
                'X', 'Y' -> 1
                'M' -> 6
                else -> throw IllegalArgumentException("Unknown transform op '${skel[i]}'")
            }
        }
        return total
    }

    fun pathArity(skel: String): Int {
        var total = 0
        for (i in skel.indices) {
            total += when (skel[i]) {
                'M', 'L' -> 2
                'Q' -> 4
                'C' -> 6
                'Z' -> 0
                else -> throw IllegalArgumentException("Unknown normalized path op '${skel[i]}'")
            }
        }
        return total
    }

    fun nextNodes(count: Int): List<LayeredNode> {
        if (count <= 0) return emptyList()
        val list = ArrayList<LayeredNode>(count)
        repeat(count) {
            val tag = nextStr()
            val animId = nextInt()
            val clipIdx = nextInt()
            val maskIdx = nextInt()
            val trSkel = nextStr()
            val trVals = if (trSkel.isEmpty()) EMPTY_FLOAT_ARRAY else nextFloatArray(transformArity(trSkel))
            val opacity = if (nextInt() != 0) nextFloat() else 1f

            val node: LayeredNode = when (tag) {
                "g" -> {
                    val childCount = nextInt()
                    LayeredNode.Group(
                        children = nextNodes(childCount),
                        animId = animId,
                        transformSkeleton = trSkel,
                        transformValues = trVals,
                        opacity = opacity,
                        clipPathIndex = clipIdx,
                        maskIndex = maskIdx,
                    )
                }

                "p" -> {
                    val pSkel = nextStr()
                    val pNums = if (pSkel.isEmpty()) EMPTY_FLOAT_ARRAY else nextFloatArray(pathArity(pSkel))
                    val fill = nextColor()
                    val stroke = nextColor()
                    val flags = nextInt()
                    val fillRuleEvenOdd = (flags and 1) != 0
                    val fillOpacity = if ((flags and 2) != 0) nextFloat() else 1f
                    val strokeWidth = if ((flags and 4) != 0) nextFloat() else 1f
                    val strokeOpacity = if ((flags and 8) != 0) nextFloat() else 1f
                    val dashArray = if ((flags and 16) != 0) nextFloatArray(nextInt()) else null
                    val dashOffset = if ((flags and 32) != 0) nextFloat() else 0f
                    val pathLength = if ((flags and 64) != 0) nextFloat() else null
                    val strokeCap = LayeredStrokeCap.entries[(flags ushr 7) and 3]
                    val strokeJoin = LayeredStrokeJoin.entries[(flags ushr 9) and 3]
                    LayeredNode.Path(
                        pathSkeleton = pSkel,
                        pathNumbers = pNums,
                        fill = fill,
                        fillOpacity = fillOpacity,
                        fillRuleEvenOdd = fillRuleEvenOdd,
                        stroke = stroke,
                        strokeWidth = strokeWidth,
                        strokeOpacity = strokeOpacity,
                        strokeCap = strokeCap,
                        strokeJoin = strokeJoin,
                        dashArray = dashArray,
                        dashOffset = dashOffset,
                        pathLength = pathLength,
                        animId = animId,
                        transformSkeleton = trSkel,
                        transformValues = trVals,
                        opacity = opacity,
                        clipPathIndex = clipIdx,
                        maskIndex = maskIdx,
                    )
                }

                "c" -> {
                    val cx = nextFloat()
                    val cy = nextFloat()
                    val r = nextFloat()
                    val fill = nextColor()
                    val stroke = nextColor()
                    val flags = nextInt()
                    val fillOpacity = if ((flags and 2) != 0) nextFloat() else 1f
                    val strokeWidth = if ((flags and 4) != 0) nextFloat() else 1f
                    val strokeOpacity = if ((flags and 8) != 0) nextFloat() else 1f
                    val dashArray = if ((flags and 16) != 0) nextFloatArray(nextInt()) else null
                    val dashOffset = if ((flags and 32) != 0) nextFloat() else 0f
                    val strokeCap = LayeredStrokeCap.entries[(flags ushr 7) and 3]
                    LayeredNode.Circle(
                        cx = cx,
                        cy = cy,
                        r = r,
                        fill = fill,
                        fillOpacity = fillOpacity,
                        stroke = stroke,
                        strokeWidth = strokeWidth,
                        strokeOpacity = strokeOpacity,
                        strokeCap = strokeCap,
                        dashArray = dashArray,
                        dashOffset = dashOffset,
                        animId = animId,
                        transformSkeleton = trSkel,
                        transformValues = trVals,
                        opacity = opacity,
                        clipPathIndex = clipIdx,
                        maskIndex = maskIdx,
                    )
                }

                "e" -> {
                    val cx = nextFloat()
                    val cy = nextFloat()
                    val rx = nextFloat()
                    val ry = nextFloat()
                    val fill = nextColor()
                    val stroke = nextColor()
                    val flags = nextInt()
                    val fillOpacity = if ((flags and 2) != 0) nextFloat() else 1f
                    val strokeWidth = if ((flags and 4) != 0) nextFloat() else 1f
                    val strokeOpacity = if ((flags and 8) != 0) nextFloat() else 1f
                    LayeredNode.Ellipse(
                        cx = cx,
                        cy = cy,
                        rx = rx,
                        ry = ry,
                        fill = fill,
                        fillOpacity = fillOpacity,
                        stroke = stroke,
                        strokeWidth = strokeWidth,
                        strokeOpacity = strokeOpacity,
                        animId = animId,
                        transformSkeleton = trSkel,
                        transformValues = trVals,
                        opacity = opacity,
                        clipPathIndex = clipIdx,
                        maskIndex = maskIdx,
                    )
                }

                "r" -> {
                    val x = nextFloat()
                    val y = nextFloat()
                    val width = nextFloat()
                    val height = nextFloat()
                    val fill = nextColor()
                    val stroke = nextColor()
                    val flags = nextInt()
                    val fillOpacity = if ((flags and 2) != 0) nextFloat() else 1f
                    val strokeWidth = if ((flags and 4) != 0) nextFloat() else 1f
                    val strokeOpacity = if ((flags and 8) != 0) nextFloat() else 1f
                    val rx = if ((flags and 16) != 0) nextFloat() else 0f
                    val ry = if ((flags and 16) != 0) nextFloat() else 0f
                    LayeredNode.Rect(
                        x = x,
                        y = y,
                        width = width,
                        height = height,
                        rx = rx,
                        ry = ry,
                        fill = fill,
                        fillOpacity = fillOpacity,
                        stroke = stroke,
                        strokeWidth = strokeWidth,
                        strokeOpacity = strokeOpacity,
                        animId = animId,
                        transformSkeleton = trSkel,
                        transformValues = trVals,
                        opacity = opacity,
                        clipPathIndex = clipIdx,
                        maskIndex = maskIdx,
                    )
                }

                "t" -> {
                    val text = nextStr()
                    val x = nextFloat()
                    val y = nextFloat()
                    val fontSize = nextFloat()
                    val fontWeight = nextInt()
                    val textAnchor = LayeredTextAnchor.entries[nextInt()]
                    val fill = nextColor()
                    val fillOpacity = if (nextInt() != 0) nextFloat() else 1f
                    LayeredNode.Text(
                        text = text,
                        x = x,
                        y = y,
                        fontSize = fontSize,
                        fontWeight = fontWeight,
                        textAnchor = textAnchor,
                        fill = fill,
                        fillOpacity = fillOpacity,
                        animId = animId,
                        transformSkeleton = trSkel,
                        transformValues = trVals,
                        opacity = opacity,
                        clipPathIndex = clipIdx,
                        maskIndex = maskIdx,
                    )
                }

                else -> throw IllegalArgumentException("Unknown layered node tag: '$tag'")
            }
            list.add(node)
        }
        return list
    }

    val gradCount = nextInt()
    val clipCount = nextInt()
    val maskCount = nextInt()
    val nodeCount = nextInt()
    val skelCount = nextInt()
    val chanCount = nextInt()
    val trackCount = nextInt()

    val gradients = if (gradCount == 0) {
        emptyList()
    } else {
        List(gradCount) {
            val userSpace = nextInt() != 0
            val stopCount = nextInt()
            val x1 = nextFloat()
            val y1 = nextFloat()
            val x2 = nextFloat()
            val y2 = nextFloat()
            val stops = List(stopCount) {
                val offset = nextFloat()
                val col = nextColor()
                LayeredGradientStop(offset, col)
            }
            LayeredGradient(x1 = x1, y1 = y1, x2 = x2, y2 = y2, userSpaceOnUse = userSpace, stops = stops)
        }
    }

    val clipPaths = if (clipCount == 0) {
        emptyList()
    } else {
        List(clipCount) {
            LayeredClipPath(nextNodes(nextInt()))
        }
    }

    val masks = if (maskCount == 0) {
        emptyList()
    } else {
        List(maskCount) {
            val x = nextFloat()
            val y = nextFloat()
            val w = nextFloat()
            val h = nextFloat()
            val childCount = nextInt()
            LayeredMask(x = x, y = y, width = w, height = h, nodes = nextNodes(childCount))
        }
    }

    val nodes = nextNodes(nodeCount)
    val skeletons = if (skelCount == 0) emptyList() else List(skelCount) { nextStr() }

    val channels = if (chanCount == 0) {
        emptyList()
    } else {
        List(chanCount) {
            val attr = LayeredAttr.entries[nextInt()]
            val idCount = nextInt()
            val ids = IntArray(idCount) { nextInt() }
            LayeredChannel(ids, attr)
        }
    }

    val tracks = if (trackCount == 0) {
        emptyList()
    } else {
        List(trackCount) {
            val fromPose = nextInt()
            val toPose = nextInt()
            val reversible = nextInt() != 0
            val sampleCount = nextInt()
            val times = nextFloatArray(sampleCount)
            val bpCount = nextInt()
            val breakpoints = if (bpCount == 0) EMPTY_INT_ARRAY else IntArray(bpCount) { nextInt() }
            val ctCount = nextInt()
            val ctList = List(ctCount) {
                val chIdx = nextInt()
                when (val mode = nextInt()) {
                    0 -> {
                        val sid = nextInt()
                        val vCount = nextInt()
                        LayeredChannelTrack(
                            channelIndex = chIdx,
                            constant = true,
                            skeletonId = sid,
                            values = nextFloatArray(vCount),
                        )
                    }

                    1 -> {
                        val sid = nextInt()
                        val vCount = nextInt()
                        LayeredChannelTrack(
                            channelIndex = chIdx,
                            constant = false,
                            skeletonId = sid,
                            values = nextFloatArray(vCount),
                        )
                    }

                    2 -> {
                        val skelIds = IntArray(sampleCount) { nextInt() }
                        val offsets = IntArray(sampleCount + 1) { nextInt() }
                        val totalVals = offsets[sampleCount]
                        LayeredChannelTrack(
                            channelIndex = chIdx,
                            constant = false,
                            skeletonId = -1,
                            skeletonIds = skelIds,
                            offsets = offsets,
                            values = nextFloatArray(totalVals),
                        )
                    }

                    else -> throw IllegalArgumentException("Unknown layered channel track mode: $mode")
                }
            }
            LayeredTrack(
                fromPose = fromPose,
                toPose = toPose,
                reversible = reversible,
                times = times,
                breakpoints = breakpoints,
                channels = ctList,
            )
        }
    }

    return LayeredBody(
        gradients = gradients,
        clipPaths = clipPaths,
        masks = masks,
        nodes = nodes,
        skeletons = skeletons,
        channels = channels,
        tracks = tracks,
    )
}

private fun splitPipeEscaped(spec: String): List<String> {
    val result = ArrayList<String>()
    val sb = StringBuilder()
    var i = 0
    val len = spec.length
    while (i < len) {
        val c = spec[i++]
        when (c) {
            '\\' -> {
                if (i < len) sb.append(spec[i++])
            }

            '|' -> {
                result.add(sb.toString())
                sb.setLength(0)
            }

            else -> sb.append(c)
        }
    }
    result.add(sb.toString())
    return result
}
