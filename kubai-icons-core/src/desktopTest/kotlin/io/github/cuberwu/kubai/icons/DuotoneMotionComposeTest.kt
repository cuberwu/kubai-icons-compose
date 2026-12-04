package io.github.cuberwu.kubai.icons

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.cuberwu.kubai.icons.motion.DUOTONE_BACK_MS
import io.github.cuberwu.kubai.icons.motion.duotoneDurationMs
import io.github.cuberwu.kubai.icons.platform.LocalReducedMotionOverride
import io.github.cuberwu.kubai.icons.platform.readDesktopReducedMotion
import org.jetbrains.skia.EncodedImageFormat
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DuotoneMotionComposeTest {
    private val sampleIcon = KubaiIconData(
        name = "test-motion-box",
        style = KubaiIconStyle.DUOTONE,
        viewBox = KubaiViewBox.DUOTONE,
        tap = false,
        body = DuotoneBody(
            key = "square",
            layers = listOf(
                DuotoneLayer(n = "0", d = "M3 3H13V13H3Z", tone = DuotoneTone.LIGHT),
                DuotoneLayer(n = "1", d = "M5 8H11", tone = DuotoneTone.PRIMARY, sw = 1.5f),
                DuotoneLayer(n = "a0", d = "M8 5V11", tone = DuotoneTone.PRIMARY, sw = 1.5f),
            ),
            moves = mapOf(
                "0" to DuotoneMove(x = listOf(2f)),
                "1" to DuotoneMove(r = listOf(90f), ox = 8f, oy = 8f),
                "a0" to DuotoneMove(a = listOf(1f), w = listOf(1f), rest = DuotoneRestPose(a = 0f, w = 0f)),
            ),
        ),
    )

    private fun ImageComposeScene.renderPngAtMs(ms: Double): ByteArray {
        val image = render(nanoTime = (ms * 1_000_000.0).toLong())
        return (image.encodeToData(EncodedImageFormat.PNG) ?: error("PNG encode failed")).bytes
    }

    @Test
    fun composeSceneDrivesForwardHoldReturnAndReversal() {
        val hoverState = mutableStateOf(false)
        val dur = duotoneDurationMs(sampleIcon).toDouble() // 480ms

        val scene = ImageComposeScene(width = 96, height = 96, density = Density(1f)) {
            CompositionLocalProvider(LocalReducedMotionOverride provides false) {
                KubaiIcon(
                    icon = sampleIcon,
                    size = 96.dp,
                    color = Color(0xFF5393FF),
                    hover = hoverState.value,
                )
            }
        }
        try {
            val restPng = scene.renderPngAtMs(0.0)

            // Trigger hover -> launch effect, then anchor frame at t = 0ms
            hoverState.value = true
            scene.renderPngAtMs(0.0) // recompose & launch LaunchedEffect
            val fwd0Png = scene.renderPngAtMs(0.0) // anchor t0 = 0ms
            assertContentEquals(restPng, fwd0Png, "Frame at t=0 of forward should match rest")

            val fwd50Png = scene.renderPngAtMs(dur * 0.5)
            assertFalse(restPng.contentEquals(fwd50Png), "Mid-forward frame should differ from rest")

            val holdPng = scene.renderPngAtMs(dur)
            assertFalse(fwd50Png.contentEquals(holdPng), "Overshoot mid-forward should differ from settled hold")

            // Stays held at later timestamp while hover == true
            val holdLaterPng = scene.renderPngAtMs(dur + 500.0)
            assertContentEquals(holdPng, holdLaterPng, "Should remain at held pose while hover=true")

            // Trigger return at t = 1000ms
            hoverState.value = false
            scene.renderPngAtMs(1000.0) // recompose & launch return effect
            val ret0Png = scene.renderPngAtMs(1000.0) // anchor return t0 = 1000ms
            assertContentEquals(holdPng, ret0Png, "Return t=0 should match held pose")

            val ret50Png = scene.renderPngAtMs(1000.0 + DUOTONE_BACK_MS * 0.5)
            assertFalse(holdPng.contentEquals(ret50Png), "Return 50% should differ from hold")
            assertFalse(restPng.contentEquals(ret50Png), "Return 50% should differ from rest")

            val ret100Png = scene.renderPngAtMs(1000.0 + DUOTONE_BACK_MS)
            assertContentEquals(restPng, ret100Png, "Return 100% should settle exactly back at rest")

            // Mid-flight reversal: start forward at t = 2000ms, interrupt at 50% (t = 2240ms)
            hoverState.value = true
            scene.renderPngAtMs(2000.0)
            scene.renderPngAtMs(2000.0) // anchor forward t0 = 2000ms

            val tInt = 2000.0 + dur * 0.5
            val midFwdPng = scene.renderPngAtMs(tInt)
            assertContentEquals(fwd50Png, midFwdPng, "50% forward in reversal run should match forward run")

            hoverState.value = false
            scene.renderPngAtMs(tInt) // cancel forward, launch return
            val rev0Png = scene.renderPngAtMs(tInt) // anchor return t0 = tInt
            assertContentEquals(midFwdPng, rev0Png, "Reversal instant must have zero visual jump")

            val rev50Png = scene.renderPngAtMs(tInt + DUOTONE_BACK_MS * 0.5)
            assertFalse(rev0Png.contentEquals(rev50Png), "Mid-reversal return should animate toward rest")
            assertFalse(restPng.contentEquals(rev50Png), "Mid-reversal 50% should not yet be at rest")

            val rev100Png = scene.renderPngAtMs(tInt + DUOTONE_BACK_MS)
            assertContentEquals(restPng, rev100Png, "Mid-reversal return 100% should settle back at rest")
        } finally {
            scene.close()
        }
    }

    @Test
    fun defaultIconPlaybackFollowsDesktopMotionPreference() {
        val hover = mutableStateOf(false)
        val reduced = readDesktopReducedMotion()
        val scene = ImageComposeScene(width = 96, height = 96, density = Density(1f)) {
            KubaiIcon(icon = sampleIcon, size = 96.dp, hover = hover.value)
        }
        try {
            val rest = scene.renderPngAtMs(0.0)
            hover.value = true
            val firstHoverFrame = scene.renderPngAtMs(16.0)
            scene.renderPngAtMs(16.0)
            val held = scene.renderPngAtMs(1_000.0)
            assertFalse(rest.contentEquals(held))
            assertContentEquals(if (reduced) held else rest, firstHoverFrame)
        } finally {
            scene.close()
        }
    }

    @Test
    fun reducedMotionSnapsImmediatelyWithoutIntermediateFrames() {
        val hoverState = mutableStateOf(false)
        val scene = ImageComposeScene(width = 96, height = 96, density = Density(1f)) {
            CompositionLocalProvider(LocalReducedMotionOverride provides true) {
                KubaiIcon(
                    icon = sampleIcon,
                    size = 96.dp,
                    color = Color(0xFF5393FF),
                    hover = hoverState.value,
                )
            }
        }
        try {
            val restPng = scene.renderPngAtMs(0.0)

            // Reference instant held pose
            val holdRefScene = ImageComposeScene(width = 96, height = 96, density = Density(1f)) {
                CompositionLocalProvider(LocalReducedMotionOverride provides true) {
                    KubaiIcon(
                        icon = sampleIcon,
                        size = 96.dp,
                        color = Color(0xFF5393FF),
                        hover = true,
                    )
                }
            }
            val expectedHoldPng = try {
                holdRefScene.renderPngAtMs(0.0)
            } finally {
                holdRefScene.close()
            }
            assertTrue(!restPng.contentEquals(expectedHoldPng))

            hoverState.value = true
            val snappedPng = scene.renderPngAtMs(16.0)
            assertContentEquals(expectedHoldPng, snappedPng, "Reduced motion must snap immediately to target pose")

            hoverState.value = false
            val snappedRestPng = scene.renderPngAtMs(32.0)
            assertContentEquals(restPng, snappedRestPng, "Reduced motion must snap immediately back to rest")
        } finally {
            scene.close()
        }
    }
}
