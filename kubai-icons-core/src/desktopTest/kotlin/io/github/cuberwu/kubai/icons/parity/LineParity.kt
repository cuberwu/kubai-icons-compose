package io.github.cuberwu.kubai.icons.parity

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.LocalSystemTheme
import androidx.compose.ui.SystemTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.cuberwu.kubai.icons.KubaiBadgeColor
import io.github.cuberwu.kubai.icons.KubaiIcon
import io.github.cuberwu.kubai.icons.KubaiIconData
import io.github.cuberwu.kubai.icons.KubaiIconStyle
import io.github.cuberwu.kubai.icons.KubaiVariant
import io.github.cuberwu.kubai.icons.KubaiViewBox
import io.github.cuberwu.kubai.icons.LineBody
import io.github.cuberwu.kubai.icons.LineFx
import io.github.cuberwu.kubai.icons.LineFxType
import io.github.cuberwu.kubai.icons.LineLayer
import io.github.cuberwu.kubai.icons.LineSnapshot
import io.github.cuberwu.kubai.icons.LineWeights
import io.github.cuberwu.kubai.icons.motion.LineMotionController
import io.github.cuberwu.kubai.icons.motion.LineMotionEngine
import io.github.cuberwu.kubai.icons.motion.LinePoseProvider
import io.github.cuberwu.kubai.icons.platform.LocalReducedMotionOverride
import io.github.cuberwu.kubai.icons.render.LineRenderer.drawLineIcon
import org.jetbrains.skia.EncodedImageFormat
import java.io.BufferedOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.URLClassLoader
import kotlin.system.exitProcess
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFalse

/**
 * High-throughput Compose Desktop offscreen parity renderer for line icons (A10, A11, R14).
 *
 * Reuses a single [ImageComposeScene] per size bucket to render tens of thousands of
 * static (`KubaiIcon`) and timed motion (`LineMotionEngine` / `LineMotionController`) frames
 * cleanly into a single compact binary PNG pack file.
 *
 * Request format (UTF-8 TSV, one scene per line):
 *   sceneId \t mode(static|motion|ctl) \t ktClassName \t getterName \t sizePx \t colorHex \t variant \t strokeWidth \t badgeColor \t timeMs \t hoverOffMs
 */
object LineParityRenderer {
    private data class RenderRequest(
        val icon: KubaiIconData,
        val sizePx: Int,
        val color: Color,
        val variant: KubaiVariant?,
        val strokeWidth: Float,
        val badgeColor: KubaiBadgeColor,
        val poseProvider: LinePoseProvider?,
    )

    @JvmStatic
    fun main(args: Array<String>) {
        val requestPath = System.getProperty("kubai.parity.request")
            ?: error("Missing -Dkubai.parity.request")
        val outPackPath = System.getProperty("kubai.parity.outPack")
            ?: error("Missing -Dkubai.parity.outPack")
        val iconClasspath = System.getProperty("kubai.parity.iconClasspath")
            ?: error("Missing -Dkubai.parity.iconClasspath")

        val requestFile = File(requestPath)
        val outPackFile = File(outPackPath).apply { parentFile?.mkdirs() }
        val urls = iconClasspath
            .split(File.pathSeparator)
            .filter { it.isNotBlank() }
            .map { File(it).toURI().toURL() }
            .toTypedArray()

        val loader = URLClassLoader(urls, KubaiIconData::class.java.classLoader)
        val iconCache = HashMap<String, KubaiIconData>(2048)

        fun loadIcon(ktClassName: String, getterName: String): KubaiIconData {
            val cacheKey = "$ktClassName#$getterName"
            return iconCache.getOrPut(cacheKey) {
                val clazz = loader.loadClass(ktClassName)
                val getter = clazz.getMethod(getterName)
                getter.invoke(null) as KubaiIconData
            }
        }

        val lines = requestFile.readLines(Charsets.UTF_8)
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }

        var activeSize = -1
        var activeRequest by mutableStateOf<RenderRequest?>(null)
        var scene: ImageComposeScene? = null

        @OptIn(InternalComposeUiApi::class)
        fun ensureScene(sizePx: Int): ImageComposeScene {
            val existing = scene
            if (existing != null && activeSize == sizePx) return existing
            existing?.close()
            activeSize = sizePx
            val created = ImageComposeScene(
                width = sizePx,
                height = sizePx,
                density = Density(1f),
            ) {
                val req = activeRequest ?: return@ImageComposeScene
                val customPose = req.poseProvider
                CompositionLocalProvider(LocalSystemTheme provides SystemTheme.Light) {
                    if (customPose == null) {
                        KubaiIcon(
                            icon = req.icon,
                            size = req.sizePx.dp,
                            color = req.color,
                            variant = req.variant,
                            strokeWidth = req.strokeWidth,
                            badgeColor = req.badgeColor,
                            hover = false,
                            active = false,
                        )
                    } else {
                        val body = req.icon.body as LineBody
                        Canvas(modifier = androidx.compose.ui.Modifier.size(req.sizePx.dp)) {
                            drawLineIcon(
                                icon = req.icon,
                                body = body,
                                color = req.color,
                                variant = req.variant,
                                strokeWidth = req.strokeWidth,
                                badgeColor = req.badgeColor,
                                poseProvider = customPose,
                            )
                        }
                    }
                }
            }
            scene = created
            return created
        }

        var count = 0
        try {
            DataOutputStream(BufferedOutputStream(FileOutputStream(outPackFile), 1 shl 20)).use { out ->
                for (line in lines) {
                    val cols = line.split('\t')
                    require(cols.size >= 11) { "Malformed line parity request line: $line" }
                    val sceneId = cols[0].toInt()
                    val mode = cols[1]
                    val ktClassName = cols[2]
                    val getterName = cols[3]
                    val sizePx = cols[4].toInt()
                    val color = parseHexColor(cols[5])
                    val variant = parseVariant(cols[6])
                    val strokeWidth = cols[7].toFloatOrNull() ?: 2f
                    val badgeColor = parseBadgeColor(cols[8])
                    val timeMs = cols[9].toDouble()
                    val hoverOffMs = cols[10].toDouble()

                    val icon = loadIcon(ktClassName, getterName)
                    val body = icon.body as LineBody

                    val poseProvider: LinePoseProvider? = when (mode) {
                        "static" -> null
                        "motion" -> {
                            val plan = LineMotionEngine.buildPlan(body, variant, strokeWidth)
                            if (timeMs < 0.0) plan.restPoseProvider() else plan.evaluateAtElapsedMs(timeMs)
                        }

                        "ctl" -> {
                            val plan = LineMotionEngine.buildPlan(body, variant, strokeWidth)
                            val ctl = LineMotionController(plan, reducedMotion = false)
                            ctl.setHover(true, nowMs = 0.0)
                            if (hoverOffMs >= 0.0) {
                                // Advance to hoverOffMs first so anchor & cycle state are live, then flip hover off.
                                ctl.sampleAt(hoverOffMs)
                                ctl.setHover(false, nowMs = hoverOffMs)
                            }
                            ctl.sampleAt(timeMs.coerceAtLeast(0.0))
                        }

                        else -> error("Unknown line parity mode: '$mode'")
                    }

                    val targetScene = ensureScene(sizePx)
                    activeRequest = RenderRequest(
                        icon = icon,
                        sizePx = sizePx,
                        color = color,
                        variant = variant,
                        strokeWidth = strokeWidth,
                        badgeColor = badgeColor,
                        poseProvider = poseProvider,
                    )
                    val image = targetScene.render(nanoTime = 0L)
                    val encoded = image.encodeToData(EncodedImageFormat.PNG)
                        ?: error("Failed to encode Skia Image to PNG for '${icon.name}' (sceneId=$sceneId)")
                    val bytes = encoded.bytes

                    out.writeInt(sceneId)
                    out.writeInt(bytes.size)
                    out.write(bytes)
                    count++
                }
            }
        } catch (t: Throwable) {
            t.printStackTrace()
            exitProcess(1)
        } finally {
            scene?.close()
            loader.close()
        }
        println("Rendered $count line parity PNGs into ${outPackFile.absolutePath}")
    }

    private fun parseHexColor(hex: String): Color {
        val clean = hex.trim().removePrefix("#")
        val argb = when (clean.length) {
            6 -> 0xFF000000L or clean.toLong(16)
            8 -> clean.toLong(16)
            else -> throw IllegalArgumentException("Invalid color hex: '$hex'")
        }
        return Color(argb)
    }

    private fun parseVariant(raw: String): KubaiVariant? = when (raw.trim().lowercase()) {
        "", "null", "default" -> null
        "outline" -> KubaiVariant.OUTLINE
        "line-duo", "line_duo" -> KubaiVariant.LINE_DUO
        "fill" -> KubaiVariant.FILL
        "solid-tint", "solid_tint" -> KubaiVariant.SOLID_TINT
        else -> throw IllegalArgumentException("Unknown line variant: '$raw'")
    }

    private fun parseBadgeColor(raw: String): KubaiBadgeColor = when (val trimmed = raw.trim()) {
        "", "null", "default" -> KubaiBadgeColor.Default
        "semantic" -> KubaiBadgeColor.Semantic
        else -> KubaiBadgeColor.Custom(parseHexColor(trimmed))
    }
}

/**
 * End-to-end Compose Desktop `KubaiIcon` runtime animation verification for line icons (A11, R11, R13).
 */
class LineComposeRuntimeTest {
    private fun makeSnap(): LineSnapshot = LineSnapshot(
        o = listOf(
            LineLayer(key = "a", d = "M4 8L20 8", part = "#0"),
            LineLayer(key = "b", d = "M4 16L20 16", part = "#1"),
        ),
        f = listOf(
            LineLayer(key = "a", d = "M4 8L20 8", part = "#0"),
            LineLayer(key = "b", d = "M4 16L20 16", part = "#1"),
        ),
    )

    private fun ImageComposeScene.renderPngBytes(timeMs: Long): ByteArray =
        render(nanoTime = timeMs * 1_000_000L)
            .encodeToData(EncodedImageFormat.PNG)!!
            .bytes

    @Test
    fun kubaiIconPlaysNonLoopingLineMotionAndReturnsToExactRest() {
        val snap = makeSnap()
        val icon = KubaiIconData(
            name = "test-shake",
            style = KubaiIconStyle.LINE,
            viewBox = KubaiViewBox.LINE,
            body = LineBody(
                w = LineWeights(snap, snap, snap),
                fx = listOf(LineFx(t = LineFxType.SHAKE, on = listOf(listOf("a")), x = listOf(2f), ms = 520f)),
            ),
        )

        var hovered by mutableStateOf(false)
        val scene = ImageComposeScene(width = 96, height = 96, density = Density(1f)) {
            CompositionLocalProvider(LocalReducedMotionOverride provides false) {
                KubaiIcon(
                    icon = icon,
                    size = 96.dp,
                    color = Color(0xFF5393FF),
                    variant = KubaiVariant.OUTLINE,
                    hover = hovered,
                )
            }
        }

        try {
            val restBytes = scene.renderPngBytes(0L)

            // Trigger hover false -> true
            hovered = true
            scene.renderPngBytes(10L) // commits hover=true & wakes frame loop
            scene.renderPngBytes(10L) // delivers anchor frame t=10ms
            val midBytes = scene.renderPngBytes(120L) // 110ms elapsed -> actively shaking
            assertFalse(restBytes.contentEquals(midBytes), "Expected non-looping line icon to animate while playing")

            // Flip hover false mid-play: must keep playing until 520ms, then stop at exact rest
            hovered = false
            val stillMoving = scene.renderPngBytes(220L) // 210ms elapsed
            assertFalse(restBytes.contentEquals(stillMoving), "Expected non-looping line icon to keep playing after hover=false")

            // After 520ms elapsed (10 + 520 = 530ms), returns to exact static rest frame
            scene.renderPngBytes(560L)
            val afterDone = scene.renderPngBytes(580L)
            assertContentEquals(restBytes, afterDone, "Expected line icon to return to exact static rest after completion")
        } finally {
            scene.close()
        }
    }

    @Test
    fun kubaiIconLoopsVariableEffectWhileHoveredAndStopsAfterCurrentCycleWhenHoverFalse() {
        val snap = makeSnap()
        val icon = KubaiIconData(
            name = "test-var",
            style = KubaiIconStyle.LINE,
            viewBox = KubaiViewBox.LINE,
            body = LineBody(
                w = LineWeights(snap, snap, snap),
                fx = listOf(
                    LineFx(
                        t = LineFxType.VARIABLE,
                        on = listOf(listOf("a"), listOf("b")),
                        mode = "cumulative",
                        step = 160f,
                    ),
                ),
            ),
        ) // period = 120 + 2*160 + 460 = 900ms

        var hovered by mutableStateOf(false)
        val scene = ImageComposeScene(width = 96, height = 96, density = Density(1f)) {
            CompositionLocalProvider(LocalReducedMotionOverride provides false) {
                KubaiIcon(
                    icon = icon,
                    size = 96.dp,
                    color = Color(0xFF5393FF),
                    variant = KubaiVariant.OUTLINE,
                    hover = hovered,
                )
            }
        }

        try {
            val restBytes = scene.renderPngBytes(0L)

            // Start hovering
            hovered = true
            scene.renderPngBytes(100L) // commits hover=true & wakes frame loop
            scene.renderPngBytes(100L) // delivers anchor frame t=100ms
            val cycle1Mid = scene.renderPngBytes(300L) // elapsed 200ms -> b is dimmed
            assertFalse(restBytes.contentEquals(cycle1Mid), "Expected looping icon to animate in cycle 1")

            // Still hovering in cycle 2 (elapsed 1100ms = 900 + 200ms)
            val cycle2Mid = scene.renderPngBytes(1200L)
            assertContentEquals(cycle1Mid, cycle2Mid, "Expected cycle 2 at +200ms to match cycle 1 at +200ms")

            // Turn hover off mid-cycle-2 at t = 1200ms (elapsed 1100ms -> cycle 2 ends at elapsed 1800ms -> t = 1900ms)
            hovered = false
            val afterOffStillInCycle2 = scene.renderPngBytes(1300L) // elapsed 1200ms (cycle2 + 300ms)
            assertFalse(restBytes.contentEquals(afterOffStillInCycle2), "Expected looping icon to finish current cycle after hover=false")

            // Past end of cycle 2 (t = 1950ms, elapsed 1850ms >= 1800ms) -> stops at exact rest!
            scene.renderPngBytes(1950L)
            val afterCycle2End = scene.renderPngBytes(2000L)
            assertContentEquals(restBytes, afterCycle2End, "Expected looping icon to stop at exact static rest after finishing current cycle")
        } finally {
            scene.close()
        }
    }

    @Test
    fun kubaiIconRespectsReducedMotionForLineIcons() {
        val snap = makeSnap()
        val icon = KubaiIconData(
            name = "test-reduced",
            style = KubaiIconStyle.LINE,
            viewBox = KubaiViewBox.LINE,
            body = LineBody(
                w = LineWeights(snap, snap, snap),
                fx = listOf(LineFx(t = LineFxType.BOUNCE, on = listOf(listOf("a")))),
            ),
        )

        var hovered by mutableStateOf(false)
        val scene = ImageComposeScene(width = 96, height = 96, density = Density(1f)) {
            CompositionLocalProvider(LocalReducedMotionOverride provides true) {
                KubaiIcon(
                    icon = icon,
                    size = 96.dp,
                    color = Color(0xFF5393FF),
                    variant = KubaiVariant.OUTLINE,
                    hover = hovered,
                )
            }
        }

        try {
            val restBytes = scene.renderPngBytes(0L)
            hovered = true
            scene.renderPngBytes(10L)
            val duringHover = scene.renderPngBytes(200L)
            assertContentEquals(restBytes, duringHover, "Expected line icon not to play under reduced motion")
        } finally {
            scene.close()
        }
    }
}
