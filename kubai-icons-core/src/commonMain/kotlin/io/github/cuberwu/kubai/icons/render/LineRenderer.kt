package io.github.cuberwu.kubai.icons.render

import androidx.compose.runtime.Stable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PaintingStyle
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import io.github.cuberwu.kubai.icons.KubaiBadgeColor
import io.github.cuberwu.kubai.icons.KubaiIconData
import io.github.cuberwu.kubai.icons.KubaiVariant
import io.github.cuberwu.kubai.icons.LineBody
import io.github.cuberwu.kubai.icons.LineCap
import io.github.cuberwu.kubai.icons.LineClip
import io.github.cuberwu.kubai.icons.LineClipKind
import io.github.cuberwu.kubai.icons.LineLayer
import io.github.cuberwu.kubai.icons.LineLayerKind
import io.github.cuberwu.kubai.icons.LineSnapshot
import io.github.cuberwu.kubai.icons.LineTintFill
import io.github.cuberwu.kubai.icons.color.KubaiColorEngine
import io.github.cuberwu.kubai.icons.motion.LineLayerPose
import io.github.cuberwu.kubai.icons.motion.LineMotionEngine
import io.github.cuberwu.kubai.icons.motion.LinePoseProvider
import io.github.cuberwu.kubai.icons.motion.MaskAwareLinePoseProvider
import io.github.cuberwu.kubai.icons.motion.lineRestPoseProvider
import io.github.cuberwu.kubai.icons.svg.ParsedSvgPath
import io.github.cuberwu.kubai.icons.svg.SvgMatrix
import io.github.cuberwu.kubai.icons.svg.SvgPathParser
import io.github.cuberwu.kubai.icons.svg.SvgTransformParser
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private const val LINE_VIEWBOX_SIZE = 24f
private const val LINE_STROKE_REGULAR = 2f
private val LINE_MASK_BOUNDS = Rect(-6f, -6f, 30f, 30f)

/**
 * Normalizes any stroke width to match upstream `lineStroke(s)` in `packages/core/src/line.js`:
 * any finite width > 0 rounded to 3 decimals, else regular width `2f`.
 */
fun normalizeLineStroke(strokeWidth: Float): Float {
    if (!strokeWidth.isFinite() || strokeWidth <= 0f) return LINE_STROKE_REGULAR
    return LineMotionEngine.round3(strokeWidth.toDouble()).toFloat()
}

/**
 * Resolves any [KubaiVariant] to a valid line variant matching upstream `lineVariant(v)` in `line.js`:
 * `OUTLINE`, `LINE_DUO`, `FILL`, or `SOLID_TINT`, defaulting to `OUTLINE`.
 */
fun resolveLineVariant(variant: KubaiVariant?): KubaiVariant = when (variant) {
    KubaiVariant.OUTLINE,
    KubaiVariant.LINE_DUO,
    KubaiVariant.FILL,
    KubaiVariant.SOLID_TINT,
    -> variant

    else -> KubaiVariant.OUTLINE
}

/**
 * Selects the nearest built-in weight snapshot (`1.5`, `2`, `2.5`) matching upstream `line.js`:
 * preserves ES2015+ `Object.keys(def.w)` ordering (`["2", "1.5", "2.5"]`) so midpoint ties
 * (`1.75` and `2.25`) select `2` identically to JavaScript.
 */
fun selectLineSnapshot(body: LineBody, strokeWidth: Float): LineSnapshot {
    val s = normalizeLineStroke(strokeWidth).toDouble()
    var bestW = 2.0
    var bestSnap = body.w.w20
    if (abs(1.5 - s) < abs(bestW - s)) {
        bestW = 1.5
        bestSnap = body.w.w15
    }
    if (abs(2.5 - s) < abs(bestW - s)) {
        bestSnap = body.w.w25
    }
    return bestSnap
}

private fun gapOf(s: Double): Double = LineMotionEngine.round3(0.5 * s + 0.75)

private fun isAllDigits(s: String): Boolean = s.isNotEmpty() && s.all { it in '0'..'9' }

/**
 * Reusable cache of parsed base SVG paths for a [LineBody], avoiding redundant SVG `d` parsing
 * across animation frames. Geometry `gx`/`gy` bends copy and matrix-transform cached paths.
 */
@Stable
internal class LinePathCache {
    private data class Key(val d: String, val fillType: PathFillType)

    private val entries = HashMap<Key, ParsedSvgPath>()

    fun getOrParse(d: String, fillType: PathFillType = PathFillType.NonZero): ParsedSvgPath =
        entries.getOrPut(Key(d, fillType)) { SvgPathParser.parse(d, fillType) }
}

/**
 * Faithfully renders a [LineBody] on a Compose [DrawScope] matching upstream
 * `packages/core/src/line.js` and `packages/core/src/line-motion.js` (R7, R11, R17, R18, A10, A11, A24).
 */
object LineRenderer {
    private data class ResolvedPath(
        val path: Path,
        val baseParsed: ParsedSvgPath,
        val bendMatrix: SvgMatrix?,
    ) {
        fun totalLength(): Float =
            if (bendMatrix == null) baseParsed.totalLength else baseParsed.measureTransformedLength(bendMatrix)
    }

    private data class CutItem(
        val layer: LineLayer,
        val kind: CutItemKind,
        val keepWhite: Boolean,
    )

    private sealed interface CutItemKind {
        data object DepthShape : CutItemKind
        data class BandCutD(val d: String) : CutItemKind
        data class BandCutStroke(val d: String, val w: Float) : CutItemKind
        data class BandGapOrOcc(val extra: Double, val filled: Boolean) : CutItemKind
        data object TintHole : CutItemKind
    }

    fun DrawScope.drawLineIcon(
        icon: KubaiIconData,
        body: LineBody,
        color: Color,
        variant: KubaiVariant? = null,
        strokeWidth: Float = LINE_STROKE_REGULAR,
        badgeColor: KubaiBadgeColor = KubaiBadgeColor.Default,
        poseProvider: LinePoseProvider = lineRestPoseProvider(body, variant, strokeWidth),
    ) {
        drawLineIconInternal(
            icon = icon,
            body = body,
            color = color,
            variant = variant,
            strokeWidth = strokeWidth,
            background = Color.White,
            badgeColor = badgeColor,
            poseProvider = poseProvider,
            pathCache = LinePathCache(),
        )
    }

    internal fun DrawScope.drawLineIconInternal(
        icon: KubaiIconData,
        body: LineBody,
        color: Color,
        variant: KubaiVariant? = null,
        strokeWidth: Float = LINE_STROKE_REGULAR,
        background: Color = Color.White,
        badgeColor: KubaiBadgeColor = KubaiBadgeColor.Default,
        poseProvider: LinePoseProvider = lineRestPoseProvider(body, variant, strokeWidth),
        pathCache: LinePathCache = LinePathCache(),
    ) {
        val s = normalizeLineStroke(strokeWidth).toDouble()
        val resolvedVariant = resolveLineVariant(variant)
        val snap = selectLineSnapshot(body, s.toFloat())

        val isFill = resolvedVariant == KubaiVariant.FILL
        val isDuo = resolvedVariant == KubaiVariant.SOLID_TINT
        val isTwo = resolvedVariant == KubaiVariant.LINE_DUO
        val layers = if (isFill) snap.f else snap.o

        val dark = color
        val light = KubaiColorEngine.lineLightTone(color, background)
        val area = KubaiColorEngine.lineFillTone(color, background)

        fun ink(layer: LineLayer): Color {
            val base = if (isTwo && layer.lit) light else dark
            if (layer.key != "badge") return base
            return KubaiColorEngine.resolveBadgeColor(
                badgeColor = badgeColor,
                semanticTone = icon.tone,
                fallback = base,
            )
        }

        val byName = HashMap<String, LineLayer>(layers.size * 2)
        val byKey = HashMap<String, LineLayer>(layers.size * 2)
        for (l in layers) {
            if (!isAllDigits(l.key)) byName[l.key] = l
            byKey[l.key] = l
        }

        fun depth(j: LineLayer, i: LineLayer): Int? {
            if (!isFill) return null
            var d = 0
            var cur: LineLayer? = j
            while (cur != null && cur.on != null && d < 8) {
                d++
                cur = byName[cur.on]
                if (cur === i) return d
            }
            return null
        }

        fun solidForm(l: LineLayer): Boolean =
            l.k == LineLayerKind.SOLID || (l.k == LineLayerKind.SHELL && isFill)

        val extraGap = 2.0 * gapOf(s)
        fun bandsFor(i: Int, keepWhite: Boolean): List<CutItem> {
            if (i !in layers.indices) return emptyList()
            val l = layers[i]
            val result = ArrayList<CutItem>()
            for (j in (i + 1) until layers.size) {
                val m = layers[j]
                if (m.part == l.part || depth(m, l) != null) continue
                when {
                    m.cutD != null -> result.add(CutItem(m, CutItemKind.BandCutD(m.cutD), keepWhite))
                    m.cut != null -> result.add(CutItem(m, CutItemKind.BandCutStroke(m.cut.d, m.cut.w), keepWhite))
                    m.gap || m.occ -> result.add(
                        CutItem(
                            m,
                            CutItemKind.BandGapOrOcc(
                                extra = extraGap,
                                filled = if (m.occ) true else solidForm(m),
                            ),
                            keepWhite,
                        ),
                    )
                }
            }
            return result
        }

        val allPose = poseProvider.poseFor("all")
        val maskAwareProvider = poseProvider as? MaskAwareLinePoseProvider

        fun resolveLayerPose(key: String): LineLayerPose {
            val base = poseProvider.poseFor(key)
            if (maskAwareProvider == null && key != "all" && allPose.isBent && !base.isBent) {
                return base.copy(
                    gx = allPose.gx,
                    gy = allPose.gy,
                    ox = allPose.ox,
                    oy = allPose.oy,
                )
            }
            return base
        }

        fun resolveMaskPose(key: String): LineLayerPose =
            maskAwareProvider?.poseForMask(key) ?: poseProvider.poseFor(key)

        fun resolvePath(
            d: String,
            pose: LineLayerPose,
            fillType: PathFillType = PathFillType.NonZero,
        ): ResolvedPath {
            val baseParsed = pathCache.getOrParse(d, fillType)
            if (!pose.isBent) {
                return ResolvedPath(path = baseParsed.path, baseParsed = baseParsed, bendMatrix = null)
            }
            val ox = pose.ox.toFloat()
            val oy = pose.oy.toFloat()
            val bendMatrix = SvgMatrix.translate(ox, oy) *
                SvgMatrix.scale(pose.gx.toFloat(), pose.gy.toFloat()) *
                SvgMatrix.translate(-ox, -oy)
            val bentPath = Path().apply {
                this.fillType = fillType
                addPath(baseParsed.path)
                transform(bendMatrix.toComposeMatrix())
            }
            return ResolvedPath(path = bentPath, baseParsed = baseParsed, bendMatrix = bendMatrix)
        }

        fun buildDrawDashEffect(strokeDraw: Float?, resolved: ResolvedPath): PathEffect? {
            if (strokeDraw == null) return null
            val totalLen = resolved.totalLength()
            if (totalLen <= 0f) return null
            val drawn = LineMotionEngine.round3(LineMotionEngine.clamp(strokeDraw.toDouble())).toFloat() * totalLen
            return PathEffect.dashPathEffect(floatArrayOf(drawn, 2f * totalLen), 0f)
        }

        fun DrawScope.drawLineShapePrimitives(
            layer: LineLayer,
            paintColor: Color,
            extra: Double,
            filled: Boolean,
            pose: LineLayerPose,
            blendMode: BlendMode,
        ) {
            val resolved = resolvePath(layer.d, pose, PathFillType.NonZero)
            val sc = layer.sc.toDouble()
            val sw = LineMotionEngine.round3((s + extra) / sc).toFloat()
            val cap = if (layer.cap == LineCap.BUTT && extra == 0.0) StrokeCap.Butt else StrokeCap.Round
            val strokeDraw = pose.strokeDraw
            val hideStroke = strokeDraw != null && strokeDraw < 0.01f

            val drawBody: DrawScope.() -> Unit = {
                if (!filled) {
                    if (!hideStroke && sw > 0f) {
                        val strokePaint = Paint().apply {
                            isAntiAlias = true
                            style = PaintingStyle.Stroke
                            this.color = paintColor
                            this.blendMode = blendMode
                            this.strokeWidth = sw
                            strokeCap = cap
                            strokeJoin = StrokeJoin.Round
                            pathEffect = buildDrawDashEffect(strokeDraw, resolved)
                        }
                        drawContext.canvas.drawPath(resolved.path, strokePaint)
                    }
                } else if (layer.k == LineLayerKind.SOLID && extra == 0.0) {
                    val fillPaint = Paint().apply {
                        isAntiAlias = true
                        style = PaintingStyle.Fill
                        this.color = paintColor
                        this.blendMode = blendMode
                    }
                    drawContext.canvas.drawPath(resolved.path, fillPaint)
                } else {
                    val w = if (layer.k == LineLayerKind.SOLID) {
                        LineMotionEngine.round3(extra / sc).toFloat()
                    } else {
                        sw
                    }
                    val fillPaint = Paint().apply {
                        isAntiAlias = true
                        style = PaintingStyle.Fill
                        this.color = paintColor
                        this.blendMode = blendMode
                    }
                    drawContext.canvas.drawPath(resolved.path, fillPaint)
                    if (!hideStroke && w > 0f) {
                        val strokePaint = Paint().apply {
                            isAntiAlias = true
                            style = PaintingStyle.Stroke
                            this.color = paintColor
                            this.blendMode = blendMode
                            this.strokeWidth = w
                            strokeCap = StrokeCap.Butt
                            strokeJoin = StrokeJoin.Round
                            pathEffect = buildDrawDashEffect(strokeDraw, resolved)
                        }
                        drawContext.canvas.drawPath(resolved.path, strokePaint)
                    }
                }
            }

            if (layer.tf != null) {
                val tfMatrix = SvgTransformParser.parse(layer.tf)
                if (!tfMatrix.isIdentity) {
                    withTransform({ transform(tfMatrix.toComposeMatrix()) }) {
                        drawBody()
                    }
                } else {
                    drawBody()
                }
            } else {
                drawBody()
            }
        }

        fun DrawScope.withTaggedGroup(
            pose: LineLayerPose,
            isMaskItem: Boolean,
            keepWhite: Boolean,
            multiPrimitive: Boolean,
            content: DrawScope.(BlendMode) -> Unit,
        ) {
            if (pose.opacity <= 0f) return

            val matrix = pose.toMatrix()
            val clipW = pose.clipX?.let { LineMotionEngine.round3(max(0.0, it + 6.0)).toFloat() } ?: 36f
            val clipH = pose.clipY?.let { LineMotionEngine.round3(max(0.0, it + 6.0)).toFloat() } ?: 36f
            if (pose.hasClip && (clipW <= 0f || clipH <= 0f)) return

            fun DrawScope.drawTransformed(innerBlend: BlendMode) {
                val drawClipped: DrawScope.() -> Unit = {
                    if (pose.hasClip) {
                        clipRect(
                            left = -6f,
                            top = -6f,
                            right = -6f + clipW,
                            bottom = -6f + clipH,
                        ) {
                            content(innerBlend)
                        }
                    } else {
                        content(innerBlend)
                    }
                }
                if (!matrix.isIdentity) {
                    withTransform({ transform(matrix.toComposeMatrix()) }) {
                        drawClipped()
                    }
                } else {
                    drawClipped()
                }
            }

            if (isMaskItem) {
                val targetBlend = if (keepWhite) BlendMode.SrcOver else BlendMode.DstOut
                val needsLayer = pose.opacity < 1f || (!keepWhite && multiPrimitive)
                if (needsLayer) {
                    val layerPaint = Paint().apply {
                        alpha = pose.opacity.coerceIn(0f, 1f)
                        blendMode = targetBlend
                    }
                    drawContext.canvas.saveLayer(LINE_MASK_BOUNDS, layerPaint)
                    try {
                        drawTransformed(BlendMode.SrcOver)
                    } finally {
                        drawContext.canvas.restore()
                    }
                } else {
                    drawTransformed(targetBlend)
                }
            } else {
                if (pose.opacity < 1f) {
                    val layerPaint = Paint().apply { alpha = pose.opacity.coerceIn(0f, 1f) }
                    drawContext.canvas.saveLayer(LINE_MASK_BOUNDS, layerPaint)
                    try {
                        drawTransformed(BlendMode.SrcOver)
                    } finally {
                        drawContext.canvas.restore()
                    }
                } else {
                    drawTransformed(BlendMode.SrcOver)
                }
            }
        }

        fun DrawScope.drawCutItemInMask(item: CutItem) {
            val m = item.layer
            val mPose = resolveMaskPose(m.key)
            val maskColor = if (item.keepWhite) Color.White else Color.Black
            when (val kind = item.kind) {
                CutItemKind.DepthShape -> {
                    val filled = solidForm(m)
                    val multi = filled && m.k != LineLayerKind.SOLID
                    withTaggedGroup(mPose, isMaskItem = true, keepWhite = item.keepWhite, multiPrimitive = multi) { blend ->
                        drawLineShapePrimitives(m, maskColor, extra = 0.0, filled = filled, pose = mPose, blendMode = blend)
                    }
                }

                is CutItemKind.BandCutD -> {
                    withTaggedGroup(mPose, isMaskItem = true, keepWhite = item.keepWhite, multiPrimitive = false) { blend ->
                        val resolved = resolvePath(kind.d, mPose, PathFillType.NonZero)
                        val fillPaint = Paint().apply {
                            isAntiAlias = true
                            style = PaintingStyle.Fill
                            this.color = maskColor
                            this.blendMode = blend
                        }
                        if (m.tf != null) {
                            val tfMatrix = SvgTransformParser.parse(m.tf)
                            withTransform({ transform(tfMatrix.toComposeMatrix()) }) {
                                drawContext.canvas.drawPath(resolved.path, fillPaint)
                            }
                        } else {
                            drawContext.canvas.drawPath(resolved.path, fillPaint)
                        }
                    }
                }

                is CutItemKind.BandCutStroke -> {
                    val strokeDraw = mPose.strokeDraw
                    if (strokeDraw != null && strokeDraw < 0.01f) return
                    withTaggedGroup(mPose, isMaskItem = true, keepWhite = item.keepWhite, multiPrimitive = false) { blend ->
                        val resolved = resolvePath(kind.d, mPose, PathFillType.NonZero)
                        val strokePaint = Paint().apply {
                            isAntiAlias = true
                            style = PaintingStyle.Stroke
                            this.color = maskColor
                            this.blendMode = blend
                            this.strokeWidth = LineMotionEngine.round3(kind.w.toDouble()).toFloat()
                            strokeCap = StrokeCap.Round
                            strokeJoin = StrokeJoin.Miter
                            pathEffect = buildDrawDashEffect(strokeDraw, resolved)
                        }
                        drawContext.canvas.drawPath(resolved.path, strokePaint)
                    }
                }

                is CutItemKind.BandGapOrOcc -> {
                    val multi = kind.filled && (m.k != LineLayerKind.SOLID || kind.extra > 0.0)
                    withTaggedGroup(mPose, isMaskItem = true, keepWhite = item.keepWhite, multiPrimitive = multi) { blend ->
                        drawLineShapePrimitives(m, maskColor, extra = kind.extra, filled = kind.filled, pose = mPose, blendMode = blend)
                    }
                }

                CutItemKind.TintHole -> {
                    val multi = m.k != LineLayerKind.SOLID
                    withTaggedGroup(mPose, isMaskItem = true, keepWhite = item.keepWhite, multiPrimitive = multi) { blend ->
                        drawLineShapePrimitives(m, maskColor, extra = 0.0, filled = true, pose = mPose, blendMode = blend)
                    }
                }
            }
        }

        fun DrawScope.applyMaskPass(drawMaskContents: DrawScope.() -> Unit) {
            val dstInPaint = Paint().apply { blendMode = BlendMode.DstIn }
            drawContext.canvas.saveLayer(LINE_MASK_BOUNDS, dstInPaint)
            try {
                drawRect(
                    color = Color.White,
                    topLeft = Offset(LINE_MASK_BOUNDS.left, LINE_MASK_BOUNDS.top),
                    size = LINE_MASK_BOUNDS.size,
                    blendMode = BlendMode.Src,
                )
                drawMaskContents()
            } finally {
                drawContext.canvas.restore()
            }
        }

        fun DrawScope.drawClipMaskContents(clip: LineClip) {
            val m = byKey[clip.key] ?: return
            val mIndex = layers.indices.firstOrNull { layers[it] === m } ?: -1
            val mPose = resolveMaskPose(m.key)
            val mTfMatrix = m.tf?.let { SvgTransformParser.parse(it) }

            fun DrawScope.withMTf(block: DrawScope.() -> Unit) {
                if (mTfMatrix != null && !mTfMatrix.isIdentity) {
                    withTransform({ transform(mTfMatrix.toComposeMatrix()) }) {
                        block()
                    }
                } else {
                    block()
                }
            }

            if (clip.kind == LineClipKind.STRIP) {
                val stripD = clip.d ?: return
                withTaggedGroup(mPose, isMaskItem = true, keepWhite = false, multiPrimitive = false) { blend ->
                    withMTf {
                        val resolved = resolvePath(stripD, mPose, PathFillType.NonZero)
                        val paint = Paint().apply {
                            isAntiAlias = true
                            style = PaintingStyle.Fill
                            this.color = Color.Black
                            this.blendMode = blend
                        }
                        drawContext.canvas.drawPath(resolved.path, paint)
                    }
                }
                for (b in bandsFor(mIndex, keepWhite = true)) {
                    drawCutItemInMask(b)
                }
            } else {
                val keepD = when (clip.kind) {
                    LineClipKind.IN -> m.d
                    LineClipKind.OUT -> "M-12 -12H36V36H-12Z${m.d}"
                    LineClipKind.SIDE -> clip.d ?: ""
                    LineClipKind.STRIP -> ""
                }
                val clipSw = LineMotionEngine.round3((2.0 * s + 0.5) / m.sc.toDouble()).toFloat()
                // 1. Band round the dark stroke in #000 (erase)
                withTaggedGroup(mPose, isMaskItem = true, keepWhite = false, multiPrimitive = false) { blend ->
                    withMTf {
                        val resolved = resolvePath(m.d, mPose, PathFillType.NonZero)
                        val strokePaint = Paint().apply {
                            isAntiAlias = true
                            style = PaintingStyle.Stroke
                            this.color = Color.Black
                            this.blendMode = blend
                            this.strokeWidth = clipSw
                            strokeCap = StrokeCap.Round
                            strokeJoin = StrokeJoin.Round
                        }
                        drawContext.canvas.drawPath(resolved.path, strokePaint)
                    }
                }
                // 2. Keep side restored in #fff with evenodd fill-rule
                if (keepD.isNotEmpty()) {
                    withTaggedGroup(mPose, isMaskItem = true, keepWhite = true, multiPrimitive = false) { blend ->
                        withMTf {
                            val resolved = resolvePath(keepD, mPose, PathFillType.EvenOdd)
                            val fillPaint = Paint().apply {
                                isAntiAlias = true
                                style = PaintingStyle.Fill
                                this.color = Color.White
                                this.blendMode = blend
                            }
                            drawContext.canvas.drawPath(resolved.path, fillPaint)
                        }
                    }
                }
                // 3. Where the dark layer is itself cut away, the light part stays (#fff)
                for (b in bandsFor(mIndex, keepWhite = true)) {
                    drawCutItemInMask(b)
                }
            }
        }

        fun DrawScope.drawTintFillPath(key: String, d: String, tf: String?) {
            val pose = resolveLayerPose(key)
            withTaggedGroup(pose, isMaskItem = false, keepWhite = true, multiPrimitive = false) { blend ->
                val resolved = resolvePath(d, pose, PathFillType.NonZero)
                val fillPaint = Paint().apply {
                    isAntiAlias = true
                    style = PaintingStyle.Fill
                    this.color = area
                    this.blendMode = blend
                }
                if (tf != null) {
                    val tfMatrix = SvgTransformParser.parse(tf)
                    withTransform({ transform(tfMatrix.toComposeMatrix()) }) {
                        drawContext.canvas.drawPath(resolved.path, fillPaint)
                    }
                } else {
                    drawContext.canvas.drawPath(resolved.path, fillPaint)
                }
            }
        }

        // Partition drawing into under, back (line-duo lit), and out (matching line.js lines 99-134).
        val underDraws = ArrayList<DrawScope.() -> Unit>()
        val backDraws = ArrayList<DrawScope.() -> Unit>()
        val outDraws = ArrayList<DrawScope.() -> Unit>()

        for (i in layers.indices) {
            val l = layers[i]
            val c = ink(l)
            val host = if (isFill && l.on != null) byName[l.on] else null
            val skip = host != null && ink(host) == c

            val cuts = ArrayList<CutItem>()
            for (j in (i + 1) until layers.size) {
                val m = layers[j]
                val d = depth(m, l)
                if (d != null) {
                    cuts.add(CutItem(m, CutItemKind.DepthShape, keepWhite = (d % 2 == 0)))
                }
            }
            cuts.addAll(bandsFor(i, keepWhite = false))

            if (skip) continue

            if (isDuo && l.tint) {
                val holes = ArrayList<CutItem>()
                for (j in (i + 1) until layers.size) {
                    val m = layers[j]
                    if (m.on == l.key && m.k != LineLayerKind.LINE) {
                        holes.add(CutItem(m, CutItemKind.TintHole, keepWhite = false))
                    }
                }
                val tintMaskItems = if (cuts.isNotEmpty() || holes.isNotEmpty()) {
                    ArrayList<CutItem>(cuts.size + holes.size).apply {
                        addAll(cuts)
                        addAll(holes)
                    }
                } else {
                    emptyList()
                }
                underDraws.add {
                    if (tintMaskItems.isEmpty()) {
                        drawTintFillPath(l.key, l.d, l.tf)
                    } else {
                        drawContext.canvas.saveLayer(LINE_MASK_BOUNDS, Paint())
                        try {
                            drawTintFillPath(l.key, l.d, l.tf)
                            applyMaskPass {
                                for (item in tintMaskItems) {
                                    drawCutItemInMask(item)
                                }
                            }
                        } finally {
                            drawContext.canvas.restore()
                        }
                    }
                }
            }

            val clipList = if (isTwo && l.lit) l.clip else emptyList()
            val hasAnyMask = cuts.isNotEmpty() || clipList.isNotEmpty()
            val pieceDraw: DrawScope.() -> Unit = {
                val lPose = resolveLayerPose(l.key)
                val filled = solidForm(l)
                val multi = filled && l.k != LineLayerKind.SOLID
                val drawPiece: DrawScope.() -> Unit = {
                    withTaggedGroup(lPose, isMaskItem = false, keepWhite = true, multiPrimitive = multi) { blend ->
                        drawLineShapePrimitives(l, c, extra = 0.0, filled = filled, pose = lPose, blendMode = blend)
                    }
                }
                if (!hasAnyMask) {
                    drawPiece()
                } else {
                    drawContext.canvas.saveLayer(LINE_MASK_BOUNDS, Paint())
                    try {
                        drawPiece()
                        if (cuts.isNotEmpty()) {
                            applyMaskPass {
                                for (item in cuts) {
                                    drawCutItemInMask(item)
                                }
                            }
                        }
                        for (clip in clipList) {
                            applyMaskPass {
                                drawClipMaskContents(clip)
                            }
                        }
                    } finally {
                        drawContext.canvas.restore()
                    }
                }
            }

            if (isTwo && l.lit) {
                backDraws.add(pieceDraw)
            } else {
                outDraws.add(pieceDraw)
            }
        }

        if (isDuo) {
            fun addExtraTint(item: LineTintFill) {
                underDraws.add {
                    drawTintFillPath(item.key, item.d, item.tf)
                }
            }
            for (item in snap.x) addExtraTint(item)
            for (item in snap.a) addExtraTint(item)
        }

        val scale = min(size.width / LINE_VIEWBOX_SIZE, size.height / LINE_VIEWBOX_SIZE)
        val dx = (size.width - LINE_VIEWBOX_SIZE * scale) / 2f
        val dy = (size.height - LINE_VIEWBOX_SIZE * scale) / 2f

        withTransform({
            translate(dx, dy)
            scale(scale, scale, pivot = Offset.Zero)
        }) {
            withTaggedGroup(allPose, isMaskItem = false, keepWhite = true, multiPrimitive = true) { _ ->
                for (fn in underDraws) fn()
                for (fn in backDraws) fn()
                for (fn in outDraws) fn()
            }
        }
    }
}
