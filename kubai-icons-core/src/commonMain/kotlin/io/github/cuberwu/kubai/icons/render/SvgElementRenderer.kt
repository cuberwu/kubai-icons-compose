package io.github.cuberwu.kubai.icons.render

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PaintingStyle
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import io.github.cuberwu.kubai.icons.svg.ParsedSvgPath
import io.github.cuberwu.kubai.icons.svg.SvgMatrix
import io.github.cuberwu.kubai.icons.svg.SvgPathParser

/**
 * Paint definition for SVG elements (solid colors and linear gradients; no filters or shadows per R7/A24).
 */
sealed interface SvgPaint {
    data object None : SvgPaint
    data class Solid(val color: Color) : SvgPaint
    data class LinearGradientRef(val id: String) : SvgPaint
}

data class SvgGradientStop(
    val offset: Float,
    val color: Color,
)

data class SvgLinearGradientDef(
    val id: String,
    val x1: Float = 0f,
    val y1: Float = 0f,
    val x2: Float = 0f,
    val y2: Float = 1f,
    val objectBoundingBox: Boolean = true,
    val stops: List<SvgGradientStop>,
)

data class SvgClipPathDef(
    val id: String,
    val paths: List<String>,
)

data class SvgMaskItem(
    val node: SvgRenderNode,
    /** True for `#fff` (restore/keep), false for `#000` (knockout/erase). */
    val keep: Boolean,
)

data class SvgMaskDef(
    val id: String,
    val bounds: Rect,
    /** Whether mask starts fully opaque white before applying [items]. */
    val whiteBackground: Boolean = true,
    val items: List<SvgMaskItem>,
)

data class SvgDefs(
    val gradients: Map<String, SvgLinearGradientDef> = emptyMap(),
    val clipPaths: Map<String, SvgClipPathDef> = emptyMap(),
    val masks: Map<String, SvgMaskDef> = emptyMap(),
)

data class SvgStrokeStyle(
    val paint: SvgPaint,
    val width: Float = 1f,
    val cap: StrokeCap = StrokeCap.Butt,
    val join: StrokeJoin = StrokeJoin.Miter,
    val miterLimit: Float = 4f,
    val opacity: Float = 1f,
    val dashArray: FloatArray? = null,
    val dashOffset: Float = 0f,
    val pathLength: Float? = null,
)

sealed interface SvgRenderNode {
    val transform: SvgMatrix
    val opacity: Float
    val clipPathId: String?
    val maskId: String?

    data class Group(
        val children: List<SvgRenderNode>,
        override val transform: SvgMatrix = SvgMatrix.IDENTITY,
        override val opacity: Float = 1f,
        override val clipPathId: String? = null,
        override val maskId: String? = null,
    ) : SvgRenderNode

    data class PathShape(
        val d: String,
        val fill: SvgPaint = SvgPaint.None,
        val fillOpacity: Float = 1f,
        val fillRule: PathFillType = PathFillType.NonZero,
        val stroke: SvgStrokeStyle? = null,
        override val transform: SvgMatrix = SvgMatrix.IDENTITY,
        override val opacity: Float = 1f,
        override val clipPathId: String? = null,
        override val maskId: String? = null,
    ) : SvgRenderNode

    data class CircleShape(
        val cx: Float,
        val cy: Float,
        val r: Float,
        val fill: SvgPaint = SvgPaint.None,
        val fillOpacity: Float = 1f,
        val stroke: SvgStrokeStyle? = null,
        override val transform: SvgMatrix = SvgMatrix.IDENTITY,
        override val opacity: Float = 1f,
        override val clipPathId: String? = null,
        override val maskId: String? = null,
    ) : SvgRenderNode

    data class RectShape(
        val x: Float,
        val y: Float,
        val width: Float,
        val height: Float,
        val rx: Float = 0f,
        val ry: Float = 0f,
        val fill: SvgPaint = SvgPaint.None,
        val fillOpacity: Float = 1f,
        val stroke: SvgStrokeStyle? = null,
        override val transform: SvgMatrix = SvgMatrix.IDENTITY,
        override val opacity: Float = 1f,
        override val clipPathId: String? = null,
        override val maskId: String? = null,
    ) : SvgRenderNode
}

/**
 * General Compose Canvas renderer for SVG element trees (R7, A24).
 *
 * Supports fills, strokes (width, cap, join, dash, pathLength), linear gradients,
 * transforms, clip paths, exact luminance-alpha masks, opacity, and fill rules.
 * Strictly contains NO filter or drop-shadow rendering calls.
 */
object SvgElementRenderer {
    fun DrawScope.drawSvgTree(
        nodes: List<SvgRenderNode>,
        defs: SvgDefs,
        layerBounds: Rect,
    ) {
        for (node in nodes) {
            drawNode(node, defs, layerBounds, maskMode = null)
        }
    }

    private enum class MaskDrawMode { KEEP_WHITE, ERASE_BLACK }

    private fun DrawScope.drawNode(
        node: SvgRenderNode,
        defs: SvgDefs,
        layerBounds: Rect,
        maskMode: MaskDrawMode?,
    ) {
        if (node.opacity <= 0f) return

        val maskDef = if (maskMode == null) node.maskId?.let { defs.masks[it] } else null
        val clipDef = node.clipPathId?.let { defs.clipPaths[it] }

        val renderContent: DrawScope.() -> Unit = {
            val drawTransformed: DrawScope.() -> Unit = {
                val drawClipped: DrawScope.() -> Unit = {
                    val drawBody: DrawScope.() -> Unit = {
                        when (node) {
                            is SvgRenderNode.Group -> {
                                for (child in node.children) {
                                    drawNode(child, defs, layerBounds, maskMode)
                                }
                            }

                            is SvgRenderNode.PathShape -> {
                                val parsed = SvgPathParser.parse(node.d, node.fillRule)
                                drawGeometry(parsed, node.fill, node.fillOpacity, node.stroke, defs, maskMode)
                            }

                            is SvgRenderNode.CircleShape -> {
                                val path = Path().apply {
                                    addOval(Rect(node.cx - node.r, node.cy - node.r, node.cx + node.r, node.cy + node.r))
                                }
                                val parsed = ParsedSvgPath(path, listOf(path))
                                drawGeometry(parsed, node.fill, node.fillOpacity, node.stroke, defs, maskMode)
                            }

                            is SvgRenderNode.RectShape -> {
                                val path = Path().apply {
                                    val r = Rect(node.x, node.y, node.x + node.width, node.y + node.height)
                                    if (node.rx > 0f || node.ry > 0f) {
                                        val crx = if (node.rx > 0f) node.rx else node.ry
                                        val cry = if (node.ry > 0f) node.ry else node.rx
                                        addRoundRect(RoundRect(r, CornerRadius(crx, cry)))
                                    } else {
                                        addRect(r)
                                    }
                                }
                                val parsed = ParsedSvgPath(path, listOf(path))
                                drawGeometry(parsed, node.fill, node.fillOpacity, node.stroke, defs, maskMode)
                            }
                        }
                    }

                    if (node.opacity < 1f) {
                        val blend = when (maskMode) {
                            MaskDrawMode.ERASE_BLACK -> BlendMode.DstOut
                            MaskDrawMode.KEEP_WHITE, null -> BlendMode.SrcOver
                        }
                        val paint = Paint().apply {
                            alpha = node.opacity.coerceIn(0f, 1f)
                            blendMode = blend
                        }
                        drawContext.canvas.saveLayer(layerBounds, paint)
                        try {
                            drawBody()
                        } finally {
                            drawContext.canvas.restore()
                        }
                    } else {
                        drawBody()
                    }
                }

                if (clipDef != null && clipDef.paths.isNotEmpty()) {
                    val clip = Path()
                    for (cp in clipDef.paths) {
                        clip.addPath(SvgPathParser.parse(cp).path)
                    }
                    clipPath(clip) {
                        drawClipped()
                    }
                } else {
                    drawClipped()
                }
            }

            if (!node.transform.isIdentity) {
                withTransform({
                    transform(node.transform.toComposeMatrix())
                }) {
                    drawTransformed()
                }
            } else {
                drawTransformed()
            }
        }

        if (maskDef != null) {
            val bounds = maskDef.bounds
            drawContext.canvas.saveLayer(bounds, Paint())
            try {
                renderContent()
                val dstInPaint = Paint().apply { blendMode = BlendMode.DstIn }
                drawContext.canvas.saveLayer(bounds, dstInPaint)
                try {
                    if (maskDef.whiteBackground) {
                        drawRect(
                            color = Color.White,
                            topLeft = Offset(bounds.left, bounds.top),
                            size = bounds.size,
                            blendMode = BlendMode.Src,
                        )
                    }
                    for (item in maskDef.items) {
                        drawNode(
                            node = item.node,
                            defs = defs,
                            layerBounds = bounds,
                            maskMode = if (item.keep) MaskDrawMode.KEEP_WHITE else MaskDrawMode.ERASE_BLACK,
                        )
                    }
                } finally {
                    drawContext.canvas.restore()
                }
            } finally {
                drawContext.canvas.restore()
            }
        } else {
            renderContent()
        }
    }

    private fun DrawScope.drawGeometry(
        parsed: ParsedSvgPath,
        fill: SvgPaint,
        fillOpacity: Float,
        stroke: SvgStrokeStyle?,
        defs: SvgDefs,
        maskMode: MaskDrawMode?,
    ) {
        val bounds = parsed.path.getBounds()
        val blend = when (maskMode) {
            MaskDrawMode.ERASE_BLACK -> BlendMode.DstOut
            MaskDrawMode.KEEP_WHITE, null -> BlendMode.SrcOver
        }

        if (fill !is SvgPaint.None && fillOpacity > 0f) {
            val brush = when (maskMode) {
                MaskDrawMode.KEEP_WHITE -> SolidColor(Color.White)
                MaskDrawMode.ERASE_BLACK -> SolidColor(Color.Black)
                null -> resolveBrush(fill, bounds, defs)
            }
            if (brush != null) {
                drawPath(
                    path = parsed.path,
                    brush = brush,
                    alpha = fillOpacity.coerceIn(0f, 1f),
                    style = Fill,
                    blendMode = blend,
                )
            }
        }

        if (stroke != null && stroke.paint !is SvgPaint.None && stroke.width > 0f && stroke.opacity > 0f) {
            val brush = when (maskMode) {
                MaskDrawMode.KEEP_WHITE -> SolidColor(Color.White)
                MaskDrawMode.ERASE_BLACK -> SolidColor(Color.Black)
                null -> resolveBrush(stroke.paint, bounds, defs)
            }
            if (brush != null) {
                val pathEffect = buildDashEffect(stroke, parsed)
                val strokePaint = Paint().apply {
                    isAntiAlias = true
                    style = PaintingStyle.Stroke
                    this.blendMode = blend
                    strokeWidth = stroke.width
                    strokeMiterLimit = stroke.miterLimit
                    strokeCap = stroke.cap
                    strokeJoin = stroke.join
                    this.pathEffect = pathEffect
                }
                brush.applyTo(size, strokePaint, stroke.opacity.coerceIn(0f, 1f))
                drawContext.canvas.drawPath(parsed.path, strokePaint)
            }
        }
    }

    private fun buildDashEffect(stroke: SvgStrokeStyle, parsed: ParsedSvgPath): PathEffect? {
        val raw = stroke.dashArray ?: return null
        if (raw.isEmpty()) return null
        val scale = if (stroke.pathLength != null && stroke.pathLength > 0f) {
            parsed.totalLength / stroke.pathLength
        } else {
            1f
        }
        val intervals = if (raw.size % 2 == 1) {
            FloatArray(raw.size * 2) { raw[it % raw.size] * scale }
        } else {
            FloatArray(raw.size) { raw[it] * scale }
        }
        return PathEffect.dashPathEffect(intervals, stroke.dashOffset * scale)
    }

    private fun resolveBrush(paint: SvgPaint, bounds: Rect, defs: SvgDefs): Brush? = when (paint) {
        SvgPaint.None -> null
        is SvgPaint.Solid -> SolidColor(paint.color)
        is SvgPaint.LinearGradientRef -> {
            val grad = defs.gradients[paint.id] ?: return null
            val start = if (grad.objectBoundingBox) {
                Offset(bounds.left + grad.x1 * bounds.width, bounds.top + grad.y1 * bounds.height)
            } else {
                Offset(grad.x1, grad.y1)
            }
            val end = if (grad.objectBoundingBox) {
                Offset(bounds.left + grad.x2 * bounds.width, bounds.top + grad.y2 * bounds.height)
            } else {
                Offset(grad.x2, grad.y2)
            }
            val colorStops = grad.stops.map { it.offset to it.color }.toTypedArray()
            Brush.linearGradient(colorStops = colorStops, start = start, end = end)
        }
    }
}
