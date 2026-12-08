package io.github.cuberwu.kubai.icons

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.LocalSystemTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.SystemTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.cuberwu.kubai.icons.motion.DUOTONE_BACK_MS
import io.github.cuberwu.kubai.icons.motion.LAYERED_DURATION_MS
import io.github.cuberwu.kubai.icons.motion.LAYERED_EASE
import io.github.cuberwu.kubai.icons.motion.PLAY_HOLD_DURATION_MS
import io.github.cuberwu.kubai.icons.motion.duotoneDurationMs
import io.github.cuberwu.kubai.icons.platform.LocalReducedMotionOverride
import org.jetbrains.skia.EncodedImageFormat
import javax.imageio.ImageIO
import kotlin.math.roundToLong
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Full Compose `ImageComposeScene` controllable-clock & semantics test suite covering
 * A16, A17, A18, A19, A20, A21, and A26 across all three styles (layered, duotone, line).
 */
class KubaiIconComponentComposeTest {
    private fun ImageComposeScene.renderPngAtMs(ms: Double): ByteArray {
        val image = render(nanoTime = (ms * 1_000_000.0).roundToLong())
        return try {
            (image.encodeToData(EncodedImageFormat.PNG) ?: error("PNG encode failed")).bytes
        } finally {
            image.close()
        }
    }

    private fun collectSemanticsNodes(root: SemanticsNode): List<SemanticsNode> {
        val out = ArrayList<SemanticsNode>()
        fun walk(node: SemanticsNode) {
            out.add(node)
            for (child in node.children) walk(child)
        }
        walk(root)
        return out
    }

    private fun buildLayeredSlidingIcon(): KubaiIconData {
        val steps = 32
        val times = FloatArray(steps + 1) { it.toFloat() / steps }
        val fwdVals = FloatArray((steps + 1) * 2)
        val backVals = FloatArray((steps + 1) * 2)
        for (i in 0..steps) {
            val e = LAYERED_EASE.transform(times[i].toDouble()).toFloat()
            fwdVals[i * 2] = 8f * e
            fwdVals[i * 2 + 1] = 0f
            backVals[i * 2] = 8f * (1f - e)
            backVals[i * 2 + 1] = 0f
        }
        return KubaiIconData(
            name = "test-layered-slide",
            style = KubaiIconStyle.LAYERED,
            viewBox = KubaiViewBox.LAYERED,
            tap = false,
            body = LayeredBody(
                nodes = listOf(
                    LayeredNode.Rect(
                        x = 4f,
                        y = 4f,
                        width = 12f,
                        height = 12f,
                        fill = LayeredColor.Role(LayeredColorRole.LO_TOP),
                        stroke = LayeredColor.Role(LayeredColorRole.EDGE_PRIMARY),
                        strokeWidth = 1.5f,
                        animId = 0,
                        transformSkeleton = "T",
                        transformValues = floatArrayOf(0f, 0f),
                    ),
                ),
                skeletons = listOf("T"),
                channels = listOf(LayeredChannel(intArrayOf(0), LayeredAttr.TRANSFORM)),
                tracks = listOf(
                    LayeredTrack(
                        fromPose = 0,
                        toPose = 1,
                        times = times,
                        channels = listOf(LayeredChannelTrack(channelIndex = 0, skeletonId = 0, values = fwdVals)),
                    ),
                    LayeredTrack(
                        fromPose = 1,
                        toPose = 0,
                        times = times,
                        channels = listOf(LayeredChannelTrack(channelIndex = 0, skeletonId = 0, values = backVals)),
                    ),
                ),
            ),
        )
    }

    private fun buildLayeredTapIcon(): KubaiIconData {
        // 4 distinct poses for (hover, active):
        //   0 = (F,F): tx=0,  starOpacity=0
        //   1 = (T,F): tx=0,  ty=4, starOpacity=0
        //   2 = (F,T): tx=0,  ty=2, starOpacity=1
        //   3 = (T,T): tx=0,  ty=6, starOpacity=1
        val poseCoords = arrayOf(
            floatArrayOf(0f, 0f, 0f), // pose 0: ty=0, op=0
            floatArrayOf(0f, 4f, 0f), // pose 1: ty=4, op=0
            floatArrayOf(0f, 2f, 1f), // pose 2: ty=2, op=1
            floatArrayOf(0f, 6f, 1f), // pose 3: ty=6, op=1
        )
        val steps = 16
        val times = FloatArray(steps + 1) { it.toFloat() / steps }
        val tracks = ArrayList<LayeredTrack>(12)
        for (from in 0..3) {
            for (to in 0..3) {
                if (from == to) continue
                val tVals = FloatArray((steps + 1) * 2)
                val oVals = FloatArray(steps + 1)
                for (i in 0..steps) {
                    val e = LAYERED_EASE.transform(times[i].toDouble()).toFloat()
                    tVals[i * 2] = 0f
                    tVals[i * 2 + 1] = poseCoords[from][1] + (poseCoords[to][1] - poseCoords[from][1]) * e
                    oVals[i] = poseCoords[from][2] + (poseCoords[to][2] - poseCoords[from][2]) * e
                }
                tracks.add(
                    LayeredTrack(
                        fromPose = from,
                        toPose = to,
                        times = times,
                        channels = listOf(
                            LayeredChannelTrack(channelIndex = 0, skeletonId = 0, values = tVals),
                            LayeredChannelTrack(channelIndex = 1, skeletonId = 1, values = oVals),
                        ),
                    ),
                )
            }
        }
        return KubaiIconData(
            name = "test-bookmark",
            style = KubaiIconStyle.LAYERED,
            viewBox = KubaiViewBox.LAYERED,
            tap = true,
            body = LayeredBody(
                nodes = listOf(
                    LayeredNode.Rect(
                        x = 6f,
                        y = 2f,
                        width = 18f,
                        height = 20f,
                        fill = LayeredColor.Role(LayeredColorRole.LO_TOP),
                    ),
                    LayeredNode.Rect(
                        x = 10f,
                        y = 2f,
                        width = 8f,
                        height = 10f,
                        fill = LayeredColor.PureWhite,
                        animId = 0,
                        transformSkeleton = "T",
                        transformValues = floatArrayOf(0f, 0f),
                    ),
                    LayeredNode.Circle(
                        cx = 14f,
                        cy = 7f,
                        r = 3f,
                        fill = LayeredColor.Role(LayeredColorRole.DEEP),
                        opacity = 0f,
                        animId = 1,
                    ),
                ),
                skeletons = listOf("T", ""),
                channels = listOf(
                    LayeredChannel(intArrayOf(0), LayeredAttr.TRANSFORM),
                    LayeredChannel(intArrayOf(1), LayeredAttr.OPACITY),
                ),
                tracks = tracks,
            ),
        )
    }

    private fun buildDuotoneIcon(keyframes: List<Float>, customMs: Int? = null): KubaiIconData = KubaiIconData(
        name = "test-duo",
        style = KubaiIconStyle.DUOTONE,
        viewBox = KubaiViewBox.DUOTONE,
        tap = false,
        body = DuotoneBody(
            key = "square",
            layers = listOf(
                DuotoneLayer(n = "0", d = "M3 3H11V11H3Z", tone = DuotoneTone.LIGHT),
                DuotoneLayer(n = "1", d = "M5 8H11", tone = DuotoneTone.PRIMARY, sw = 1.5f),
            ),
            moves = mapOf(
                "0" to DuotoneMove(x = keyframes),
            ),
            ms = customMs,
        ),
    )

    private fun buildLineIcon(fx: List<LineFx>, tone: Long? = null, includeBadge: Boolean = false): KubaiIconData {
        val baseLayers = buildList {
            add(LineLayer(key = "a", d = "M4 12L18 12", part = "#0"))
            add(LineLayer(key = "b", d = "M11 5L11 19", part = "#1", lit = true))
            if (includeBadge) {
                add(LineLayer(key = "badge", d = "M17 14L17 20M14 17L20 17", part = "badge"))
            }
        }
        val snap = LineSnapshot(o = baseLayers, f = baseLayers)
        return KubaiIconData(
            name = "test-line",
            style = KubaiIconStyle.LINE,
            viewBox = KubaiViewBox.LINE,
            tap = false,
            tone = tone,
            body = LineBody(w = LineWeights(snap, snap, snap), fx = fx),
        )
    }

    // ---------- A16: Defaults (24dp, LocalContentColor) & Accessibility Semantics ----------

    @Test
    fun a16DefaultSizeIs24dpAndDefaultColorFollowsLocalContentColor() {
        val icon = buildDuotoneIcon(listOf(2f))
        var measuredAt1x = IntSize.Zero
        var measuredAt3x = IntSize.Zero

        val scene1x = ImageComposeScene(width = 100, height = 100, density = Density(1f)) {
            Box {
                KubaiIcon(
                    icon = icon,
                    modifier = Modifier.onGloballyPositioned { measuredAt1x = it.size },
                )
            }
        }
        try {
            scene1x.renderPngAtMs(0.0)
            assertEquals(IntSize(24, 24), measuredAt1x, "Default KubaiIcon size must be 24.dp (24px @ 1x)")
        } finally {
            scene1x.close()
        }

        val scene3x = ImageComposeScene(width = 120, height = 120, density = Density(3f)) {
            Box {
                KubaiIcon(
                    icon = icon,
                    modifier = Modifier.onGloballyPositioned { measuredAt3x = it.size },
                )
            }
        }
        try {
            scene3x.renderPngAtMs(0.0)
            assertEquals(IntSize(72, 72), measuredAt3x, "Default KubaiIcon size must be 24.dp (72px @ 3x)")
        } finally {
            scene3x.close()
        }

        // Default color follows LocalContentColor.current
        val red = Color(0xFFDC2626)
        val green = Color(0xFF16A34A)
        fun renderWithLocalColor(c: Color): ByteArray {
            val s = ImageComposeScene(width = 48, height = 48, density = Density(1f)) {
                CompositionLocalProvider(LocalContentColor provides c) {
                    KubaiIcon(icon = icon, size = 48.dp)
                }
            }
            return try {
                s.renderPngAtMs(0.0)
            } finally {
                s.close()
            }
        }
        fun renderWithExplicitColor(c: Color): ByteArray {
            val s = ImageComposeScene(width = 48, height = 48, density = Density(1f)) {
                KubaiIcon(icon = icon, size = 48.dp, color = c)
            }
            return try {
                s.renderPngAtMs(0.0)
            } finally {
                s.close()
            }
        }

        val localRed = renderWithLocalColor(red)
        val explicitRed = renderWithExplicitColor(red)
        val localGreen = renderWithLocalColor(green)
        val explicitGreen = renderWithExplicitColor(green)

        assertContentEquals(explicitRed, localRed, "Default color must match LocalContentColor (red)")
        assertContentEquals(explicitGreen, localGreen, "Default color must match LocalContentColor (green)")
        assertFalse(localRed.contentEquals(localGreen), "Changing LocalContentColor must change rendered icon color")
    }

    @Test
    fun a16ContentDescriptionExposedWhenProvidedAndHiddenFromScreenReadersWhenNull() {
        val icon = buildDuotoneIcon(listOf(2f))

        // 1. With contentDescription -> readable by screen readers with Role.Image
        val withDescScene = ImageComposeScene(width = 64, height = 64, density = Density(1f)) {
            KubaiIcon(icon = icon, contentDescription = "Notifications")
        }
        try {
            withDescScene.renderPngAtMs(0.0)
            val allNodes = withDescScene.semanticsOwners.flatMap { collectSemanticsNodes(it.rootSemanticsNode) }
            val match = allNodes.firstOrNull {
                it.config.getOrNull(SemanticsProperties.ContentDescription) == listOf("Notifications")
            }
            assertNotNull(match, "Expected semantics node exposing contentDescription='Notifications'")
            assertEquals(Role.Image, match.config.getOrNull(SemanticsProperties.Role))
            assertNull(match.config.getOrNull(SemanticsProperties.HideFromAccessibility))
        } finally {
            withDescScene.close()
        }

        // 2. Without contentDescription -> hidden from screen readers (no ContentDescription, HideFromAccessibility set)
        val noDescScene = ImageComposeScene(width = 64, height = 64, density = Density(1f)) {
            KubaiIcon(icon = icon, contentDescription = null)
        }
        try {
            noDescScene.renderPngAtMs(0.0)
            val unmergedNodes = noDescScene.semanticsOwners.flatMap { collectSemanticsNodes(it.unmergedRootSemanticsNode) }
            val hiddenNode = unmergedNodes.firstOrNull {
                it.config.getOrNull(SemanticsProperties.HideFromAccessibility) != null
            }
            assertNotNull(hiddenNode, "Expected decorative KubaiIcon to be marked HideFromAccessibility")
            assertTrue(
                unmergedNodes.all { it.config.getOrNull(SemanticsProperties.ContentDescription) == null },
                "Decorative KubaiIcon must not expose any ContentDescription",
            )
        } finally {
            noDescScene.close()
        }

        // 3. Decorative icon inside a merged parent container MUST NOT hide parent Text("Open")
        val insideContainerScene = ImageComposeScene(width = 160, height = 64, density = Density(1f)) {
            Row(modifier = Modifier.semantics(mergeDescendants = true) {}) {
                KubaiIcon(icon = icon, contentDescription = null)
                Text("Open")
            }
        }
        try {
            insideContainerScene.renderPngAtMs(0.0)
            val mergedNodes = insideContainerScene.semanticsOwners.flatMap { collectSemanticsNodes(it.rootSemanticsNode) }
            val container = mergedNodes.firstOrNull { node ->
                node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == "Open" } == true
            }
            assertNotNull(container, "Parent container with Text('Open') must remain visible in merged semantics")
            assertNull(
                container.config.getOrNull(SemanticsProperties.HideFromAccessibility),
                "Decorative child KubaiIcon must not hide its merged parent container",
            )
        } finally {
            insideContainerScene.close()
        }
    }

    // ---------- A17: Controlled hover static / forward / hold / return ----------

    @Test
    fun a17HoverFalseStaysStaticAndFalseTrueFalseAnimatesForwardHoldReturn() {
        val layered = buildLayeredSlidingIcon()
        var hovered by mutableStateOf(false)

        val scene = ImageComposeScene(width = 64, height = 64, density = Density(1f)) {
            CompositionLocalProvider(LocalReducedMotionOverride provides false) {
                KubaiIcon(icon = layered, size = 64.dp, color = Color(0xFF5393FF), hover = hovered)
            }
        }
        try {
            // Fixed hover = false stays static across arbitrary timestamps
            val rest0 = scene.renderPngAtMs(0.0)
            assertContentEquals(rest0, scene.renderPngAtMs(200.0))
            assertContentEquals(rest0, scene.renderPngAtMs(1000.0))

            // false -> true: plays forward (460ms) and holds at triggered pose
            hovered = true
            scene.renderPngAtMs(1000.0) // launch effect
            scene.renderPngAtMs(1000.0) // anchor t0 = 1000ms
            val midFwd = scene.renderPngAtMs(1230.0)
            assertFalse(rest0.contentEquals(midFwd), "Expected forward animation frame at +230ms")
            val held = scene.renderPngAtMs(1460.0)
            assertFalse(midFwd.contentEquals(held), "Expected settled triggered pose at +460ms")
            assertContentEquals(held, scene.renderPngAtMs(2500.0), "Must hold triggered pose while hover=true")

            // true -> false: plays return (460ms) back to rest
            hovered = false
            scene.renderPngAtMs(2500.0) // launch return
            scene.renderPngAtMs(2500.0) // anchor return t0 = 2500ms
            val midRet = scene.renderPngAtMs(2730.0)
            assertFalse(held.contentEquals(midRet))
            assertFalse(rest0.contentEquals(midRet))
            val retEnd = scene.renderPngAtMs(2960.0)
            assertContentEquals(rest0, retEnd, "Must return to exact static rest after 460ms")
        } finally {
            scene.close()
        }
    }

    // ---------- A18: Bookmark tap icon 4-state (active x hover) Compose verification ----------

    @Test
    fun a18TapIconTransitionsCleanlyAcrossAllFourActiveHoverCombinations() {
        val tapIcon = buildLayeredTapIcon()

        fun renderStatic(h: Boolean, a: Boolean): ByteArray {
            val s = ImageComposeScene(width = 64, height = 64, density = Density(1f)) {
                CompositionLocalProvider(LocalReducedMotionOverride provides false) {
                    KubaiIcon(icon = tapIcon, size = 64.dp, color = Color(0xFF5393FF), hover = h, active = a)
                }
            }
            return try {
                s.renderPngAtMs(0.0)
            } finally {
                s.close()
            }
        }

        val sFF = renderStatic(false, false)
        val sTF = renderStatic(true, false)
        val sFT = renderStatic(false, true)
        val sTT = renderStatic(true, true)

        // All 4 poses must be visually distinct
        assertFalse(sFF.contentEquals(sTF))
        assertFalse(sFF.contentEquals(sFT))
        assertFalse(sFF.contentEquals(sTT))
        assertFalse(sTF.contentEquals(sFT))
        assertFalse(sTF.contentEquals(sTT))
        assertFalse(sFT.contentEquals(sTT))

        // Drive transitions between all 4 combinations in a single live KubaiIcon scene
        var hovered by mutableStateOf(false)
        var active by mutableStateOf(false)
        val scene = ImageComposeScene(width = 64, height = 64, density = Density(1f)) {
            CompositionLocalProvider(LocalReducedMotionOverride provides false) {
                KubaiIcon(icon = tapIcon, size = 64.dp, color = Color(0xFF5393FF), hover = hovered, active = active)
            }
        }
        try {
            var clock = 0.0
            assertContentEquals(sFF, scene.renderPngAtMs(clock))

            val sequence = listOf(
                Triple(true, false, sTF),   // (F,F) -> (T,F)
                Triple(true, true, sTT),    // (T,F) -> (T,T)
                Triple(false, true, sFT),   // (T,T) -> (F,T)
                Triple(true, true, sTT),    // (F,T) -> (T,T)
                Triple(false, false, sFF),  // (T,T) -> (F,F)
                Triple(false, true, sFT),   // (F,F) -> (F,T)
                Triple(true, false, sTF),   // (F,T) -> (T,F)
                Triple(false, false, sFF),  // (T,F) -> (F,F)
            )
            for ((nextH, nextA, expectedPng) in sequence) {
                clock += 1000.0
                hovered = nextH
                active = nextA
                scene.renderPngAtMs(clock) // launch
                scene.renderPngAtMs(clock) // anchor
                val landed = scene.renderPngAtMs(clock + LAYERED_DURATION_MS)
                assertContentEquals(expectedPng, landed, "Failed landing on (hover=$nextH, active=$nextA)")
            }
        } finally {
            scene.close()
        }
    }

    // ---------- A19 & A20: Controllable-clock Compose one-shot & repeated-click tests ----------

    @Test
    fun a19AndA20LayeredPlayHandleTimingAndRepeatedClicks() {
        val icon = buildLayeredSlidingIcon()

        // Reference static rest & held PNGs
        val restRef = ImageComposeScene(width = 64, height = 64, density = Density(1f)) {
            // Compile and render the full positional call supported by 0.19.0.
            KubaiIcon(icon, Modifier, 64.dp, Color(0xFF5393FF), null, 2f, KubaiBadgeColor.Default, null, false, false)
        }.useAndRender(0.0)
        val heldRef = ImageComposeScene(width = 64, height = 64, density = Density(1f)) {
            KubaiIcon(icon = icon, size = 64.dp, color = Color(0xFF5393FF), hover = true)
        }.useAndRender(0.0)

        // 1. Single click full timeline (A19): 460ms fwd -> 240ms hold -> 460ms return -> rest
        val singleHandle = KubaiPlayHandle()
        val singleScene = ImageComposeScene(width = 64, height = 64, density = Density(1f)) {
            CompositionLocalProvider(LocalReducedMotionOverride provides false) {
                KubaiIcon(icon, singleHandle, Modifier, 64.dp, Color(0xFF5393FF), null, 2f, KubaiBadgeColor.Default, null, false)
            }
        }
        val singleAt300: ByteArray
        val singleAt600: ByteArray
        val singleAt850: ByteArray
        try {
            assertContentEquals(restRef, singleScene.renderPngAtMs(0.0))

            singleHandle.play()
            val at0 = singleScene.renderPngAtMs(100.0) // anchor t0 = 100ms
            assertContentEquals(restRef, at0)

            val at230 = singleScene.renderPngAtMs(100.0 + 230.0)
            assertFalse(restRef.contentEquals(at230))
            assertFalse(heldRef.contentEquals(at230))

            singleAt300 = singleScene.renderPngAtMs(100.0 + 300.0)

            val at460 = singleScene.renderPngAtMs(100.0 + 460.0)
            assertContentEquals(heldRef, at460, "Layered must reach triggered pose at 460ms")

            singleAt600 = singleScene.renderPngAtMs(100.0 + 600.0)
            assertContentEquals(heldRef, singleAt600, "Layered must hold triggered pose during 240ms hold")

            val at699 = singleScene.renderPngAtMs(100.0 + 460.0 + PLAY_HOLD_DURATION_MS - 1.0)
            assertContentEquals(heldRef, at699, "Layered must still hold 1ms before holdEnd")

            // Return starts at 460 + 240 = 700ms; check mid-return at +150ms (850ms) and +230ms (930ms)
            singleAt850 = singleScene.renderPngAtMs(100.0 + 460.0 + PLAY_HOLD_DURATION_MS + 150.0)
            assertFalse(heldRef.contentEquals(singleAt850), "Layered must be returning after holdEnd")
            assertFalse(restRef.contentEquals(singleAt850))

            val at1160 = singleScene.renderPngAtMs(100.0 + 460.0 + PLAY_HOLD_DURATION_MS + 460.0)
            assertContentEquals(restRef, at1160, "Layered must settle at rest after 460+240+460ms")
        } finally {
            singleScene.close()
        }

        // 2. Repeated clicks during FORWARD (t0+300ms) and HOLD (t0+600ms) -> IDENTICAL frame & return start (A20)
        val rapidHandle = KubaiPlayHandle()
        val rapidScene = ImageComposeScene(width = 64, height = 64, density = Density(1f)) {
            CompositionLocalProvider(LocalReducedMotionOverride provides false) {
                KubaiIcon(icon = icon, playHandle = rapidHandle, size = 64.dp, color = Color(0xFF5393FF))
            }
        }
        try {
            rapidScene.renderPngAtMs(0.0)
            rapidHandle.play()
            rapidScene.renderPngAtMs(100.0) // anchor t0 = 100ms

            // Second click during forward at +300ms -> ignored!
            rapidHandle.play()
            assertContentEquals(singleAt300, rapidScene.renderPngAtMs(100.0 + 300.0))

            // Third click during hold at +600ms -> ignored!
            rapidHandle.play()
            assertContentEquals(singleAt600, rapidScene.renderPngAtMs(100.0 + 600.0))

            // Return STILL starts at original holdEnd, so +850ms matches single-click pixel-for-pixel!
            assertContentEquals(singleAt850, rapidScene.renderPngAtMs(100.0 + 460.0 + PLAY_HOLD_DURATION_MS + 150.0))

            // Now re-click DURING RETURN at tReclick = 100 + 460 + 240 + 230 = 1030ms -> restarts from current frame!
            val tReclick = 100.0 + 460.0 + PLAY_HOLD_DURATION_MS + 230.0
            val beforeReclick = rapidScene.renderPngAtMs(tReclick)
            assertFalse(restRef.contentEquals(beforeReclick))
            assertFalse(heldRef.contentEquals(beforeReclick))

            rapidHandle.play()
            val onReclick = rapidScene.renderPngAtMs(tReclick)
            assertContentEquals(beforeReclick, onReclick, "Re-click during layered return must have zero jump")

            // Reaches held pose after new 460ms forward, holds 240ms, returns 460ms to exact rest
            assertContentEquals(heldRef, rapidScene.renderPngAtMs(tReclick + 460.0))
            assertContentEquals(heldRef, rapidScene.renderPngAtMs(tReclick + 460.0 + PLAY_HOLD_DURATION_MS - 1.0))
            val newMidRet = rapidScene.renderPngAtMs(tReclick + 460.0 + PLAY_HOLD_DURATION_MS + 230.0)
            assertFalse(heldRef.contentEquals(newMidRet))
            assertFalse(restRef.contentEquals(newMidRet))
            assertContentEquals(restRef, rapidScene.renderPngAtMs(tReclick + 460.0 + PLAY_HOLD_DURATION_MS + 460.0))
        } finally {
            rapidScene.close()
        }
    }

    @Test
    fun a19AndA20DuotonePlayHandleUsesOwnDurationAndHandlesRepeatedClicks() {
        // Multi-keyframe duotone icon: forward duration = 480 + 110 = 590ms (NOT 460 or 480!)
        val icon = buildDuotoneIcon(listOf(2f, 4f))
        val fwdMs = duotoneDurationMs(icon).toDouble()
        assertEquals(590.0, fwdMs)

        val restRef = ImageComposeScene(width = 64, height = 64, density = Density(1f)) {
            KubaiIcon(icon = icon, size = 64.dp, color = Color(0xFF5393FF), hover = false)
        }.useAndRender(0.0)
        val heldRef = ImageComposeScene(width = 64, height = 64, density = Density(1f)) {
            KubaiIcon(icon = icon, size = 64.dp, color = Color(0xFF5393FF), hover = true)
        }.useAndRender(0.0)

        val singleHandle = KubaiPlayHandle()
        val singleScene = ImageComposeScene(width = 64, height = 64, density = Density(1f)) {
            CompositionLocalProvider(LocalReducedMotionOverride provides false) {
                KubaiIcon(icon = icon, playHandle = singleHandle, size = 64.dp, color = Color(0xFF5393FF))
            }
        }
        val singleAt300: ByteArray
        val singleAt700: ByteArray
        val singleAt950: ByteArray
        try {
            singleScene.renderPngAtMs(0.0)
            singleHandle.play()
            singleScene.renderPngAtMs(100.0) // anchor t0 = 100ms

            singleAt300 = singleScene.renderPngAtMs(100.0 + 300.0)
            assertFalse(restRef.contentEquals(singleAt300))

            // Settled at held pose at t0 + 590ms
            assertContentEquals(heldRef, singleScene.renderPngAtMs(100.0 + fwdMs))

            // Still held at t0 + 700ms (because holdEnd is 590 + 240 = 830ms, NOT hardcoded 700ms!)
            singleAt700 = singleScene.renderPngAtMs(100.0 + 700.0)
            assertContentEquals(heldRef, singleAt700, "590ms duotone icon must STILL hold at 700ms (holdEnd=830ms)")

            assertContentEquals(heldRef, singleScene.renderPngAtMs(100.0 + fwdMs + PLAY_HOLD_DURATION_MS - 1.0))

            // Returning at t0 + 830 + 120 = 1050ms (relative 950ms)
            singleAt950 = singleScene.renderPngAtMs(100.0 + fwdMs + PLAY_HOLD_DURATION_MS + 120.0)
            assertFalse(heldRef.contentEquals(singleAt950))
            assertFalse(restRef.contentEquals(singleAt950))

            // Settled at exact rest after 590 + 240 + 360 = 1190ms
            assertContentEquals(restRef, singleScene.renderPngAtMs(100.0 + fwdMs + PLAY_HOLD_DURATION_MS + DUOTONE_BACK_MS))
        } finally {
            singleScene.close()
        }

        // Repeated clicks during forward, hold, and return
        val rapidHandle = KubaiPlayHandle()
        val rapidScene = ImageComposeScene(width = 64, height = 64, density = Density(1f)) {
            CompositionLocalProvider(LocalReducedMotionOverride provides false) {
                KubaiIcon(icon = icon, playHandle = rapidHandle, size = 64.dp, color = Color(0xFF5393FF))
            }
        }
        try {
            rapidScene.renderPngAtMs(0.0)
            rapidHandle.play()
            rapidScene.renderPngAtMs(100.0) // anchor t0 = 100ms

            // Click during forward -> ignored
            rapidHandle.play()
            assertContentEquals(singleAt300, rapidScene.renderPngAtMs(100.0 + 300.0))

            // Click during hold -> ignored
            rapidHandle.play()
            assertContentEquals(singleAt700, rapidScene.renderPngAtMs(100.0 + 700.0))

            // Return starts at exact original 830ms
            assertContentEquals(singleAt950, rapidScene.renderPngAtMs(100.0 + fwdMs + PLAY_HOLD_DURATION_MS + 120.0))

            // Re-click during return at +180ms into 360ms return -> zero jump, restarts forward 590ms -> hold 240ms -> return 360ms
            val tReclick = 100.0 + fwdMs + PLAY_HOLD_DURATION_MS + DUOTONE_BACK_MS * 0.5
            val beforeReclick = rapidScene.renderPngAtMs(tReclick)
            rapidHandle.play()
            val onReclick = rapidScene.renderPngAtMs(tReclick)
            assertContentEquals(beforeReclick, onReclick, "Re-click during duotone return must have zero jump")

            assertContentEquals(heldRef, rapidScene.renderPngAtMs(tReclick + fwdMs))
            assertContentEquals(heldRef, rapidScene.renderPngAtMs(tReclick + fwdMs + PLAY_HOLD_DURATION_MS - 1.0))
            assertContentEquals(restRef, rapidScene.renderPngAtMs(tReclick + fwdMs + PLAY_HOLD_DURATION_MS + DUOTONE_BACK_MS))
        } finally {
            rapidScene.close()
        }
    }

    @Test
    fun a19AndA20LinePlayHandleNonLoopingRestartsAndLoopingIgnoresRepeatedClicks() {
        // 1. Non-looping line icon (shake 520ms)
        val shakeIcon = buildLineIcon(listOf(LineFx(t = LineFxType.SHAKE, on = listOf(listOf("a")), x = listOf(2f), ms = 520f)))
        val shakeHandle = KubaiPlayHandle()
        val shakeScene = ImageComposeScene(width = 64, height = 64, density = Density(1f)) {
            CompositionLocalProvider(LocalReducedMotionOverride provides false) {
                KubaiIcon(icon = shakeIcon, playHandle = shakeHandle, size = 64.dp, color = Color(0xFF5393FF))
            }
        }
        try {
            val rest = shakeScene.renderPngAtMs(0.0)
            shakeHandle.play()
            shakeScene.renderPngAtMs(100.0) // anchor t0 = 100ms
            val at100Elapsed = shakeScene.renderPngAtMs(200.0)
            assertFalse(rest.contentEquals(at100Elapsed))

            // Mid-play re-click at t = 300ms -> restarts from t = 0!
            shakeHandle.play()
            shakeScene.renderPngAtMs(300.0) // restarts at t = 300ms
            val afterRestart100Elapsed = shakeScene.renderPngAtMs(400.0)
            assertContentEquals(at100Elapsed, afterRestart100Elapsed, "Non-looping line re-click must restart from t=0")

            // Still playing past original end (100 + 520 = 620ms); e.g. at 680ms (380ms into restarted 520ms)
            val stillRunning = shakeScene.renderPngAtMs(680.0)
            assertFalse(rest.contentEquals(stillRunning))

            // Settles cleanly at exact rest at 300 + 520 = 820ms
            shakeScene.renderPngAtMs(820.0)
            assertContentEquals(rest, shakeScene.renderPngAtMs(840.0))
        } finally {
            shakeScene.close()
        }

        // 2. Looping line icon (variable 900ms period): plays 1 exact cycle; mid-play re-click ignored!
        val varIcon = buildLineIcon(
            listOf(LineFx(t = LineFxType.VARIABLE, on = listOf(listOf("a"), listOf("b")), step = 160f)),
        ) // period = 900ms
        val singleLoopHandle = KubaiPlayHandle()
        val singleLoopScene = ImageComposeScene(width = 64, height = 64, density = Density(1f)) {
            CompositionLocalProvider(LocalReducedMotionOverride provides false) {
                KubaiIcon(icon = varIcon, playHandle = singleLoopHandle, size = 64.dp, color = Color(0xFF5393FF))
            }
        }
        val loopRest: ByteArray
        val loopAt200: ByteArray
        val loopAt320: ByteArray
        try {
            loopRest = singleLoopScene.renderPngAtMs(0.0)
            singleLoopHandle.play()
            singleLoopScene.renderPngAtMs(100.0) // anchor t0 = 100ms
            loopAt200 = singleLoopScene.renderPngAtMs(100.0 + 200.0)
            loopAt320 = singleLoopScene.renderPngAtMs(100.0 + 320.0)
            assertFalse(loopRest.contentEquals(loopAt200), "Expected dimmed bar at +200ms in cycle 1")
            assertFalse(loopRest.contentEquals(loopAt320), "Expected fading bar at +320ms in cycle 1")
            assertFalse(loopAt200.contentEquals(loopAt320))
            // Finishes after 1 exact cycle at 100 + 900 = 1000ms
            singleLoopScene.renderPngAtMs(1000.0)
            assertContentEquals(loopRest, singleLoopScene.renderPngAtMs(1020.0))
        } finally {
            singleLoopScene.close()
        }

        val rapidLoopHandle = KubaiPlayHandle()
        val rapidLoopScene = ImageComposeScene(width = 64, height = 64, density = Density(1f)) {
            CompositionLocalProvider(LocalReducedMotionOverride provides false) {
                KubaiIcon(icon = varIcon, playHandle = rapidLoopHandle, size = 64.dp, color = Color(0xFF5393FF))
            }
        }
        try {
            rapidLoopScene.renderPngAtMs(0.0)
            rapidLoopHandle.play()
            rapidLoopScene.renderPngAtMs(100.0) // anchor t0 = 100ms

            // Mid-cycle re-click at +150ms -> MUST be ignored!
            rapidLoopScene.renderPngAtMs(250.0)
            rapidLoopHandle.play()
            assertContentEquals(loopAt200, rapidLoopScene.renderPngAtMs(100.0 + 200.0))
            assertContentEquals(loopAt320, rapidLoopScene.renderPngAtMs(100.0 + 320.0))

            // Still finishes at exact original 100 + 900 = 1000ms (does NOT restart!)
            rapidLoopScene.renderPngAtMs(1000.0)
            assertContentEquals(loopRest, rapidLoopScene.renderPngAtMs(1020.0))
        } finally {
            rapidLoopScene.close()
        }
    }

    // ---------- A21: Reduced Motion across all 3 styles ----------

    @Test
    fun a21ReducedMotionSnapsNextFrameForLayeredAndDuotoneAndDoesNotPlayLine() {
        val layered = buildLayeredSlidingIcon()
        val duotone = buildDuotoneIcon(listOf(3f))
        val line = buildLineIcon(listOf(LineFx(t = LineFxType.BOUNCE, on = listOf(listOf("a")))))

        // Layered: next frame after hover change is exact target pose (zero intermediate frames)
        val layeredHoldRef = ImageComposeScene(width = 64, height = 64, density = Density(1f)) {
            CompositionLocalProvider(LocalReducedMotionOverride provides true) {
                KubaiIcon(icon = layered, size = 64.dp, color = Color(0xFF5393FF), hover = true)
            }
        }.useAndRender(0.0)
        var layeredHover by mutableStateOf(false)
        val layeredScene = ImageComposeScene(width = 64, height = 64, density = Density(1f)) {
            CompositionLocalProvider(LocalReducedMotionOverride provides true) {
                KubaiIcon(icon = layered, size = 64.dp, color = Color(0xFF5393FF), hover = layeredHover)
            }
        }
        try {
            val layeredRest = layeredScene.renderPngAtMs(0.0)
            assertFalse(layeredRest.contentEquals(layeredHoldRef))
            layeredHover = true
            // VERY NEXT frame (16ms) MUST already be exact target pose!
            assertContentEquals(layeredHoldRef, layeredScene.renderPngAtMs(16.0))
            layeredHover = false
            assertContentEquals(layeredRest, layeredScene.renderPngAtMs(32.0))
        } finally {
            layeredScene.close()
        }

        // Duotone: next frame after hover change is exact target pose (zero intermediate frames)
        val duoHoldRef = ImageComposeScene(width = 64, height = 64, density = Density(1f)) {
            CompositionLocalProvider(LocalReducedMotionOverride provides true) {
                KubaiIcon(icon = duotone, size = 64.dp, color = Color(0xFF5393FF), hover = true)
            }
        }.useAndRender(0.0)
        var duoHover by mutableStateOf(false)
        val duoScene = ImageComposeScene(width = 64, height = 64, density = Density(1f)) {
            CompositionLocalProvider(LocalReducedMotionOverride provides true) {
                KubaiIcon(icon = duotone, size = 64.dp, color = Color(0xFF5393FF), hover = duoHover)
            }
        }
        try {
            val duoRest = duoScene.renderPngAtMs(0.0)
            assertFalse(duoRest.contentEquals(duoHoldRef))
            duoHover = true
            assertContentEquals(duoHoldRef, duoScene.renderPngAtMs(16.0))
            duoHover = false
            assertContentEquals(duoRest, duoScene.renderPngAtMs(32.0))
        } finally {
            duoScene.close()
        }

        // Line: does NOT play under reduced motion (both hover and playHandle)
        val lineHandle = KubaiPlayHandle()
        val lineScene = ImageComposeScene(width = 64, height = 64, density = Density(1f)) {
            CompositionLocalProvider(LocalReducedMotionOverride provides true) {
                KubaiIcon(icon = line, playHandle = lineHandle, size = 64.dp, color = Color(0xFF5393FF))
            }
        }
        try {
            val lineRest = lineScene.renderPngAtMs(0.0)
            lineHandle.play()
            assertContentEquals(lineRest, lineScene.renderPngAtMs(16.0))
            assertContentEquals(lineRest, lineScene.renderPngAtMs(150.0))
            assertContentEquals(lineRest, lineScene.renderPngAtMs(350.0))
        } finally {
            lineScene.close()
        }
    }

    // ---------- A26: badgeColor 3-mode visual check across all 3 styles ----------

    @Test
    fun a26BadgeColorDefaultSemanticAndCustomDifferVisuallyAcrossAllThreeStyles() {
        val layeredBadged = KubaiIconData(
            name = "test-layered-badge",
            style = KubaiIconStyle.LAYERED,
            viewBox = KubaiViewBox.LAYERED,
            tone = 0xFF16A34AL,
            body = LayeredBody(
                nodes = listOf(
                    LayeredNode.Rect(x = 4f, y = 4f, width = 18f, height = 18f, fill = LayeredColor.Role(LayeredColorRole.LO_TOP)),
                    LayeredNode.Circle(cx = 22f, cy = 18f, r = 5f, fill = LayeredColor.Role(LayeredColorRole.BADGE)),
                ),
            ),
        )
        val duotoneBadged = KubaiIconData(
            name = "test-duo-badge",
            style = KubaiIconStyle.DUOTONE,
            viewBox = KubaiViewBox.DUOTONE,
            tone = 0xFF16A34AL,
            body = DuotoneBody(
                key = "square",
                layers = listOf(
                    DuotoneLayer(n = "0", d = "M2 2H11V11H2Z", tone = DuotoneTone.LIGHT),
                    DuotoneLayer(n = "1", d = "M10 10H15V15H10Z", tone = DuotoneTone.PRIMARY, part = "badge"),
                ),
            ),
        )
        val lineBadged = buildLineIcon(fx = emptyList(), tone = 0xFF16A34AL, includeBadge = true)

        val iconBlue = Color(0xFF5393FF)
        val customPurple = Color(0xFF7C3AED)

        for (icon in listOf(layeredBadged, duotoneBadged, lineBadged)) {
            fun renderBadge(bc: KubaiBadgeColor): ByteArray =
                ImageComposeScene(width = 64, height = 64, density = Density(1f)) {
                    KubaiIcon(icon = icon, size = 64.dp, color = iconBlue, badgeColor = bc)
                }.useAndRender(0.0)

            val defPng = renderBadge(KubaiBadgeColor.Default)
            val semPng = renderBadge(KubaiBadgeColor.Semantic)
            val cusPng = renderBadge(KubaiBadgeColor.Custom(customPurple))

            assertFalse(defPng.contentEquals(semPng), "${icon.style}: Default vs Semantic badge must differ")
            assertFalse(defPng.contentEquals(cusPng), "${icon.style}: Default vs Custom badge must differ")
            assertFalse(semPng.contentEquals(cusPng), "${icon.style}: Semantic vs Custom badge must differ")

            // For duotone & line: Default must match Custom(iconBlue) (follows icon color!)
            // For layered: Default must match Custom(0xFF33363D) (monochrome!)
            val expectedDefaultColor = if (icon.style == KubaiIconStyle.LAYERED) {
                Color(0xFF33363D)
            } else {
                iconBlue
            }
            val expectedDefPng = renderBadge(KubaiBadgeColor.Custom(expectedDefaultColor))
            assertContentEquals(
                expectedDefPng,
                defPng,
                "${icon.style}: Default badgeColor must match upstream default",
            )
            // Semantic must match Custom(Color(icon.tone!!))
            val expectedSemPng = renderBadge(KubaiBadgeColor.Custom(Color(icon.tone!!)))
            assertContentEquals(
                expectedSemPng,
                semPng,
                "${icon.style}: Semantic badgeColor must match icon.tone",
            )
        }
    }

    @Test
    fun duotoneLightColorAcrossPlaybackModes() {
        val icon = KubaiIconData(
            name = "test-duo-palette",
            style = KubaiIconStyle.DUOTONE,
            viewBox = KubaiViewBox.DUOTONE,
            body = DuotoneBody(
                key = "square",
                layers = listOf(
                    DuotoneLayer(n = "0", d = "M1 4H4V12H1Z", tone = DuotoneTone.LIGHT),
                    DuotoneLayer(n = "1", d = "M5 4H8V12H5Z", tone = DuotoneTone.PRIMARY),
                    DuotoneLayer(n = "2", d = "M9 4H12V12H9Z", tone = DuotoneTone.PRIMARY, part = "badge"),
                    DuotoneLayer(n = "3", d = "M13 4H15V12H13Z", tone = DuotoneTone.LIGHT, part = "badge"),
                ),
            ),
        )
        val primary = Color.Blue
        val badge = KubaiBadgeColor.Custom(Color.Red)
        val customLight = Color.Green.copy(alpha = 0.5f)

        fun assertPalette(expectedLight: Color, content: @Composable () -> Unit) {
            val png = ImageComposeScene(width = 64, height = 64, density = Density(1f)) {
                content()
            }.useAndRender(0.0)
            val image = ImageIO.read(png.inputStream())
            assertEquals(expectedLight.toArgb(), image.getRGB(8, 32), "light layer")
            assertEquals(primary.toArgb(), image.getRGB(24, 32), "primary layer")
            assertEquals(Color.Red.toArgb(), image.getRGB(40, 32), "primary badge layer")
            assertEquals(expectedLight.toArgb(), image.getRGB(56, 32), "light badge layer")
        }

        assertPalette(Color(0xFF9999FF)) {
            KubaiIcon(icon, size = 64.dp, color = primary, badgeColor = badge)
        }
        assertPalette(customLight) {
            KubaiIcon(icon, size = 64.dp, color = primary, badgeColor = badge, hover = true, light = customLight)
        }
        assertPalette(customLight) {
            KubaiIcon(icon, rememberKubaiPlayHandle(), size = 64.dp, color = primary, badgeColor = badge, light = customLight)
        }
        assertPalette(customLight) {
            KubaiIcon(icon, progress = 0.5f, size = 64.dp, color = primary, badgeColor = badge, light = customLight)
        }
    }

    // ---------- A4: Line background parameter (auto light/dark + explicit color + no side effect) ----------

    @OptIn(InternalComposeUiApi::class)
    @Test
    fun a4LineBackgroundFollowsSystemThemeWhenNullAndMixesCustomColorOnlyForLineDuoAndSolidTint() {
        val snap = LineSnapshot(
            o = listOf(
                LineLayer(key = "shell", d = "M3 6H21V18H3Z", k = LineLayerKind.SHELL, part = "#0", tint = true),
                LineLayer(key = "accent", d = "M6 12H18", k = LineLayerKind.LINE, part = "#1", lit = true),
            ),
            f = listOf(
                LineLayer(key = "shell", d = "M3 6H21V18H3Z", k = LineLayerKind.SHELL, part = "#0"),
            ),
        )
        val lineIcon = KubaiIconData(
            name = "test-line-bg",
            style = KubaiIconStyle.LINE,
            viewBox = KubaiViewBox.LINE,
            body = LineBody(w = LineWeights(snap, snap, snap), fx = emptyList()),
        )
        val layeredIcon = buildLayeredSlidingIcon()
        val duotoneIcon = buildDuotoneIcon(listOf(2f))
        val iconBlue = Color(0xFF5393FF)
        val customSlate = Color(0xFF1E293B)

        fun renderWithThemeAndBg(
            icon: KubaiIconData,
            variant: KubaiVariant?,
            theme: SystemTheme,
            bg: Color?,
        ): ByteArray = ImageComposeScene(width = 64, height = 64, density = Density(1f)) {
            CompositionLocalProvider(LocalSystemTheme provides theme) {
                KubaiIcon(
                    icon = icon,
                    size = 64.dp,
                    color = iconBlue,
                    variant = variant,
                    background = bg,
                )
            }
        }.useAndRender(0.0)

        // 1. LINE_DUO and SOLID_TINT react to background & system theme
        for (variant in listOf(KubaiVariant.LINE_DUO, KubaiVariant.SOLID_TINT)) {
            val nullLight = renderWithThemeAndBg(lineIcon, variant, SystemTheme.Light, null)
            val explicitWhite = renderWithThemeAndBg(lineIcon, variant, SystemTheme.Dark, Color.White)
            val nullDark = renderWithThemeAndBg(lineIcon, variant, SystemTheme.Dark, null)
            val explicitBlack = renderWithThemeAndBg(lineIcon, variant, SystemTheme.Light, Color.Black)
            val explicitCustom = renderWithThemeAndBg(lineIcon, variant, SystemTheme.Light, customSlate)

            assertContentEquals(explicitWhite, nullLight, "$variant: null background in light theme must match White")
            assertContentEquals(explicitBlack, nullDark, "$variant: null background in dark theme must match Black")
            assertFalse(nullLight.contentEquals(nullDark), "$variant: light vs dark default background must differ")
            assertFalse(explicitCustom.contentEquals(explicitWhite), "$variant: custom background must differ from White")
            assertFalse(explicitCustom.contentEquals(explicitBlack), "$variant: custom background must differ from Black")
        }

        // 2. LINE OUTLINE & FILL, LAYERED, and DUOTONE must be completely unaffected by background
        val unaffected = listOf(
            lineIcon to KubaiVariant.OUTLINE,
            lineIcon to KubaiVariant.FILL,
            layeredIcon to KubaiVariant.COLOR,
            layeredIcon to KubaiVariant.SOFT,
            duotoneIcon to null,
        )
        for ((icon, variant) in unaffected) {
            val ref = renderWithThemeAndBg(icon, variant, SystemTheme.Light, null)
            assertContentEquals(ref, renderWithThemeAndBg(icon, variant, SystemTheme.Dark, null), "${icon.style}/$variant must ignore dark default bg")
            assertContentEquals(ref, renderWithThemeAndBg(icon, variant, SystemTheme.Light, Color.Black), "${icon.style}/$variant must ignore explicit Black bg")
            assertContentEquals(ref, renderWithThemeAndBg(icon, variant, SystemTheme.Light, customSlate), "${icon.style}/$variant must ignore custom bg")
        }
    }

    // ---------- A5: Static progress overload across all 3 styles (clamping, zero frame clock, reduced motion) ----------

    @Test
    fun a5ProgressOverloadRendersAllThreeStylesWithClampingNoFrameClockAndIgnoresReducedMotion() {
        val layered = buildLayeredSlidingIcon()
        val layeredTap = buildLayeredTapIcon()
        val duotone = buildDuotoneIcon(listOf(3f))
        val lineNonLoop = buildLineIcon(
            fx = listOf(
                LineFx(t = LineFxType.KEYS, on = listOf(listOf("b")), ox = 12f, oy = 19f, gy = listOf(0.5f), ms = 300f),
                LineFx(t = LineFxType.BOUNCE, on = listOf(listOf("a")), amp = 1.6f),
            ),
        )
        val lineLoop = buildLineIcon(
            fx = listOf(LineFx(t = LineFxType.VARIABLE, on = listOf(listOf("a"), listOf("b")), step = 160f)),
        )

        fun renderProgress(
            icon: KubaiIconData,
            progress: Float,
            active: Boolean = false,
            reducedMotion: Boolean = false,
        ): ByteArray = ImageComposeScene(width = 64, height = 64, density = Density(1f)) {
            CompositionLocalProvider(LocalReducedMotionOverride provides reducedMotion) {
                KubaiIcon(
                    icon = icon,
                    progress = progress,
                    size = 64.dp,
                    color = Color(0xFF5393FF),
                    active = active,
                )
            }
        }.useAndRender(0.0)

        // 1. Layered standard: 0f == hover=false, 1f == hover=true, 0.5f matches midpoint & clamping works
        val layeredRest = ImageComposeScene(width = 64, height = 64, density = Density(1f)) {
            KubaiIcon(icon = layered, size = 64.dp, color = Color(0xFF5393FF), hover = false)
        }.useAndRender(0.0)
        val layeredHeld = ImageComposeScene(width = 64, height = 64, density = Density(1f)) {
            KubaiIcon(icon = layered, size = 64.dp, color = Color(0xFF5393FF), hover = true)
        }.useAndRender(0.0)
        val layeredMid = renderProgress(layered, 0.5f)

        assertContentEquals(layeredRest, renderProgress(layered, 0f))
        assertContentEquals(layeredRest, renderProgress(layered, -0.5f))
        assertContentEquals(layeredRest, renderProgress(layered, Float.NaN))
        assertContentEquals(layeredRest, renderProgress(layered, Float.POSITIVE_INFINITY))
        assertContentEquals(layeredRest, renderProgress(layered, Float.NEGATIVE_INFINITY))
        assertContentEquals(layeredHeld, renderProgress(layered, 1f))
        assertContentEquals(layeredHeld, renderProgress(layered, 1.5f))
        assertFalse(layeredRest.contentEquals(layeredMid))
        assertFalse(layeredHeld.contentEquals(layeredMid))
        // Reduced motion must NOT block progress pose
        assertContentEquals(layeredMid, renderProgress(layered, 0.5f, reducedMotion = true))

        // 2. Layered tap icon respects active: active=true samples (F,T) -> (T,T)
        val tapFT = ImageComposeScene(width = 64, height = 64, density = Density(1f)) {
            KubaiIcon(icon = layeredTap, size = 64.dp, color = Color(0xFF5393FF), hover = false, active = true)
        }.useAndRender(0.0)
        val tapTT = ImageComposeScene(width = 64, height = 64, density = Density(1f)) {
            KubaiIcon(icon = layeredTap, size = 64.dp, color = Color(0xFF5393FF), hover = true, active = true)
        }.useAndRender(0.0)
        val tapActiveMid = renderProgress(layeredTap, 0.5f, active = true)
        assertContentEquals(tapFT, renderProgress(layeredTap, 0f, active = true))
        assertContentEquals(tapTT, renderProgress(layeredTap, 1f, active = true))
        assertFalse(tapFT.contentEquals(tapActiveMid))
        assertFalse(tapTT.contentEquals(tapActiveMid))
        assertFalse(tapActiveMid.contentEquals(renderProgress(layeredTap, 0.5f, active = false)))

        // 3. Duotone: 0f == rest, 1f == held, 0.5f matches forward midpoint & ignores reduced motion
        val duoRest = ImageComposeScene(width = 64, height = 64, density = Density(1f)) {
            KubaiIcon(icon = duotone, size = 64.dp, color = Color(0xFF5393FF), hover = false)
        }.useAndRender(0.0)
        val duoHeld = ImageComposeScene(width = 64, height = 64, density = Density(1f)) {
            KubaiIcon(icon = duotone, size = 64.dp, color = Color(0xFF5393FF), hover = true)
        }.useAndRender(0.0)
        val duoMid = renderProgress(duotone, 0.5f)
        assertContentEquals(duoRest, renderProgress(duotone, 0f))
        assertContentEquals(duoRest, renderProgress(duotone, Float.NaN))
        assertContentEquals(duoHeld, renderProgress(duotone, 1f))
        assertContentEquals(duoHeld, renderProgress(duotone, 2f))
        assertFalse(duoRest.contentEquals(duoMid))
        assertFalse(duoHeld.contentEquals(duoMid))
        assertContentEquals(duoMid, renderProgress(duotone, 0.5f, reducedMotion = true))

        // 4. Line non-looping & looping: <=0f is rest, mid is active pose, ignores reduced motion
        val lineRest = ImageComposeScene(width = 64, height = 64, density = Density(1f)) {
            KubaiIcon(icon = lineNonLoop, size = 64.dp, color = Color(0xFF5393FF), hover = false)
        }.useAndRender(0.0)
        val lineMid = renderProgress(lineNonLoop, 0.25f)
        assertContentEquals(lineRest, renderProgress(lineNonLoop, 0f))
        assertContentEquals(lineRest, renderProgress(lineNonLoop, -1f))
        assertContentEquals(lineRest, renderProgress(lineNonLoop, Float.NaN))
        assertContentEquals(lineRest, renderProgress(lineNonLoop, 1f))
        assertFalse(lineRest.contentEquals(lineMid))
        assertContentEquals(lineMid, renderProgress(lineNonLoop, 0.25f, reducedMotion = true))

        val loopRest = renderProgress(lineLoop, 0f)
        val loopMid = renderProgress(lineLoop, 0.25f)
        assertFalse(loopRest.contentEquals(loopMid))
        assertContentEquals(loopMid, renderProgress(lineLoop, 0.25f, reducedMotion = true))

        // 5. Verify ZERO frame-clock coroutines scheduled at rest OR while changing progress across all 3 styles
        for (icon in listOf(layered, duotone, lineNonLoop, lineLoop)) {
            var p by mutableStateOf(0f)
            val scene = ImageComposeScene(width = 64, height = 64, density = Density(1f)) {
                CompositionLocalProvider(LocalReducedMotionOverride provides false) {
                    KubaiIcon(icon = icon, progress = p, size = 64.dp, color = Color(0xFF5393FF))
                }
            }
            try {
                scene.renderPngAtMs(0.0)
                assertFalse(scene.hasInvalidations(), "${icon.style}: progress=0f must not schedule frame clock")
                for ((idx, nextP) in listOf(0.25f, 0.5f, 0.75f, 1f, 0f).withIndex()) {
                    p = nextP
                    scene.renderPngAtMs((idx + 1) * 16.0)
                    assertFalse(
                        scene.hasInvalidations(),
                        "${icon.style}: changing progress to $nextP must not register withFrameNanos loop",
                    )
                }
            } finally {
                scene.close()
            }
        }
    }

    private fun ImageComposeScene.useAndRender(ms: Double): ByteArray = try {
        renderPngAtMs(ms)
    } finally {
        close()
    }
}
