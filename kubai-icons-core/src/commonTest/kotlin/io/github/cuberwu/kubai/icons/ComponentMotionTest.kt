package io.github.cuberwu.kubai.icons

import androidx.compose.ui.graphics.Color
import io.github.cuberwu.kubai.icons.color.KubaiColorEngine
import io.github.cuberwu.kubai.icons.motion.DUOTONE_BACK_MS
import io.github.cuberwu.kubai.icons.motion.DuotonePlayController
import io.github.cuberwu.kubai.icons.motion.LAYERED_DURATION_MS
import io.github.cuberwu.kubai.icons.motion.LAYERED_EASE
import io.github.cuberwu.kubai.icons.motion.LayeredPlayController
import io.github.cuberwu.kubai.icons.motion.LineMotionController
import io.github.cuberwu.kubai.icons.motion.LineMotionEngine
import io.github.cuberwu.kubai.icons.motion.OneShotPhase
import io.github.cuberwu.kubai.icons.motion.PLAY_HOLD_DURATION_MS
import io.github.cuberwu.kubai.icons.motion.duotoneDurationMs
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Deterministic controllable-clock unit tests covering A19, A20, A21, and A26
 * across both Desktop JVM and Android unit test targets.
 */
class ComponentMotionTest {
    private fun assertApprox(expected: Double, actual: Double, tol: Double = 1e-3, msg: String = "") {
        assertTrue(
            abs(expected - actual) <= tol,
            "Expected $expected ± $tol, got $actual. $msg",
        )
    }

    private fun buildLayeredSlidingBody(): LayeredBody {
        val steps = 32
        val times = FloatArray(steps + 1) { it.toFloat() / steps }
        val fwdVals = FloatArray((steps + 1) * 2)
        val backVals = FloatArray((steps + 1) * 2)
        for (i in 0..steps) {
            val e = LAYERED_EASE.transform(times[i].toDouble()).toFloat()
            fwdVals[i * 2] = 10f * e
            fwdVals[i * 2 + 1] = 0f
            backVals[i * 2] = 10f * (1f - e)
            backVals[i * 2 + 1] = 0f
        }
        return LayeredBody(
            nodes = listOf(
                LayeredNode.Rect(
                    x = 4f,
                    y = 4f,
                    width = 10f,
                    height = 10f,
                    fill = LayeredColor.Role(LayeredColorRole.LO_TOP),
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
        )
    }

    private fun buildDuotoneBody(keyframes: List<Float>, customMs: Int? = null): DuotoneBody = DuotoneBody(
        key = "square",
        layers = listOf(
            DuotoneLayer(n = "0", d = "M3 3H13V13H3Z", tone = DuotoneTone.LIGHT),
            DuotoneLayer(n = "1", d = "M5 8H11", tone = DuotoneTone.PRIMARY, sw = 1.5f),
        ),
        moves = mapOf(
            "0" to DuotoneMove(x = keyframes),
        ),
        ms = customMs,
    )

    private fun buildLineBody(fx: List<LineFx>): LineBody {
        val snap = LineSnapshot(
            o = listOf(
                LineLayer(key = "a", d = "M4 12L20 12", part = "#0"),
                LineLayer(key = "b", d = "M12 4L12 20", part = "#1"),
            ),
            f = listOf(
                LineLayer(key = "a", d = "M4 12L20 12", part = "#0"),
                LineLayer(key = "b", d = "M12 4L12 20", part = "#1"),
            ),
        )
        return LineBody(w = LineWeights(snap, snap, snap), fx = fx)
    }

    // ---------- A19: One-shot timing for layered, duotone, line (non-looping & looping) ----------

    @Test
    fun a19LayeredOneShotPlays460Forward240Hold460ReturnThenRest() {
        val body = buildLayeredSlidingBody()
        val ctl = LayeredPlayController(body = body)

        assertEquals(460, ctl.forwardDurationMs)
        assertEquals(240, ctl.holdDurationMs)
        assertEquals(460, ctl.returnDurationMs)
        assertEquals(OneShotPhase.IDLE, ctl.phase)

        val t0 = 100.0
        ctl.play(t0)
        assertEquals(OneShotPhase.FORWARD, ctl.phase)
        assertEquals(t0 + LAYERED_DURATION_MS + PLAY_HOLD_DURATION_MS, ctl.holdEndMs)

        // At t0 + 0ms: starts at x = 0
        assertTrue(ctl.step(t0))
        assertApprox(0.0, ctl.currentFrameSnapshot().values[0][0].toDouble(), 0.05)

        // Mid-forward at t0 + 230ms
        assertTrue(ctl.step(t0 + 230.0))
        assertEquals(OneShotPhase.FORWARD, ctl.phase)
        val midFwdX = ctl.currentFrameSnapshot().values[0][0].toDouble()
        assertTrue(midFwdX > 1.0 && midFwdX < 9.9, "Expected mid-forward x between 1 and 9.9, got $midFwdX")

        // End of forward at t0 + 460ms -> enters HOLD at x = 10
        assertTrue(ctl.step(t0 + 460.0))
        assertEquals(OneShotPhase.HOLD, ctl.phase)
        assertApprox(10.0, ctl.currentFrameSnapshot().values[0][0].toDouble(), 1e-4)

        // Just before hold end at t0 + 699ms -> still HOLD at x = 10
        assertTrue(ctl.step(t0 + 460.0 + 239.0))
        assertEquals(OneShotPhase.HOLD, ctl.phase)
        assertApprox(10.0, ctl.currentFrameSnapshot().values[0][0].toDouble(), 1e-4)

        // Exact hold end at t0 + 700ms (460 + 240) -> enters RETURN anchored at holdEndMs
        assertTrue(ctl.step(t0 + 460.0 + 240.0))
        assertEquals(OneShotPhase.RETURN, ctl.phase)
        assertEquals(t0 + 460.0 + 240.0, ctl.returnStartMs)
        assertApprox(10.0, ctl.currentFrameSnapshot().values[0][0].toDouble(), 1e-4)

        // Mid-return at t0 + 460 + 240 + 230
        assertTrue(ctl.step(t0 + 460.0 + 240.0 + 230.0))
        assertEquals(OneShotPhase.RETURN, ctl.phase)
        val midRetX = ctl.currentFrameSnapshot().values[0][0].toDouble()
        assertTrue(midRetX > 0.1 && midRetX < 9.0, "Expected mid-return x between 0.1 and 9.0, got $midRetX")

        // End of return at t0 + 460 + 240 + 460 -> settles at IDLE rest (x = 0)
        assertFalse(ctl.step(t0 + 460.0 + 240.0 + 460.0))
        assertEquals(OneShotPhase.IDLE, ctl.phase)
        assertApprox(0.0, ctl.currentFrameSnapshot().values[0][0].toDouble(), 1e-4)
    }

    @Test
    fun a19DuotoneOneShotUsesIconOwnForwardDurationPlus240HoldPlus360Return() {
        // Test 3 distinct duotone forward durations: 480ms (1 kf), 590ms (2 kf), 640ms (custom ms)
        val cases = listOf(
            buildDuotoneBody(listOf(3f)) to 480,
            buildDuotoneBody(listOf(1.5f, 3f)) to 590,
            buildDuotoneBody(listOf(3f), customMs = 640) to 640,
        )

        for ((body, expectedFwdMs) in cases) {
            assertEquals(expectedFwdMs, duotoneDurationMs(body))
            val ctl = DuotonePlayController(body = body)
            assertEquals(expectedFwdMs, ctl.forwardDurationMs)
            assertEquals(PLAY_HOLD_DURATION_MS, ctl.holdDurationMs)
            assertEquals(DUOTONE_BACK_MS, ctl.returnDurationMs)

            val t0 = 50.0
            ctl.play(t0)
            assertEquals(OneShotPhase.FORWARD, ctl.phase)
            val expectedHoldEnd = t0 + expectedFwdMs + PLAY_HOLD_DURATION_MS
            assertEquals(expectedHoldEnd, ctl.holdEndMs, "Hold end must be forwardMs + 240 for dur=$expectedFwdMs")

            // Mid-forward
            assertTrue(ctl.step(t0 + expectedFwdMs * 0.5))
            assertEquals(OneShotPhase.FORWARD, ctl.phase)
            assertTrue(ctl.engine.currentValuesFor("0")!!.x > 0.5)

            // Forward end -> enters HOLD at x = 3.0
            assertTrue(ctl.step(t0 + expectedFwdMs))
            assertEquals(OneShotPhase.HOLD, ctl.phase)
            assertApprox(3.0, ctl.engine.currentValuesFor("0")!!.x, 1e-4)

            // 1ms before hold end -> STILL HOLD
            assertTrue(ctl.step(expectedHoldEnd - 1.0))
            assertEquals(OneShotPhase.HOLD, ctl.phase)
            assertApprox(3.0, ctl.engine.currentValuesFor("0")!!.x, 1e-4)

            // Exact hold end -> RETURN starts
            assertTrue(ctl.step(expectedHoldEnd))
            assertEquals(OneShotPhase.RETURN, ctl.phase)
            assertEquals(expectedHoldEnd, ctl.returnStartMs)

            // Mid-return (180ms into 360ms return)
            assertTrue(ctl.step(expectedHoldEnd + DUOTONE_BACK_MS * 0.5))
            assertEquals(OneShotPhase.RETURN, ctl.phase)
            val midRetX = ctl.engine.currentValuesFor("0")!!.x
            assertTrue(midRetX > 0.05 && midRetX < 2.95, "Expected mid-return x in (0.05, 2.95), got $midRetX")

            // 1ms before return end -> still returning
            assertTrue(ctl.step(expectedHoldEnd + DUOTONE_BACK_MS - 1.0))
            assertEquals(OneShotPhase.RETURN, ctl.phase)

            // Exact return end (forwardMs + 240 + 360) -> IDLE rest (x = 0.0)
            assertFalse(ctl.step(expectedHoldEnd + DUOTONE_BACK_MS))
            assertEquals(OneShotPhase.IDLE, ctl.phase)
            assertApprox(0.0, ctl.engine.currentValuesFor("0")!!.x, 1e-4)
        }
    }

    @Test
    fun a19LineOneShotNonLoopingPlaysFullSpanAndLoopingPlaysExactlyOneCycle() {
        // Non-looping shake (520ms)
        val shakeBody = buildLineBody(listOf(LineFx(t = LineFxType.SHAKE, on = listOf(listOf("a")), x = listOf(2f), ms = 520f)))
        val shakeCtl = LineMotionController(LineMotionEngine.buildPlan(shakeBody))
        assertFalse(shakeCtl.isLooping)
        assertEquals(520.0, shakeCtl.spanMs)

        shakeCtl.play(100.0)
        assertTrue(shakeCtl.isRunning)
        val midPose = shakeCtl.sampleAt(230.0).poseFor("a")
        assertTrue(abs(midPose.x) > 0.05, "Expected shake displacement mid-play")
        val endPose = shakeCtl.sampleAt(620.0).poseFor("a")
        assertFalse(shakeCtl.isRunning)
        assertApprox(0.0, endPose.x, 1e-6)

        // Looping variable (period = 120 + 2*160 + 460 = 900ms) -> 1 exact cycle then rest
        val varBody = buildLineBody(
            listOf(LineFx(t = LineFxType.VARIABLE, on = listOf(listOf("a"), listOf("b")), step = 160f)),
        )
        val varCtl = LineMotionController(LineMotionEngine.buildPlan(varBody))
        assertTrue(varCtl.isLooping)
        assertEquals(900.0, varCtl.spanMs)

        varCtl.play(100.0)
        assertTrue(varCtl.isRunning)
        assertTrue(varCtl.sampleAt(300.0).poseFor("b").opacity < 0.9f, "Expected dimmed bar in cycle 1")
        assertTrue(varCtl.isRunning)
        assertTrue(varCtl.sampleAt(999.0).poseFor("a").opacity <= 1f)
        assertTrue(varCtl.isRunning, "Should still be running 1ms before end of single cycle")
        val varEnd = varCtl.sampleAt(1000.0)
        assertFalse(varCtl.isRunning, "Looping one-shot must stop after exactly 1 cycle")
        assertEquals(1f, varEnd.poseFor("a").opacity)
        assertEquals(1f, varEnd.poseFor("b").opacity)

        // Looping turn (period = 1100ms) -> 1 exact cycle then rest
        val turnBody = buildLineBody(
            listOf(LineFx(t = LineFxType.TURN, on = listOf(listOf("a")), at = listOf(30f), step = 30f, ms = 1100f)),
        )
        val turnCtl = LineMotionController(LineMotionEngine.buildPlan(turnBody))
        assertTrue(turnCtl.isLooping)
        assertEquals(1100.0, turnCtl.spanMs)
        turnCtl.play(0.0)
        assertTrue(abs(turnCtl.sampleAt(550.0).poseFor("a").gx - 1.0) > 0.05)
        val turnEnd = turnCtl.sampleAt(1100.0)
        assertFalse(turnCtl.isRunning)
        assertApprox(1.0, turnEnd.poseFor("a").gx, 1e-6)
    }

    // ---------- A20: Repeated-click semantics across all 3 styles ----------

    @Test
    fun a20LayeredRepeatedClickIgnoredInForwardAndHoldRestartsFromCurrentInReturn() {
        val body = buildLayeredSlidingBody()
        val refCtl = LayeredPlayController(body = body)
        val testCtl = LayeredPlayController(body = body)

        // 1. Click during FORWARD (t = 300ms): exact frame AND return start time unchanged!
        refCtl.play(0.0)
        testCtl.play(0.0)
        val expectedHoldEnd = LAYERED_DURATION_MS.toDouble() + PLAY_HOLD_DURATION_MS.toDouble()

        refCtl.step(300.0)
        testCtl.step(300.0)
        testCtl.play(300.0) // rapid second click during forward -> MUST be ignored!
        assertEquals(expectedHoldEnd, testCtl.holdEndMs, "Rapid click during forward must NOT delay return start")
        assertApprox(
            refCtl.currentFrameSnapshot().values[0][0].toDouble(),
            testCtl.currentFrameSnapshot().values[0][0].toDouble(),
            1e-6,
            "Frame at rapid click during forward must be identical",
        )

        // 2. Click during HOLD (t = 580ms): exact frame AND return start time unchanged!
        refCtl.step(580.0)
        testCtl.step(580.0)
        assertEquals(OneShotPhase.HOLD, testCtl.phase)
        testCtl.play(580.0) // rapid click during hold -> MUST be ignored!
        assertEquals(expectedHoldEnd, testCtl.holdEndMs, "Rapid click during hold must NOT delay return start")
        assertApprox(
            refCtl.currentFrameSnapshot().values[0][0].toDouble(),
            testCtl.currentFrameSnapshot().values[0][0].toDouble(),
            1e-6,
        )

        // Verify return STILL begins at exact original holdEndMs!
        refCtl.step(expectedHoldEnd)
        testCtl.step(expectedHoldEnd)
        assertEquals(OneShotPhase.RETURN, testCtl.phase)
        assertEquals(expectedHoldEnd, testCtl.returnStartMs)

        // 3. Click during RETURN (t = holdEndMs + 230ms): restarts forward from CURRENT mid-return frame!
        val tReclick = expectedHoldEnd + 230.0
        testCtl.step(tReclick)
        assertEquals(OneShotPhase.RETURN, testCtl.phase)
        val midReturnX = testCtl.currentFrameSnapshot().values[0][0].toDouble()
        assertTrue(midReturnX > 0.1 && midReturnX < 9.5)

        testCtl.play(tReclick)
        assertEquals(OneShotPhase.FORWARD, testCtl.phase)
        assertEquals(tReclick + LAYERED_DURATION_MS + PLAY_HOLD_DURATION_MS, testCtl.holdEndMs)
        // Zero visual jump at reversal instant (D17 decaying delta from midReturnX)
        assertApprox(midReturnX, testCtl.currentFrameSnapshot().values[0][0].toDouble(), 1e-4, "Zero jump on return re-click")

        // Completes new forward -> hold -> return cleanly to exact rest
        testCtl.step(tReclick + LAYERED_DURATION_MS)
        assertEquals(OneShotPhase.HOLD, testCtl.phase)
        assertApprox(10.0, testCtl.currentFrameSnapshot().values[0][0].toDouble(), 1e-4)

        val newHoldEnd = tReclick + LAYERED_DURATION_MS + PLAY_HOLD_DURATION_MS
        testCtl.step(newHoldEnd)
        assertEquals(OneShotPhase.RETURN, testCtl.phase)
        assertFalse(testCtl.step(newHoldEnd + LAYERED_DURATION_MS))
        assertEquals(OneShotPhase.IDLE, testCtl.phase)
        assertApprox(0.0, testCtl.currentFrameSnapshot().values[0][0].toDouble(), 1e-4)
    }

    @Test
    fun a20DuotoneRepeatedClickIgnoredInForwardAndHoldRestartsFromCurrentInReturn() {
        val body = buildDuotoneBody(listOf(2f, 4f)) // forwardDurationMs = 590ms
        val fwdMs = duotoneDurationMs(body).toDouble()
        assertEquals(590.0, fwdMs)

        val refCtl = DuotonePlayController(body = body)
        val testCtl = DuotonePlayController(body = body)

        refCtl.play(0.0)
        testCtl.play(0.0)
        val expectedHoldEnd = fwdMs + PLAY_HOLD_DURATION_MS // 830ms

        // Click during FORWARD (t = 250ms) -> ignored
        refCtl.step(250.0)
        testCtl.step(250.0)
        testCtl.play(250.0)
        assertEquals(expectedHoldEnd, testCtl.holdEndMs)
        assertApprox(refCtl.engine.currentValuesFor("0")!!.x, testCtl.engine.currentValuesFor("0")!!.x, 1e-6)

        // Click during HOLD (t = 700ms -> still inside hold [590, 830)) -> ignored
        refCtl.step(700.0)
        testCtl.step(700.0)
        assertEquals(OneShotPhase.HOLD, testCtl.phase)
        testCtl.play(700.0)
        assertEquals(expectedHoldEnd, testCtl.holdEndMs)
        assertApprox(refCtl.engine.currentValuesFor("0")!!.x, testCtl.engine.currentValuesFor("0")!!.x, 1e-6)

        // Return begins at exact 830ms
        testCtl.step(expectedHoldEnd)
        assertEquals(OneShotPhase.RETURN, testCtl.phase)
        assertEquals(expectedHoldEnd, testCtl.returnStartMs)

        // Click during RETURN (t = 830 + 180 = 1010ms) -> restarts forward from current numeric x!
        val tReclick = expectedHoldEnd + DUOTONE_BACK_MS * 0.5
        testCtl.step(tReclick)
        val midReturnX = testCtl.engine.currentValuesFor("0")!!.x
        assertTrue(midReturnX > 0.1 && midReturnX < 3.9)

        testCtl.play(tReclick)
        assertEquals(OneShotPhase.FORWARD, testCtl.phase)
        assertEquals(tReclick + fwdMs + PLAY_HOLD_DURATION_MS, testCtl.holdEndMs)
        // Step at tReclick (q = 0) -> starts at exact midReturnX with zero jump
        testCtl.step(tReclick)
        assertApprox(midReturnX, testCtl.engine.currentValuesFor("0")!!.x, 1e-6)

        // Lands at held pose x = 4.0 after fwdMs, holds 240ms, returns 360ms to x = 0.0
        testCtl.step(tReclick + fwdMs)
        assertEquals(OneShotPhase.HOLD, testCtl.phase)
        assertApprox(4.0, testCtl.engine.currentValuesFor("0")!!.x, 1e-4)

        val newHoldEnd = tReclick + fwdMs + PLAY_HOLD_DURATION_MS
        testCtl.step(newHoldEnd)
        assertEquals(OneShotPhase.RETURN, testCtl.phase)
        assertFalse(testCtl.step(newHoldEnd + DUOTONE_BACK_MS))
        assertEquals(OneShotPhase.IDLE, testCtl.phase)
        assertApprox(0.0, testCtl.engine.currentValuesFor("0")!!.x, 1e-4)
    }

    @Test
    fun a20LineRepeatedClickRestartsNonLoopingAndIgnoresLooping() {
        // Non-looping: mid-play click restarts from t = 0
        val shakeBody = buildLineBody(listOf(LineFx(t = LineFxType.SHAKE, on = listOf(listOf("a")), x = listOf(2f), ms = 520f)))
        val shakeCtl = LineMotionController(LineMotionEngine.buildPlan(shakeBody))
        shakeCtl.play(0.0)
        val poseAt100 = shakeCtl.sampleAt(100.0).poseFor("a")

        // Second click at t = 200ms -> restarts from t = 0, so at t = 300ms (elapsed = 100ms) pose matches original t = 100ms!
        shakeCtl.play(200.0)
        val poseAfterRestart100 = shakeCtl.sampleAt(300.0).poseFor("a")
        assertApprox(poseAt100.x, poseAfterRestart100.x, 1e-6, "Restarted non-looping line icon must replay from t=0")
        assertTrue(shakeCtl.isRunning)
        // Still running past original 520ms (at t = 600ms, elapsed = 400ms < 520ms)
        shakeCtl.sampleAt(600.0)
        assertTrue(shakeCtl.isRunning)
        // Finishes cleanly at 200 + 520 = 720ms
        shakeCtl.sampleAt(720.0)
        assertFalse(shakeCtl.isRunning)

        // Looping: mid-cycle click is ignored; cycle end does NOT shift!
        val varBody = buildLineBody(
            listOf(LineFx(t = LineFxType.VARIABLE, on = listOf(listOf("a"), listOf("b")), step = 160f)),
        ) // period = 900ms
        val refLoop = LineMotionController(LineMotionEngine.buildPlan(varBody))
        val testLoop = LineMotionController(LineMotionEngine.buildPlan(varBody))
        refLoop.play(0.0)
        testLoop.play(0.0)

        // Mid-cycle click at t = 300ms -> ignored!
        testLoop.play(300.0)
        assertEquals(refLoop.sampleAt(450.0).poseFor("b").opacity, testLoop.sampleAt(450.0).poseFor("b").opacity)
        assertEquals(900.0, testLoop.stopAtElapsedMs)
        // Finishes at exact original 900ms
        testLoop.sampleAt(900.0)
        assertFalse(testLoop.isRunning, "Looping icon must finish original single cycle despite mid-play click")
    }

    // ---------- A21: Reduced Motion ----------

    @Test
    fun a21ReducedMotionSuppressesOneShotPlayAcrossAllThreeStyles() {
        val layeredCtl = LayeredPlayController(buildLayeredSlidingBody(), reducedMotion = true)
        layeredCtl.play(0.0)
        assertEquals(OneShotPhase.IDLE, layeredCtl.phase)
        assertFalse(layeredCtl.isRunning)
        assertApprox(0.0, layeredCtl.currentFrameSnapshot().values[0][0].toDouble(), 1e-6)

        val duotoneCtl = DuotonePlayController(buildDuotoneBody(listOf(3f)), reducedMotion = true)
        duotoneCtl.play(0.0)
        assertEquals(OneShotPhase.IDLE, duotoneCtl.phase)
        assertFalse(duotoneCtl.isRunning)
        assertApprox(0.0, duotoneCtl.engine.currentValuesFor("0")!!.x, 1e-6)

        val lineCtl = LineMotionController(
            LineMotionEngine.buildPlan(buildLineBody(listOf(LineFx(t = LineFxType.BOUNCE, on = listOf(listOf("a")))))),
            reducedMotion = true,
        )
        lineCtl.play(0.0)
        assertFalse(lineCtl.isRunning)
        lineCtl.setHover(true, 10.0)
        assertFalse(lineCtl.isRunning)
    }

    // ---------- A26: BadgeColor resolution ----------

    @Test
    fun a26BadgeColorResolvesDefaultSemanticAndCustomCorrectly() {
        val iconColor = Color(0xFF5393FF)
        val semanticGreen = 0xFF16A34AL
        val customPurple = Color(0xFF7C3AED)

        // Layered: default is monochrome #33363D
        assertEquals(
            KubaiColorEngine.LAYERED_BADGE_DEFAULT,
            KubaiColorEngine.resolveBadgeColor(KubaiBadgeColor.Default, semanticGreen, KubaiColorEngine.LAYERED_BADGE_DEFAULT),
        )
        // Duotone & Line: default follows icon color
        assertEquals(
            iconColor,
            KubaiColorEngine.resolveBadgeColor(KubaiBadgeColor.Default, semanticGreen, iconColor),
        )
        // Semantic uses badge's own tone
        assertEquals(
            Color(semanticGreen),
            KubaiColorEngine.resolveBadgeColor(KubaiBadgeColor.Semantic, semanticGreen, iconColor),
        )
        // Semantic without tone falls back safely
        assertEquals(
            iconColor,
            KubaiColorEngine.resolveBadgeColor(KubaiBadgeColor.Semantic, null, iconColor),
        )
        // Custom uses caller-supplied arbitrary color
        assertEquals(
            customPurple,
            KubaiColorEngine.resolveBadgeColor(KubaiBadgeColor.Custom(customPurple), semanticGreen, iconColor),
        )
    }
}
