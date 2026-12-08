package io.github.cuberwu.kubai.icons.render

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PaintingStyle
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import io.github.cuberwu.kubai.icons.platform.platformTextOutline
import io.github.cuberwu.kubai.icons.platform.platformUiSansFontFamily
import io.github.cuberwu.kubai.icons.KubaiBadgeColor
import io.github.cuberwu.kubai.icons.KubaiIconData
import io.github.cuberwu.kubai.icons.KubaiVariant
import io.github.cuberwu.kubai.icons.LayeredAttr
import io.github.cuberwu.kubai.icons.LayeredBody
import io.github.cuberwu.kubai.icons.LayeredColor
import io.github.cuberwu.kubai.icons.LayeredColorRole
import io.github.cuberwu.kubai.icons.LayeredGradient
import io.github.cuberwu.kubai.icons.LayeredNode
import io.github.cuberwu.kubai.icons.LayeredStrokeCap
import io.github.cuberwu.kubai.icons.LayeredStrokeJoin
import io.github.cuberwu.kubai.icons.LayeredTextAnchor
import io.github.cuberwu.kubai.icons.color.KubaiColorEngine
import io.github.cuberwu.kubai.icons.motion.LayeredChannelIndex
import io.github.cuberwu.kubai.icons.motion.LayeredFrame
import io.github.cuberwu.kubai.icons.svg.SvgMatrix
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max

/**
 * Compose Canvas renderer for layered icons (R7, R9, A12, A14, A15, A24).
 *
 * Resolves all color roles dynamically from `color`, `variant` (`COLOR` / `SOFT`), and `badgeColor`,
 * renders fills, strokes (cap/join/dash/pathLength), linear gradients (both objectBoundingBox and
 * userSpaceOnUse), transforms, clipPaths (including evenodd), luminance masks (both solid knockout
 * and gradient masks), opacity, and SVG text elements.
 *
 * Strictly contains NO blur or shadow calls (D6, R7, A24).
 */
object LayeredRenderer {
    // Reference tint source shades from upstream packages/core/src/render.js & kit.js.
    private val SRC_EDGE_PRIMARY = Color(83, 147, 255)
    private val SRC_DEEP = Color(47, 111, 224)
    private val SRC_DARK = Color(67, 137, 255)
    private val SRC_MID = Color(107, 162, 255)
    private val SRC_LO_BOT = Color(127, 174, 255)
    private val SRC_LO_MID = Color(129, 176, 255)
    private val SRC_UP_BAND = Color(137, 181, 255)
    private val SRC_LO_TOP = Color(147, 187, 255)
    private val SRC_BAND_END = Color(151, 190, 255)
    private val SRC_UP_BOT = Color(173, 203, 255)
    private val SRC_UP_MID = Color(178, 206, 255)
    private val SRC_UP_TOP = Color(204, 223, 255)
    private val SRC_LINE = Color(211, 226, 252)

    private const val MEASURE_SCALE = 64f
    private val UNIT_DENSITY = Density(density = 1f, fontScale = 1f)

    private data class ColorContext(
        val palette: KubaiColorEngine.LayeredPalette,
        val badgeInk: Color,
        val roleCache: Array<Color>,
    )

    private enum class MaskRenderMode {
        /** Normal icon rendering outside masks. */
        NONE,

        /** Rendering inside a `<mask>` layer where SVG luminance maps to alpha. */
        LUMINANCE_MASK,
    }

    private class DrawContext(
        val body: LayeredBody,
        val frame: LayeredFrame,
        val channelIndex: LayeredChannelIndex,
        val colors: ColorContext,
        val layerBounds: Rect,
        val iconScale: Float,
        val textMeasurer: TextMeasurer?,
        val animatedPathCache: Array<Path?>,
    )

    fun DrawScope.drawLayeredIcon(
        icon: KubaiIconData,
        body: LayeredBody,
        color: Color,
        variant: KubaiVariant? = null,
        badgeColor: KubaiBadgeColor = KubaiBadgeColor.Default,
        frame: LayeredFrame,
        channelIndex: LayeredChannelIndex,
        textMeasurer: TextMeasurer? = null,
    ) {
        val vb = icon.viewBox
        if (vb.width <= 0f || vb.height <= 0f || size.width <= 0f || size.height <= 0f) return

        val sx = size.width / vb.width
        val sy = size.height / vb.height
        val iconScale = (sx + sy) * 0.5f

        val soft = variant == KubaiVariant.SOFT
        val colorCtx = buildColorContext(
            accent = color,
            soft = soft,
            badgeColor = badgeColor,
            semanticTone = icon.tone,
        )

        val layerBounds = Rect(
            left = vb.minX - 24f,
            top = vb.minY - 24f,
            right = vb.minX + vb.width + 24f,
            bottom = vb.minY + vb.height + 24f,
        )

        val ctx = DrawContext(
            body = body,
            frame = frame,
            channelIndex = channelIndex,
            colors = colorCtx,
            layerBounds = layerBounds,
            iconScale = iconScale,
            textMeasurer = textMeasurer,
            animatedPathCache = arrayOfNulls(body.channels.size),
        )

        withTransform({
            scale(sx, sy, pivot = Offset.Zero)
            translate(-vb.minX, -vb.minY)
        }) {
            for (node in body.nodes) {
                drawNode(node, ctx, MaskRenderMode.NONE)
            }
        }
    }

    private fun buildColorContext(
        accent: Color,
        soft: Boolean,
        badgeColor: KubaiBadgeColor,
        semanticTone: Long?,
    ): ColorContext {
        val palette = KubaiColorEngine.layeredPalette(accent = accent, soft = soft)
        val badgeInk = KubaiColorEngine.resolveBadgeColor(
            badgeColor = badgeColor,
            semanticTone = semanticTone,
            fallback = KubaiColorEngine.LAYERED_BADGE_DEFAULT,
        )
        val deepEdge = KubaiColorEngine.tint(SRC_DEEP, palette.edge)
        val darkEdge = KubaiColorEngine.tint(SRC_DARK, palette.edge)
        val primaryEdge = KubaiColorEngine.tint(SRC_EDGE_PRIMARY, palette.edge)
        val midFill = KubaiColorEngine.tint(SRC_MID, palette.fill)

        val cache = Array(LayeredColorRole.entries.size) { Color.Transparent }
        cache[LayeredColorRole.EDGE_PRIMARY.ordinal] = primaryEdge
        cache[LayeredColorRole.DEEP.ordinal] = deepEdge
        cache[LayeredColorRole.DARK_EDGE.ordinal] = darkEdge
        cache[LayeredColorRole.DARK_FILL.ordinal] = KubaiColorEngine.tint(SRC_DARK, palette.fill)
        cache[LayeredColorRole.MID_FILL.ordinal] = midFill
        cache[LayeredColorRole.LO_BOT.ordinal] = KubaiColorEngine.tint(SRC_LO_BOT, palette.fill)
        cache[LayeredColorRole.LO_MID.ordinal] = KubaiColorEngine.tint(SRC_LO_MID, palette.fill)
        cache[LayeredColorRole.UP_BAND.ordinal] = KubaiColorEngine.tint(SRC_UP_BAND, palette.fill)
        cache[LayeredColorRole.LO_TOP.ordinal] = KubaiColorEngine.tint(SRC_LO_TOP, palette.fill)
        cache[LayeredColorRole.BAND_END.ordinal] = KubaiColorEngine.tint(SRC_BAND_END, palette.fill)
        cache[LayeredColorRole.UP_BOT.ordinal] = KubaiColorEngine.tint(SRC_UP_BOT, palette.fill)
        cache[LayeredColorRole.UP_MID.ordinal] = KubaiColorEngine.tint(SRC_UP_MID, palette.fill)
        cache[LayeredColorRole.UP_TOP.ordinal] = KubaiColorEngine.tint(SRC_UP_TOP, palette.fill)
        cache[LayeredColorRole.LINE.ordinal] = KubaiColorEngine.tint(SRC_LINE, palette.fill)
        cache[LayeredColorRole.PURE_DEEP.ordinal] = KubaiColorEngine.layeredPureTop(deepEdge, palette)
        cache[LayeredColorRole.PURE_DARK.ordinal] = KubaiColorEngine.layeredPureTop(darkEdge, palette)
        cache[LayeredColorRole.PURE_PRIMARY.ordinal] = KubaiColorEngine.layeredPureTop(primaryEdge, palette)
        cache[LayeredColorRole.PURE_MID.ordinal] = KubaiColorEngine.layeredPureTop(midFill, palette)
        cache[LayeredColorRole.BADGE.ordinal] = KubaiColorEngine.tint(SRC_EDGE_PRIMARY, badgeInk)
        cache[LayeredColorRole.WHITE_MARK.ordinal] = KubaiColorEngine.layeredWhite(palette)
        return ColorContext(palette = palette, badgeInk = badgeInk, roleCache = cache)
    }

    private fun resolveSolidColor(color: LayeredColor, ctx: ColorContext): Color? = when (color) {
        LayeredColor.None -> null
        LayeredColor.Black -> Color.Black
        LayeredColor.PureWhite -> Color.White
        is LayeredColor.Role -> ctx.roleCache[color.role.ordinal]
        is LayeredColor.Gradient -> null
        is LayeredColor.CustomTint -> {
            val sel = when {
                color.badge -> ctx.badgeInk
                color.edge -> ctx.palette.edge
                else -> ctx.palette.fill
            }
            val tinted = tintByRatio(color.amtR, color.amtG, sel)
            if (color.pureTop) KubaiColorEngine.layeredPureTop(tinted, ctx.palette) else tinted
        }
    }

    private fun tintByRatio(amtR: Float, amtG: Float, sel: Color): Color {
        val sr = floor(sel.red * 255.0 + 0.5).toInt().coerceIn(0, 255)
        val sg = floor(sel.green * 255.0 + 0.5).toInt().coerceIn(0, 255)
        val sb = floor(sel.blue * 255.0 + 0.5).toInt().coerceIn(0, 255)
        val sa = floor(sel.alpha * 255.0 + 0.5).toInt().coerceIn(0, 255)

        fun applyAmt(ch: Int, amt: Double): Int {
            val v = if (amt >= 0.0) ch + (255 - ch) * amt else ch * (1.0 + amt)
            return floor(v + 0.5).toInt().coerceIn(0, 255)
        }

        val ar = amtR.toDouble()
        val ag = amtG.toDouble()
        return Color(
            red = applyAmt(sr, ar),
            green = applyAmt(sg, ag),
            blue = applyAmt(sb, ar),
            alpha = sa,
        )
    }

    // ---------- Animated Channel Lookups ----------

    private fun evalScalar(ctx: DrawContext, animId: Int, attr: LayeredAttr, fallback: Float): Float {
        val ch = ctx.channelIndex.channelOf(animId, attr)
        if (ch < 0) return fallback
        val arr = ctx.frame.values[ch]
        return if (arr.isNotEmpty()) arr[0] else fallback
    }

    private fun evalTransform(ctx: DrawContext, node: LayeredNode): SvgMatrix {
        val ch = ctx.channelIndex.channelOf(node.animId, LayeredAttr.TRANSFORM)
        val skel: String
        val nums: FloatArray
        if (ch >= 0) {
            skel = ctx.frame.skeletons[ch]
            nums = ctx.frame.values[ch]
        } else {
            skel = node.transformSkeleton
            nums = node.transformValues
        }
        return buildTransformMatrix(skel, nums)
    }

    private fun evalDashArray(ctx: DrawContext, animId: Int, fallback: FloatArray?): FloatArray? {
        val ch = ctx.channelIndex.channelOf(animId, LayeredAttr.STROKE_DASHARRAY)
        if (ch < 0) return fallback
        val skel = ctx.frame.skeletons[ch]
        if (skel.isEmpty()) return null
        return ctx.frame.values[ch]
    }

    internal fun buildTransformMatrix(skeleton: String, nums: FloatArray): SvgMatrix {
        if (skeleton.isEmpty()) return SvgMatrix.IDENTITY
        var acc = SvgMatrix.IDENTITY
        var ni = 0
        for (i in skeleton.indices) {
            val next = when (skeleton[i]) {
                'T' -> {
                    val tx = nums[ni++]
                    val ty = nums[ni++]
                    SvgMatrix.translate(tx, ty)
                }

                'S' -> {
                    val sx = nums[ni++]
                    val sy = nums[ni++]
                    SvgMatrix.scale(sx, sy)
                }

                'R' -> {
                    val deg = nums[ni++]
                    val cx = nums[ni++]
                    val cy = nums[ni++]
                    SvgMatrix.rotate(deg, cx, cy)
                }

                'X' -> SvgMatrix.skewX(nums[ni++])
                'Y' -> SvgMatrix.skewY(nums[ni++])
                'M' -> SvgMatrix(
                    a = nums[ni++],
                    b = nums[ni++],
                    c = nums[ni++],
                    d = nums[ni++],
                    e = nums[ni++],
                    f = nums[ni++],
                )

                else -> SvgMatrix.IDENTITY
            }
            acc = acc * next
        }
        return acc
    }

    internal fun buildPathFromNormalized(
        skeleton: String,
        nums: FloatArray,
        fillRuleEvenOdd: Boolean,
    ): Path {
        val path = Path().apply {
            fillType = if (fillRuleEvenOdd) PathFillType.EvenOdd else PathFillType.NonZero
        }
        if (skeleton.isEmpty()) return path
        var ni = 0
        var curX = 0f
        var curY = 0f
        var startX = 0f
        var startY = 0f
        for (i in skeleton.indices) {
            when (skeleton[i]) {
                'M' -> {
                    val x = nums[ni++]
                    val y = nums[ni++]
                    path.moveTo(x, y)
                    curX = x
                    curY = y
                    startX = x
                    startY = y
                }

                'L' -> {
                    val x = nums[ni++]
                    val y = nums[ni++]
                    path.lineTo(x, y)
                    curX = x
                    curY = y
                }

                'Q' -> {
                    val cx = nums[ni++]
                    val cy = nums[ni++]
                    val x = nums[ni++]
                    val y = nums[ni++]
                    // Skip degenerate zero-length quadratic corners (e.g. rr(..., r=0)) which
                    // carry no tangent per SVG §F.5 and trigger Skia stroker artifacts at shallow angles.
                    if (
                        abs(cx - curX) > 1e-5f || abs(cy - curY) > 1e-5f ||
                        abs(x - curX) > 1e-5f || abs(y - curY) > 1e-5f
                    ) {
                        path.quadraticTo(cx, cy, x, y)
                    }
                    curX = x
                    curY = y
                }

                'C' -> {
                    val x1 = nums[ni++]
                    val y1 = nums[ni++]
                    val x2 = nums[ni++]
                    val y2 = nums[ni++]
                    val x = nums[ni++]
                    val y = nums[ni++]
                    if (
                        abs(x1 - curX) > 1e-5f || abs(y1 - curY) > 1e-5f ||
                        abs(x2 - curX) > 1e-5f || abs(y2 - curY) > 1e-5f ||
                        abs(x - curX) > 1e-5f || abs(y - curY) > 1e-5f
                    ) {
                        path.cubicTo(x1, y1, x2, y2, x, y)
                    }
                    curX = x
                    curY = y
                }

                'Z' -> {
                    path.close()
                    curX = startX
                    curY = startY
                }
            }
        }
        return path
    }

    private fun buildSubpathsFromNormalized(
        skeleton: String,
        nums: FloatArray,
        fillRuleEvenOdd: Boolean,
    ): List<Path> {
        val result = ArrayList<Path>(4)
        var current: Path? = null
        var ni = 0
        var curX = 0f
        var curY = 0f
        var startX = 0f
        var startY = 0f
        for (i in skeleton.indices) {
            when (skeleton[i]) {
                'M' -> {
                    val x = nums[ni++]
                    val y = nums[ni++]
                    val p = Path().apply {
                        fillType = if (fillRuleEvenOdd) PathFillType.EvenOdd else PathFillType.NonZero
                        moveTo(x, y)
                    }
                    result.add(p)
                    current = p
                    curX = x
                    curY = y
                    startX = x
                    startY = y
                }

                'L' -> {
                    val x = nums[ni++]
                    val y = nums[ni++]
                    current?.lineTo(x, y)
                    curX = x
                    curY = y
                }

                'Q' -> {
                    val cx = nums[ni++]
                    val cy = nums[ni++]
                    val x = nums[ni++]
                    val y = nums[ni++]
                    if (
                        abs(cx - curX) > 1e-5f || abs(cy - curY) > 1e-5f ||
                        abs(x - curX) > 1e-5f || abs(y - curY) > 1e-5f
                    ) {
                        current?.quadraticTo(cx, cy, x, y)
                    }
                    curX = x
                    curY = y
                }

                'C' -> {
                    val x1 = nums[ni++]
                    val y1 = nums[ni++]
                    val x2 = nums[ni++]
                    val y2 = nums[ni++]
                    val x = nums[ni++]
                    val y = nums[ni++]
                    if (
                        abs(x1 - curX) > 1e-5f || abs(y1 - curY) > 1e-5f ||
                        abs(x2 - curX) > 1e-5f || abs(y2 - curY) > 1e-5f ||
                        abs(x - curX) > 1e-5f || abs(y - curY) > 1e-5f
                    ) {
                        current?.cubicTo(x1, y1, x2, y2, x, y)
                    }
                    curX = x
                    curY = y
                }

                'Z' -> {
                    current?.close()
                    curX = startX
                    curY = startY
                }
            }
        }
        return result
    }

    private fun measureNormalizedPathLength(skeleton: String, nums: FloatArray): Float {
        if (skeleton.isEmpty()) return 0f
        val measure = PathMeasure()
        val scaleMatrix = Matrix().apply { scale(MEASURE_SCALE, MEASURE_SCALE) }
        var total = 0f
        var sub: Path? = null
        var ni = 0

        fun flushSub() {
            val sp = sub ?: return
            sp.transform(scaleMatrix)
            measure.setPath(sp, false)
            total += measure.length / MEASURE_SCALE
            sub = null
        }

        for (i in skeleton.indices) {
            when (skeleton[i]) {
                'M' -> {
                    flushSub()
                    sub = Path().apply { moveTo(nums[ni++], nums[ni++]) }
                }

                'L' -> sub?.lineTo(nums[ni++], nums[ni++])
                'Q' -> sub?.quadraticTo(nums[ni++], nums[ni++], nums[ni++], nums[ni++])
                'C' -> sub?.cubicTo(
                    nums[ni++], nums[ni++],
                    nums[ni++], nums[ni++],
                    nums[ni++], nums[ni++],
                )

                'Z' -> sub?.close()
            }
        }
        flushSub()
        return total
    }

    // ---------- Recursive Node Drawing ----------

    private fun DrawScope.drawNode(
        node: LayeredNode,
        ctx: DrawContext,
        maskMode: MaskRenderMode,
    ) {
        val opacity = evalScalar(ctx, node.animId, LayeredAttr.OPACITY, node.opacity).coerceIn(0f, 1f)
        if (opacity <= 0f) return

        val maskDef = if (maskMode == MaskRenderMode.NONE && node.maskIndex >= 0) {
            ctx.body.masks[node.maskIndex]
        } else {
            null
        }
        val clipDef = if (node.clipPathIndex >= 0) ctx.body.clipPaths[node.clipPathIndex] else null
        val transform = evalTransform(ctx, node)

        val drawClipped: DrawScope.() -> Unit = {
            val drawBody: DrawScope.() -> Unit = {
                when (node) {
                    is LayeredNode.Group -> {
                        for (child in node.children) {
                            drawNode(child, ctx, maskMode)
                        }
                    }

                    is LayeredNode.Path -> drawPathNode(node, ctx, maskMode)
                    is LayeredNode.Circle -> drawCircleNode(node, ctx, maskMode)
                    is LayeredNode.Ellipse -> drawEllipseNode(node, ctx, maskMode)
                    is LayeredNode.Rect -> drawRectNode(node, ctx, maskMode)
                    is LayeredNode.Text -> drawTextNode(node, ctx, maskMode)
                }
            }

            if (opacity < 1f) {
                val layerPaint = Paint().apply {
                    alpha = opacity
                    blendMode = BlendMode.SrcOver
                }
                drawContext.canvas.saveLayer(ctx.layerBounds, layerPaint)
                try {
                    drawBody()
                } finally {
                    drawContext.canvas.restore()
                }
            } else {
                drawBody()
            }
        }

        val drawMaskedAndClipped: DrawScope.() -> Unit = {
            val drawWithClip: DrawScope.() -> Unit = {
                if (clipDef != null && clipDef.nodes.isNotEmpty()) {
                    val clip = buildClipPath(clipDef.nodes, ctx)
                    clipPath(clip) {
                        drawClipped()
                    }
                } else {
                    drawClipped()
                }
            }

            if (maskDef != null) {
                val bounds = Rect(
                    left = maskDef.x,
                    top = maskDef.y,
                    right = maskDef.x + maskDef.width,
                    bottom = maskDef.y + maskDef.height,
                )
                drawContext.canvas.saveLayer(bounds, Paint())
                try {
                    drawWithClip()
                    val dstInPaint = Paint().apply { blendMode = BlendMode.DstIn }
                    drawContext.canvas.saveLayer(bounds, dstInPaint)
                    try {
                        for (mNode in maskDef.nodes) {
                            drawNode(mNode, ctx, MaskRenderMode.LUMINANCE_MASK)
                        }
                    } finally {
                        drawContext.canvas.restore()
                    }
                } finally {
                    drawContext.canvas.restore()
                }
            } else {
                drawWithClip()
            }
        }

        // Per SVG 1.1 §14.4, `mask` and `clip-path` (`userSpaceOnUse`) are evaluated inside the
        // referencing element's own `transform` coordinate system.
        if (!transform.isIdentity) {
            withTransform({
                transform(transform.toComposeMatrix())
            }) {
                drawMaskedAndClipped()
            }
        } else {
            drawMaskedAndClipped()
        }
    }

    private fun buildClipPath(nodes: List<LayeredNode>, ctx: DrawContext): Path {
        val clip = Path()
        var anyEvenOdd = false
        for (cn in nodes) {
            val sub = when (cn) {
                is LayeredNode.Path -> {
                    if (cn.fillRuleEvenOdd) anyEvenOdd = true
                    val dCh = ctx.channelIndex.channelOf(cn.animId, LayeredAttr.D)
                    val skel = if (dCh >= 0) ctx.frame.skeletons[dCh] else cn.pathSkeleton
                    val nums = if (dCh >= 0) ctx.frame.values[dCh] else cn.pathNumbers
                    buildPathFromNormalized(skel, nums, cn.fillRuleEvenOdd)
                }

                is LayeredNode.Rect -> {
                    val x = evalScalar(ctx, cn.animId, LayeredAttr.X, cn.x)
                    val y = evalScalar(ctx, cn.animId, LayeredAttr.Y, cn.y)
                    val w = evalScalar(ctx, cn.animId, LayeredAttr.WIDTH, cn.width).coerceAtLeast(0f)
                    val h = evalScalar(ctx, cn.animId, LayeredAttr.HEIGHT, cn.height).coerceAtLeast(0f)
                    val rx = evalScalar(ctx, cn.animId, LayeredAttr.RX, cn.rx).coerceAtLeast(0f)
                    val ry = evalScalar(ctx, cn.animId, LayeredAttr.RY, cn.ry).coerceAtLeast(0f)
                    buildRectPath(x, y, w, h, rx, ry)
                }

                is LayeredNode.Circle -> {
                    val cx = evalScalar(ctx, cn.animId, LayeredAttr.CX, cn.cx)
                    val cy = evalScalar(ctx, cn.animId, LayeredAttr.CY, cn.cy)
                    val r = evalScalar(ctx, cn.animId, LayeredAttr.R, cn.r).coerceAtLeast(0f)
                    Path().apply { addOval(Rect(cx - r, cy - r, cx + r, cy + r)) }
                }

                else -> continue
            }
            val m = evalTransform(ctx, cn)
            if (!m.isIdentity) {
                sub.transform(m.toComposeMatrix())
            }
            clip.addPath(sub)
        }
        if (anyEvenOdd) {
            clip.fillType = PathFillType.EvenOdd
        }
        return clip
    }

    private fun DrawScope.drawPathNode(
        node: LayeredNode.Path,
        ctx: DrawContext,
        maskMode: MaskRenderMode,
    ) {
        val dCh = ctx.channelIndex.channelOf(node.animId, LayeredAttr.D)
        val skel: String
        val nums: FloatArray
        val path: Path
        if (dCh >= 0) {
            skel = ctx.frame.skeletons[dCh]
            nums = ctx.frame.values[dCh]
            if (skel.isEmpty()) return
            val cached = ctx.animatedPathCache[dCh]
            if (cached != null && !node.fillRuleEvenOdd) {
                path = cached
            } else {
                path = buildPathFromNormalized(skel, nums, node.fillRuleEvenOdd)
                if (!node.fillRuleEvenOdd) {
                    ctx.animatedPathCache[dCh] = path
                }
            }
        } else {
            skel = node.pathSkeleton
            nums = node.pathNumbers
            if (skel.isEmpty()) return
            path = buildPathFromNormalized(skel, nums, node.fillRuleEvenOdd)
        }

        val fillOpacity = evalScalar(ctx, node.animId, LayeredAttr.FILL_OPACITY, node.fillOpacity).coerceIn(0f, 1f)
        val strokeOpacity = evalScalar(ctx, node.animId, LayeredAttr.STROKE_OPACITY, node.strokeOpacity).coerceIn(0f, 1f)
        val strokeWidth = evalScalar(ctx, node.animId, LayeredAttr.STROKE_WIDTH, node.strokeWidth).coerceAtLeast(0f)
        val dashArray = evalDashArray(ctx, node.animId, node.dashArray)
        val dashOffset = evalScalar(ctx, node.animId, LayeredAttr.STROKE_DASHOFFSET, node.dashOffset)

        val strokeSubpaths = if (
            node.stroke !is LayeredColor.None &&
            strokeWidth > 0f &&
            strokeOpacity >= 1f &&
            dashArray == null &&
            maskMode == MaskRenderMode.NONE &&
            skel.indexOf('M', startIndex = 1) >= 0
        ) {
            buildSubpathsFromNormalized(skel, nums, node.fillRuleEvenOdd)
        } else {
            null
        }

        drawGeometry(
            path = path,
            strokeSubpaths = strokeSubpaths,
            fill = node.fill,
            fillOpacity = fillOpacity,
            stroke = node.stroke,
            strokeWidth = strokeWidth,
            strokeOpacity = strokeOpacity,
            strokeCap = node.strokeCap,
            strokeJoin = node.strokeJoin,
            dashArray = dashArray,
            dashOffset = dashOffset,
            pathLength = node.pathLength,
            computeTotalLength = { measureNormalizedPathLength(skel, nums) },
            ctx = ctx,
            maskMode = maskMode,
        )
    }

    private fun DrawScope.drawCircleNode(
        node: LayeredNode.Circle,
        ctx: DrawContext,
        maskMode: MaskRenderMode,
    ) {
        val cx = evalScalar(ctx, node.animId, LayeredAttr.CX, node.cx)
        val cy = evalScalar(ctx, node.animId, LayeredAttr.CY, node.cy)
        val r = evalScalar(ctx, node.animId, LayeredAttr.R, node.r).coerceAtLeast(0f)
        if (r <= 0f) return

        val path = Path().apply {
            addOval(Rect(cx - r, cy - r, cx + r, cy + r), Path.Direction.Clockwise)
        }
        val fillOpacity = evalScalar(ctx, node.animId, LayeredAttr.FILL_OPACITY, node.fillOpacity).coerceIn(0f, 1f)
        val strokeOpacity = evalScalar(ctx, node.animId, LayeredAttr.STROKE_OPACITY, node.strokeOpacity).coerceIn(0f, 1f)
        val strokeWidth = evalScalar(ctx, node.animId, LayeredAttr.STROKE_WIDTH, node.strokeWidth).coerceAtLeast(0f)
        val dashArray = evalDashArray(ctx, node.animId, node.dashArray)
        val dashOffset = evalScalar(ctx, node.animId, LayeredAttr.STROKE_DASHOFFSET, node.dashOffset)

        drawGeometry(
            path = path,
            fill = node.fill,
            fillOpacity = fillOpacity,
            stroke = node.stroke,
            strokeWidth = strokeWidth,
            strokeOpacity = strokeOpacity,
            strokeCap = node.strokeCap,
            strokeJoin = LayeredStrokeJoin.MITER,
            dashArray = dashArray,
            dashOffset = dashOffset,
            pathLength = null,
            computeTotalLength = { (2.0 * kotlin.math.PI * r).toFloat() },
            ctx = ctx,
            maskMode = maskMode,
        )
    }

    private fun DrawScope.drawEllipseNode(
        node: LayeredNode.Ellipse,
        ctx: DrawContext,
        maskMode: MaskRenderMode,
    ) {
        val cx = evalScalar(ctx, node.animId, LayeredAttr.CX, node.cx)
        val cy = evalScalar(ctx, node.animId, LayeredAttr.CY, node.cy)
        val rx = evalScalar(ctx, node.animId, LayeredAttr.RX, node.rx).coerceAtLeast(0f)
        val ry = evalScalar(ctx, node.animId, LayeredAttr.RY, node.ry).coerceAtLeast(0f)
        if (rx <= 0f || ry <= 0f) return

        val path = Path().apply {
            addOval(Rect(cx - rx, cy - ry, cx + rx, cy + ry), Path.Direction.Clockwise)
        }
        val fillOpacity = evalScalar(ctx, node.animId, LayeredAttr.FILL_OPACITY, node.fillOpacity).coerceIn(0f, 1f)
        val strokeOpacity = evalScalar(ctx, node.animId, LayeredAttr.STROKE_OPACITY, node.strokeOpacity).coerceIn(0f, 1f)
        val strokeWidth = evalScalar(ctx, node.animId, LayeredAttr.STROKE_WIDTH, node.strokeWidth).coerceAtLeast(0f)

        drawGeometry(
            path = path,
            fill = node.fill,
            fillOpacity = fillOpacity,
            stroke = node.stroke,
            strokeWidth = strokeWidth,
            strokeOpacity = strokeOpacity,
            strokeCap = LayeredStrokeCap.BUTT,
            strokeJoin = LayeredStrokeJoin.MITER,
            dashArray = null,
            dashOffset = 0f,
            pathLength = null,
            computeTotalLength = { 0f },
            ctx = ctx,
            maskMode = maskMode,
        )
    }

    private fun DrawScope.drawRectNode(
        node: LayeredNode.Rect,
        ctx: DrawContext,
        maskMode: MaskRenderMode,
    ) {
        val x = evalScalar(ctx, node.animId, LayeredAttr.X, node.x)
        val y = evalScalar(ctx, node.animId, LayeredAttr.Y, node.y)
        val w = evalScalar(ctx, node.animId, LayeredAttr.WIDTH, node.width).coerceAtLeast(0f)
        val h = evalScalar(ctx, node.animId, LayeredAttr.HEIGHT, node.height).coerceAtLeast(0f)
        if (w <= 0f || h <= 0f) return
        val rx = evalScalar(ctx, node.animId, LayeredAttr.RX, node.rx).coerceAtLeast(0f)
        val ry = evalScalar(ctx, node.animId, LayeredAttr.RY, node.ry).coerceAtLeast(0f)

        val path = buildRectPath(x, y, w, h, rx, ry)
        val fillOpacity = evalScalar(ctx, node.animId, LayeredAttr.FILL_OPACITY, node.fillOpacity).coerceIn(0f, 1f)
        val strokeOpacity = evalScalar(ctx, node.animId, LayeredAttr.STROKE_OPACITY, node.strokeOpacity).coerceIn(0f, 1f)
        val strokeWidth = evalScalar(ctx, node.animId, LayeredAttr.STROKE_WIDTH, node.strokeWidth).coerceAtLeast(0f)

        drawGeometry(
            path = path,
            fill = node.fill,
            fillOpacity = fillOpacity,
            stroke = node.stroke,
            strokeWidth = strokeWidth,
            strokeOpacity = strokeOpacity,
            strokeCap = LayeredStrokeCap.BUTT,
            strokeJoin = LayeredStrokeJoin.MITER,
            dashArray = null,
            dashOffset = 0f,
            pathLength = null,
            computeTotalLength = { 0f },
            ctx = ctx,
            maskMode = maskMode,
        )
    }

    private fun DrawScope.drawTextNode(
        node: LayeredNode.Text,
        ctx: DrawContext,
        maskMode: MaskRenderMode,
    ) {
        if (node.text.isEmpty() || node.fill is LayeredColor.None) return
        val fillOpacity = evalScalar(ctx, node.animId, LayeredAttr.FILL_OPACITY, node.fillOpacity).coerceIn(0f, 1f)
        if (fillOpacity <= 0f) return

        val x = evalScalar(ctx, node.animId, LayeredAttr.X, node.x)
        val y = evalScalar(ctx, node.animId, LayeredAttr.Y, node.y)
        val resolvedColor = resolveSolidColor(node.fill, ctx.colors) ?: return
        val drawColor = if (maskMode == MaskRenderMode.LUMINANCE_MASK) {
            val lum = colorLuminance(resolvedColor)
            Color(1f, 1f, 1f, lum)
        } else {
            resolvedColor
        }

        val outline = platformTextOutline(node.text, node.fontWeight)
        if (outline != null) {
            val scale = node.fontSize / outline.emSize
            val anchorX = when (node.textAnchor) {
                LayeredTextAnchor.START -> 0f
                LayeredTextAnchor.MIDDLE -> outline.width * 0.5f
                LayeredTextAnchor.END -> outline.width
            }
            withTransform({
                translate(x, y)
                scale(scale, scale, pivot = Offset.Zero)
                translate(-anchorX, 0f)
            }) {
                drawPath(
                    path = outline.path,
                    color = drawColor,
                    alpha = fillOpacity,
                    style = Fill,
                )
            }
            return
        }

        val measurer = ctx.textMeasurer ?: return
        val scale = max(ctx.iconScale, 1f) * 4f
        val pixelFontSize = node.fontSize * scale
        val layout = measurer.measure(
            text = node.text,
            style = TextStyle(
                color = drawColor,
                fontSize = pixelFontSize.sp,
                fontWeight = FontWeight(node.fontWeight.coerceIn(100, 900)),
                fontFamily = platformUiSansFontFamily(),
                drawStyle = Fill,
            ),
            density = UNIT_DENSITY,
            softWrap = false,
            maxLines = 1,
        )

        val anchorX = when (node.textAnchor) {
            LayeredTextAnchor.START -> 0f
            LayeredTextAnchor.MIDDLE -> layout.size.width * 0.5f
            LayeredTextAnchor.END -> layout.size.width.toFloat()
        }
        val baselineY = layout.firstBaseline

        val invScale = 1f / scale
        withTransform({
            translate(x, y)
            scale(invScale, invScale, pivot = Offset.Zero)
        }) {
            drawText(
                textLayoutResult = layout,
                color = drawColor,
                topLeft = Offset(-anchorX, -baselineY),
                alpha = fillOpacity,
            )
        }
    }

    private fun buildRectPath(x: Float, y: Float, w: Float, h: Float, rx: Float, ry: Float): Path =
        Path().apply {
            val r = Rect(x, y, x + w, y + h)
            if (rx > 0f || ry > 0f) {
                val crx = if (rx > 0f) rx else ry
                val cry = if (ry > 0f) ry else rx
                addRoundRect(RoundRect(r, CornerRadius(crx, cry)), Path.Direction.Clockwise)
            } else {
                addRect(r, Path.Direction.Clockwise)
            }
        }

    // ---------- Geometry Fill + Stroke Drawing ----------

    private fun DrawScope.drawGeometry(
        path: Path,
        fill: LayeredColor,
        fillOpacity: Float,
        stroke: LayeredColor,
        strokeWidth: Float,
        strokeOpacity: Float,
        strokeCap: LayeredStrokeCap,
        strokeJoin: LayeredStrokeJoin,
        dashArray: FloatArray?,
        dashOffset: Float,
        pathLength: Float?,
        computeTotalLength: () -> Float,
        ctx: DrawContext,
        maskMode: MaskRenderMode,
        strokeSubpaths: List<Path>? = null,
    ) {
        val bounds = path.getBounds()

        if (fill !is LayeredColor.None && fillOpacity > 0f) {
            if (maskMode == MaskRenderMode.LUMINANCE_MASK) {
                drawMaskPaint(path, fill, fillOpacity, bounds, ctx)
            } else {
                val brush = resolveBrush(fill, bounds, ctx)
                if (brush != null) {
                    drawPath(
                        path = path,
                        brush = brush,
                        alpha = fillOpacity,
                        style = Fill,
                    )
                }
            }
        }

        if (stroke !is LayeredColor.None && strokeWidth > 0f && strokeOpacity > 0f) {
            val dashResult = buildDashEffectOrHide(dashArray, dashOffset, pathLength, computeTotalLength)
            if (dashResult === DASH_HIDDEN_SENTINEL) {
                return
            }

            val brush = if (maskMode == MaskRenderMode.LUMINANCE_MASK) {
                resolveMaskBrush(stroke, bounds, ctx)
            } else {
                resolveBrush(stroke, bounds, ctx)
            }
            if (brush != null) {
                val blend = if (maskMode == MaskRenderMode.LUMINANCE_MASK && stroke is LayeredColor.Black) {
                    BlendMode.DstOut
                } else {
                    BlendMode.SrcOver
                }
                val paint = Paint().apply {
                    isAntiAlias = true
                    style = PaintingStyle.Stroke
                    blendMode = blend
                    this.strokeWidth = strokeWidth
                    this.strokeMiterLimit = 4f
                    this.strokeCap = toComposeCap(strokeCap)
                    this.strokeJoin = toComposeJoin(strokeJoin)
                    this.pathEffect = dashResult
                }
                brush.applyTo(size, paint, strokeOpacity)
                if (strokeSubpaths != null && strokeSubpaths.size > 1) {
                    for (sp in strokeSubpaths) {
                        drawContext.canvas.drawPath(sp, paint)
                    }
                } else {
                    drawContext.canvas.drawPath(path, paint)
                }
            }
        }
    }

    private fun DrawScope.drawMaskPaint(
        path: Path,
        fill: LayeredColor,
        fillOpacity: Float,
        bounds: Rect,
        ctx: DrawContext,
    ) {
        when (fill) {
            LayeredColor.Black -> {
                drawPath(
                    path = path,
                    color = Color.Black,
                    alpha = fillOpacity,
                    style = Fill,
                    blendMode = BlendMode.DstOut,
                )
            }

            LayeredColor.PureWhite -> {
                drawPath(
                    path = path,
                    color = Color.White,
                    alpha = fillOpacity,
                    style = Fill,
                    blendMode = BlendMode.SrcOver,
                )
            }

            else -> {
                val brush = resolveMaskBrush(fill, bounds, ctx) ?: return
                drawPath(
                    path = path,
                    brush = brush,
                    alpha = fillOpacity,
                    style = Fill,
                    blendMode = BlendMode.SrcOver,
                )
            }
        }
    }

    private fun resolveMaskBrush(color: LayeredColor, bounds: Rect, ctx: DrawContext): Brush? = when (color) {
        LayeredColor.None -> null
        LayeredColor.Black -> SolidColor(Color.Black)
        LayeredColor.PureWhite -> SolidColor(Color.White)
        is LayeredColor.Gradient -> {
            val grad = ctx.body.gradients.getOrNull(color.index) ?: return null
            buildLinearGradientBrush(grad, bounds, ctx.colors, luminanceAsAlpha = true)
        }

        else -> {
            val c = resolveSolidColor(color, ctx.colors) ?: return null
            SolidColor(Color(1f, 1f, 1f, colorLuminance(c)))
        }
    }

    private fun resolveBrush(color: LayeredColor, bounds: Rect, ctx: DrawContext): Brush? = when (color) {
        LayeredColor.None -> null
        is LayeredColor.Gradient -> {
            val grad = ctx.body.gradients.getOrNull(color.index) ?: return null
            buildLinearGradientBrush(grad, bounds, ctx.colors, luminanceAsAlpha = false)
        }

        else -> resolveSolidColor(color, ctx.colors)?.let { SolidColor(it) }
    }

    private fun buildLinearGradientBrush(
        grad: LayeredGradient,
        bounds: Rect,
        colors: ColorContext,
        luminanceAsAlpha: Boolean,
    ): Brush {
        val start = if (grad.userSpaceOnUse) {
            Offset(grad.x1, grad.y1)
        } else {
            Offset(bounds.left + grad.x1 * bounds.width, bounds.top + grad.y1 * bounds.height)
        }
        val end = if (grad.userSpaceOnUse) {
            Offset(grad.x2, grad.y2)
        } else {
            Offset(bounds.left + grad.x2 * bounds.width, bounds.top + grad.y2 * bounds.height)
        }
        val stops = Array(grad.stops.size) { i ->
            val st = grad.stops[i]
            val resolved = resolveSolidColor(st.color, colors) ?: Color.Transparent
            val finalColor = if (luminanceAsAlpha) {
                Color(1f, 1f, 1f, colorLuminance(resolved) * resolved.alpha)
            } else {
                resolved
            }
            st.offset to finalColor
        }
        return Brush.linearGradient(colorStops = stops, start = start, end = end)
    }

    // Sentinel PathEffect indicating the entire stroke lies inside a dash gap and should be skipped.
    private val DASH_HIDDEN_SENTINEL: PathEffect = PathEffect.dashPathEffect(floatArrayOf(1f, 1f), 0f)

    private fun buildDashEffectOrHide(
        dashArray: FloatArray?,
        dashOffset: Float,
        pathLength: Float?,
        computeTotalLength: () -> Float,
    ): PathEffect? {
        if (dashArray == null || dashArray.isEmpty()) return null
        val totalLen = computeTotalLength()
        val scale = if (pathLength != null && pathLength > 0f) {
            if (totalLen <= 0f) return DASH_HIDDEN_SENTINEL
            totalLen / pathLength
        } else {
            1f
        }
        val intervals = if (dashArray.size % 2 == 1) {
            FloatArray(dashArray.size * 2) { (dashArray[it % dashArray.size] * scale).coerceAtLeast(0f) }
        } else {
            FloatArray(dashArray.size) { (dashArray[it] * scale).coerceAtLeast(0f) }
        }
        var sum = 0f
        for (v in intervals) sum += v
        if (sum <= 0f) return null
        val scaledOff = dashOffset * scale

        // Guard against Skia emitting a spurious degenerate round/square-cap dot at t=0 when a
        // 2-interval [dash, gap] (including single-value [D] -> [D, D]) places the entire path
        // inside the gap. SVG renderers draw nothing in that state.
        if (intervals.size == 2 && totalLen > 0f) {
            val dash0 = intervals[0]
            val period = dash0 + intervals[1]
            if (period > 0f) {
                val phase = ((scaledOff % period) + period) % period
                if (phase >= dash0 - 1e-3f && (period - phase) >= totalLen - 1e-3f) {
                    return DASH_HIDDEN_SENTINEL
                }
            }
        }
        return PathEffect.dashPathEffect(intervals, scaledOff)
    }

    private fun colorLuminance(c: Color): Float =
        (0.2126f * c.red + 0.7152f * c.green + 0.0722f * c.blue).coerceIn(0f, 1f)

    private fun toComposeCap(cap: LayeredStrokeCap): StrokeCap = when (cap) {
        LayeredStrokeCap.BUTT -> StrokeCap.Butt
        LayeredStrokeCap.ROUND -> StrokeCap.Round
        LayeredStrokeCap.SQUARE -> StrokeCap.Square
    }

    private fun toComposeJoin(join: LayeredStrokeJoin): StrokeJoin = when (join) {
        LayeredStrokeJoin.MITER -> StrokeJoin.Miter
        LayeredStrokeJoin.ROUND -> StrokeJoin.Round
        LayeredStrokeJoin.BEVEL -> StrokeJoin.Bevel
    }
}
