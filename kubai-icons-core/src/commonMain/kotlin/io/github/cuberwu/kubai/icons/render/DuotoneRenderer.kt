package io.github.cuberwu.kubai.icons.render

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PaintingStyle
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import io.github.cuberwu.kubai.icons.DuotoneBody
import io.github.cuberwu.kubai.icons.DuotoneLayer
import io.github.cuberwu.kubai.icons.DuotoneTone
import io.github.cuberwu.kubai.icons.KubaiBadgeColor
import io.github.cuberwu.kubai.icons.KubaiIconData
import io.github.cuberwu.kubai.icons.color.KubaiColorEngine
import io.github.cuberwu.kubai.icons.svg.ParsedSvgPath
import io.github.cuberwu.kubai.icons.svg.SvgMatrix
import io.github.cuberwu.kubai.icons.svg.SvgPathParser
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.min

/**
 * Per-layer animated or rest pose for duotone icons (`duotone.js`).
 * Downstream `duotone-motion` provides time-varying poses through [DuotonePoseProvider].
 */
data class DuotoneLayerPose(
    val x: Float = 0f,
    val y: Float = 0f,
    val r: Float = 0f,
    val s: Float = 1f,
    val sx: Float = 1f,
    val sy: Float = 1f,
    val ox: Float = 8f,
    val oy: Float = 8f,
    val opacity: Float = 1f,
    /** Stroke draw fraction in `[0, 1]` when `w` is active; `null` draws full stroke without dash effect. */
    val strokeDraw: Float? = null,
) {
    val isZeroScale: Boolean
        get() = round3((s * sx).toDouble()) == 0f || round3((s * sy).toDouble()) == 0f

    fun toMatrix(): SvgMatrix {
        if (x == 0f && y == 0f && r == 0f && s == 1f && sx == 1f && sy == 1f) {
            return SvgMatrix.IDENTITY
        }
        val tx = round3((x + ox).toDouble())
        val ty = round3((y + oy).toDouble())
        val rot = round3(r.toDouble())
        val scaleX = round3((s * sx).toDouble())
        val scaleY = round3((s * sy).toDouble())
        return SvgMatrix.translate(tx, ty) *
            SvgMatrix.rotate(rot) *
            SvgMatrix.scale(scaleX, scaleY) *
            SvgMatrix.translate(-ox, -oy)
    }

    companion object {
        val IDENTITY = DuotoneLayerPose()
    }
}

/**
 * Supplies per-layer poses (`"all"` and each `layer.n`) when rendering a [DuotoneBody].
 */
fun interface DuotonePoseProvider {
    fun poseFor(layerKey: String): DuotoneLayerPose
}

/**
 * Computes exact rest poses from `body.moves[key].rest` matching upstream `duotone.js`.
 */
fun duotoneRestPoseProvider(body: DuotoneBody): DuotonePoseProvider = DuotonePoseProvider { key ->
    val move = body.moves[key]
    val rest = move?.rest ?: return@DuotonePoseProvider DuotoneLayerPose.IDENTITY
    DuotoneLayerPose(
        x = rest.x ?: 0f,
        y = rest.y ?: 0f,
        r = rest.r ?: 0f,
        s = rest.s ?: 1f,
        sx = rest.sx ?: 1f,
        sy = rest.sy ?: 1f,
        ox = move.ox,
        oy = move.oy,
        opacity = (rest.a ?: 1f).coerceIn(0f, 1f),
        strokeDraw = rest.w?.coerceIn(0f, 1f),
    )
}

/** Matches JS `+(v).toFixed(3)` (round half away from zero). */
private fun round3(v: Double): Float {
    val rounded = floor(abs(v) * 1000.0 + 0.5) / 1000.0
    return (if (v < 0.0) -rounded else rounded).toFloat()
}

private const val DUO_VIEWBOX_SIZE = 16.0
private const val FIT_SQUARE = 13.0 / 12.0
private val MASK_BOUNDS = Rect(-2f, -2f, 18f, 18f)
private val OPACITY_LAYER_BOUNDS = Rect(-16f, -16f, 32f, 32f)

/**
 * Pre-parsed paths for a [DuotoneBody] so animated frames do not re-parse SVG path strings.
 */
class ParsedDuotoneLayer(
    val path: ParsedSvgPath,
    val clipPath: ParsedSvgPath?,
    val cutPaths: List<ParsedSvgPath>,
    val part: String,
    val gapIndices: IntArray,
)

/**
 * Pre-parsed representation of all layers, clips, cuts, and gap-knockout relationships in a [DuotoneBody].
 */
class ParsedDuotoneBody(
    val layers: List<ParsedDuotoneLayer>,
)

/**
 * Faithfully renders a [DuotoneBody] on a Compose [DrawScope] matching upstream `packages/core/src/duotone.js`.
 */
object DuotoneRenderer {
    fun parse(body: DuotoneBody): ParsedDuotoneBody {
        val parts = body.layers.mapIndexed { idx, layer -> layer.part ?: "#$idx" }
        val parsedLayers = body.layers.mapIndexed { i, layer ->
            val layerPart = parts[i]
            val gaps = buildList {
                for (j in (i + 1) until body.layers.size) {
                    if (body.layers[j].gap != null && parts[j] != layerPart) {
                        add(j)
                    }
                }
            }.toIntArray()
            ParsedDuotoneLayer(
                path = SvgPathParser.parse(layer.d),
                clipPath = layer.clip?.let { SvgPathParser.parse(it) },
                cutPaths = layer.cut.map { SvgPathParser.parse(it.d) },
                part = layerPart,
                gapIndices = gaps,
            )
        }
        return ParsedDuotoneBody(parsedLayers)
    }

    fun DrawScope.drawDuotoneIcon(
        icon: KubaiIconData,
        body: DuotoneBody,
        color: Color,
        badgeColor: KubaiBadgeColor = KubaiBadgeColor.Default,
        poseProvider: DuotonePoseProvider = duotoneRestPoseProvider(body),
        parsedBody: ParsedDuotoneBody? = null,
    ) {
        drawDuotoneIcon(icon, body, color, badgeColor, poseProvider, parsedBody, light = null)
    }

    fun DrawScope.drawDuotoneIcon(
        icon: KubaiIconData,
        body: DuotoneBody,
        color: Color,
        badgeColor: KubaiBadgeColor = KubaiBadgeColor.Default,
        poseProvider: DuotonePoseProvider = duotoneRestPoseProvider(body),
        parsedBody: ParsedDuotoneBody? = null,
        light: Color?,
    ) {
        val k = if (body.key == "square") FIT_SQUARE else 1.0
        val lightColor = light ?: KubaiColorEngine.duotoneLightTone(color)
        val resolvedBadge = KubaiColorEngine.resolveBadgeColor(
            badgeColor = badgeColor,
            semanticTone = icon.tone,
            fallback = color,
        )

        val scale = min(size.width / DUO_VIEWBOX_SIZE.toFloat(), size.height / DUO_VIEWBOX_SIZE.toFloat())
        val dx = (size.width - DUO_VIEWBOX_SIZE.toFloat() * scale) / 2f
        val dy = (size.height - DUO_VIEWBOX_SIZE.toFloat() * scale) / 2f

        val parsed = parsedBody ?: parse(body)

        withTransform({
            translate(dx, dy)
            scale(scale, scale, pivot = androidx.compose.ui.geometry.Offset.Zero)
            if (k != 1.0) {
                val fitScale = round3(k)
                val fitMatrix = SvgMatrix.translate(8f, 8f) *
                    SvgMatrix.scale(fitScale, fitScale) *
                    SvgMatrix.translate(-8f, -8f)
                transform(fitMatrix.toComposeMatrix())
            }
        }) {
            val allPose = poseProvider.poseFor("all")
            if (allPose.opacity <= 0f || allPose.isZeroScale) return@withTransform

            val drawAllLayers: DrawScope.() -> Unit = {
                for (i in body.layers.indices) {
                    val layer = body.layers[i]
                    val parsedLayer = parsed.layers[i]
                    val gapIndices = parsedLayer.gapIndices

                    val drawSingleLayer: DrawScope.() -> Unit = {
                        drawDuotoneLayer(
                            layer = layer,
                            parsedLayer = parsedLayer,
                            pose = poseProvider.poseFor(layer.n),
                            k = k,
                            primaryColor = color,
                            lightColor = lightColor,
                            badgeColor = resolvedBadge,
                        )
                    }

                    if (gapIndices.isEmpty()) {
                        drawSingleLayer()
                    } else {
                        drawContext.canvas.saveLayer(MASK_BOUNDS, Paint())
                        try {
                            drawSingleLayer()
                            for (j in gapIndices) {
                                drawGapKnockout(
                                    gapLayer = body.layers[j],
                                    parsedGapPath = parsed.layers[j].path,
                                    gapPose = poseProvider.poseFor(body.layers[j].n),
                                    k = k,
                                )
                            }
                        } finally {
                            drawContext.canvas.restore()
                        }
                    }
                }
            }

            withLayerPose(allPose) {
                drawAllLayers()
            }
        }
    }

    private fun DrawScope.drawDuotoneLayer(
        layer: DuotoneLayer,
        parsedLayer: ParsedDuotoneLayer,
        pose: DuotoneLayerPose,
        k: Double,
        primaryColor: Color,
        lightColor: Color,
        badgeColor: Color,
    ) {
        if (pose.opacity <= 0f || pose.isZeroScale) return

        val ink = when {
            layer.tone == DuotoneTone.LIGHT -> lightColor
            layer.part == "badge" -> badgeColor
            else -> primaryColor
        }

        withLayerPose(pose) {
            val drawTrimmed: DrawScope.() -> Unit = {
                val drawShape: DrawScope.() -> Unit = {
                    drawDuotoneShape(
                        parsed = parsedLayer.path,
                        sw = layer.sw,
                        k = k,
                        color = ink,
                        strokeDraw = pose.strokeDraw,
                        extra = 0.0,
                    )
                }

                if (layer.cut.isNotEmpty()) {
                    drawContext.canvas.saveLayer(MASK_BOUNDS, Paint())
                    try {
                        drawShape()
                        for (cutIdx in layer.cut.indices) {
                            val cut = layer.cut[cutIdx]
                            val cutPath = parsedLayer.cutPaths[cutIdx]
                            drawDuotoneShape(
                                parsed = cutPath,
                                sw = cut.sw,
                                k = k,
                                color = Color.Black,
                                strokeDraw = null,
                                extra = 0.0,
                                blendMode = BlendMode.DstOut,
                            )
                        }
                    } finally {
                        drawContext.canvas.restore()
                    }
                } else {
                    drawShape()
                }
            }

            val clip = parsedLayer.clipPath
            if (clip != null) {
                clipPath(clip.path) {
                    drawTrimmed()
                }
            } else {
                drawTrimmed()
            }
        }
    }

    private fun DrawScope.drawGapKnockout(
        gapLayer: DuotoneLayer,
        parsedGapPath: ParsedSvgPath,
        gapPose: DuotoneLayerPose,
        k: Double,
    ) {
        val gap = gapLayer.gap ?: return
        if (gapPose.opacity <= 0f || gapPose.isZeroScale) return
        val extra = gap.toDouble() * 2.0

        val matrix = gapPose.toMatrix()
        val drawInner: DrawScope.() -> Unit = {
            val knockoutPaint = Paint().apply {
                alpha = gapPose.opacity.coerceIn(0f, 1f)
                blendMode = BlendMode.DstOut
            }
            drawContext.canvas.saveLayer(MASK_BOUNDS, knockoutPaint)
            try {
                drawDuotoneShape(
                    parsed = parsedGapPath,
                    sw = gapLayer.sw,
                    k = k,
                    color = Color.Black,
                    strokeDraw = gapPose.strokeDraw,
                    extra = extra,
                    blendMode = BlendMode.SrcOver,
                )
            } finally {
                drawContext.canvas.restore()
            }
        }

        if (!matrix.isIdentity) {
            withTransform({
                transform(matrix.toComposeMatrix())
            }) {
                drawInner()
            }
        } else {
            drawInner()
        }
    }

    private fun DrawScope.drawDuotoneShape(
        parsed: ParsedSvgPath,
        sw: Float?,
        k: Double,
        color: Color,
        strokeDraw: Float?,
        extra: Double,
        blendMode: BlendMode = BlendMode.SrcOver,
    ) {
        if (sw != null) {
            if (strokeDraw != null && strokeDraw < 0.01f) return
            val width = round3((sw.toDouble() + extra) / k)
            val pathEffect = if (strokeDraw != null) {
                val unitW = round3(strokeDraw.coerceIn(0f, 1f).toDouble())
                if (unitW < 1f) {
                    val totalLen = parsed.totalLength
                    if (totalLen > 0f) {
                        val drawn = unitW * totalLen
                        PathEffect.dashPathEffect(floatArrayOf(drawn, 2f * totalLen), 0f)
                    } else {
                        null
                    }
                } else {
                    null
                }
            } else {
                null
            }
            // Use explicit Paint so `strokeJoin = StrokeJoin.Round` is always forwarded to Skia/Android
            // (works around Compose Multiplatform SkiaBackedPaint default strokeJoin cache bug).
            val strokePaint = Paint().apply {
                isAntiAlias = true
                style = PaintingStyle.Stroke
                this.color = color
                this.blendMode = blendMode
                strokeWidth = width
                strokeCap = StrokeCap.Round
                strokeJoin = StrokeJoin.Round
                this.pathEffect = pathEffect
            }
            drawContext.canvas.drawPath(parsed.path, strokePaint)
        } else if (extra > 0.0) {
            val fillPaint = Paint().apply {
                isAntiAlias = true
                style = PaintingStyle.Fill
                this.color = color
                this.blendMode = blendMode
            }
            val strokePaint = Paint().apply {
                isAntiAlias = true
                style = PaintingStyle.Stroke
                this.color = color
                this.blendMode = blendMode
                strokeWidth = round3(extra / k)
                strokeCap = StrokeCap.Butt
                strokeJoin = StrokeJoin.Round
            }
            drawContext.canvas.drawPath(parsed.path, fillPaint)
            drawContext.canvas.drawPath(parsed.path, strokePaint)
        } else {
            val fillPaint = Paint().apply {
                isAntiAlias = true
                style = PaintingStyle.Fill
                this.color = color
                this.blendMode = blendMode
            }
            drawContext.canvas.drawPath(parsed.path, fillPaint)
        }
    }

    private inline fun DrawScope.withLayerPose(
        pose: DuotoneLayerPose,
        crossinline block: DrawScope.() -> Unit,
    ) {
        val matrix = pose.toMatrix()
        val drawWithOpacity: DrawScope.() -> Unit = {
            if (pose.opacity < 1f) {
                val paint = Paint().apply { alpha = pose.opacity.coerceIn(0f, 1f) }
                drawContext.canvas.saveLayer(OPACITY_LAYER_BOUNDS, paint)
                try {
                    block()
                } finally {
                    drawContext.canvas.restore()
                }
            } else {
                block()
            }
        }

        if (!matrix.isIdentity) {
            withTransform({
                transform(matrix.toComposeMatrix())
            }) {
                drawWithOpacity()
            }
        } else {
            drawWithOpacity()
        }
    }
}
