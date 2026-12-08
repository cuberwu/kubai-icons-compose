package io.github.cuberwu.kubai.icons

import io.github.cuberwu.kubai.icons.motion.DUOTONE_BACK_MS
import io.github.cuberwu.kubai.icons.motion.DUOTONE_DURATION_MS
import io.github.cuberwu.kubai.icons.motion.DUOTONE_EASE
import io.github.cuberwu.kubai.icons.motion.DUOTONE_EASE_BACK
import io.github.cuberwu.kubai.icons.motion.DuotoneMotionEngine
import io.github.cuberwu.kubai.icons.motion.duotoneDurationMs
import io.github.cuberwu.kubai.icons.motion.evaluateDuotonePose
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DuotoneMotionTest {
    private fun assertNear(expected: Double, actual: Double, eps: Double = 1e-3, msg: String = "") {
        assertTrue(
            abs(expected - actual) <= eps,
            "$msg expected=$expected actual=$actual (diff=${abs(expected - actual)} > $eps)",
        )
    }

    @Test
    fun cubicBezierCurvesMatchUpstreamOvershootAndReturn() {
        assertEquals(0.0, DUOTONE_EASE.transform(0.0))
        assertEquals(1.0, DUOTONE_EASE.transform(1.0))
        assertEquals(0.0, DUOTONE_EASE.transform(-0.5))
        assertEquals(1.0, DUOTONE_EASE.transform(1.5))

        // Forward cubic-bezier(.34, 1.56, .64, 1) overshoots above 1.0 around t=0.5..0.75
        assertNear(73.466 / 90.0, DUOTONE_EASE.transform(0.25), 1e-4, "EASE(0.25)")
        assertNear(97.866 / 90.0, DUOTONE_EASE.transform(0.50), 1e-4, "EASE(0.50)")
        assertTrue(DUOTONE_EASE.transform(0.50) > 1.0, "Forward ease must overshoot above 1.0")
        assertNear(95.368 / 90.0, DUOTONE_EASE.transform(0.75), 1e-4, "EASE(0.75)")

        // Return cubic-bezier(.33, 1, .68, 1) eases out monotonically without overshoot
        assertEquals(0.0, DUOTONE_EASE_BACK.transform(0.0))
        assertEquals(1.0, DUOTONE_EASE_BACK.transform(1.0))
        assertNear(1.0 - 0.345, DUOTONE_EASE_BACK.transform(0.30), 2e-3, "EASE_BACK(0.30)")
        assertNear(1.0 - 0.066, DUOTONE_EASE_BACK.transform(0.60), 2e-3, "EASE_BACK(0.60)")
        assertTrue(DUOTONE_EASE_BACK.transform(0.50) <= 1.0, "Return ease must not overshoot")
    }

    @Test
    fun duoDurationFormulaMatchesUpstream() {
        val empty = DuotoneBody(key = "square", layers = emptyList(), moves = emptyMap())
        assertEquals(DUOTONE_DURATION_MS, duotoneDurationMs(empty))

        val single = DuotoneBody(
            key = "landscape",
            layers = emptyList(),
            moves = mapOf("1" to DuotoneMove(x = listOf(4f), r = listOf(90f), ox = 8f, oy = 9f)),
        )
        assertEquals(480, duotoneDurationMs(single))

        val multi5 = DuotoneBody(
            key = "square",
            layers = emptyList(),
            moves = mapOf(
                "0" to DuotoneMove(x = listOf(1f, 3f, 2f, 2f, 0f)),
                "a0" to DuotoneMove(
                    a = listOf(1f, 1f),
                    w = listOf(0f, 1f),
                    rest = DuotoneRestPose(a = 0f, w = 0f),
                ),
            ),
        )
        assertEquals(920, duotoneDurationMs(multi5))

        val explicitMs = DuotoneBody(
            key = "square",
            layers = emptyList(),
            moves = mapOf("0" to DuotoneMove(y = listOf(-2f, 0f))),
            ms = 900,
        )
        assertEquals(900, duotoneDurationMs(explicitMs))
    }

    @Test
    fun scalarOvershootPoseMatchesUpstreamVectors() {
        val body = DuotoneBody(
            key = "landscape",
            layers = emptyList(),
            moves = mapOf("1" to DuotoneMove(x = listOf(4f), r = listOf(90f), ox = 8f, oy = 9f)),
        )

        val p0 = evaluateDuotonePose(body, 0.0).poseFor("1")
        assertNear(0.0, p0.x.toDouble(), 1e-4)
        assertNear(0.0, p0.r.toDouble(), 1e-4)
        assertEquals(8f, p0.ox)
        assertEquals(9f, p0.oy)
        assertNull(p0.strokeDraw)

        val p25 = evaluateDuotonePose(body, 0.25).poseFor("1")
        assertNear(3.265, p25.x.toDouble(), 1e-3, "p25.x")
        assertNear(73.466, p25.r.toDouble(), 1e-2, "p25.r")

        val p50 = evaluateDuotonePose(body, 0.50).poseFor("1")
        assertNear(4.350, p50.x.toDouble(), 1e-3, "p50.x")
        assertNear(97.866, p50.r.toDouble(), 1e-2, "p50.r")

        val p75 = evaluateDuotonePose(body, 0.75).poseFor("1")
        assertNear(4.239, p75.x.toDouble(), 1e-3, "p75.x")
        assertNear(95.368, p75.r.toDouble(), 1e-2, "p75.r")

        val p100 = evaluateDuotonePose(body, 1.0).poseFor("1")
        assertNear(4.0, p100.x.toDouble(), 1e-4, "p100.x")
        assertNear(90.0, p100.r.toDouble(), 1e-4, "p100.r")
    }

    @Test
    fun multiKeyframeStretchHoldAndHoverOnlyPartsMatchUpstream() {
        val body = DuotoneBody(
            key = "square",
            layers = emptyList(),
            moves = mapOf(
                "0" to DuotoneMove(x = listOf(1f, 3f, 2f, 2f, 0f)),
                "a0" to DuotoneMove(
                    a = listOf(1f, 1f),
                    w = listOf(0f, 1f),
                    rest = DuotoneRestPose(a = 0f, w = 0f),
                ),
            ),
        )

        val p0 = evaluateDuotonePose(body, 0.0)
        assertNear(0.0, p0.poseFor("0").x.toDouble(), 1e-4)
        assertEquals(0f, p0.poseFor("a0").opacity)
        assertEquals(0f, p0.poseFor("a0").strokeDraw)

        val p20 = evaluateDuotonePose(body, 0.2)
        assertNear(1.5, p20.poseFor("0").x.toDouble(), 1e-3, "monotonic stretch 0->1->3 midpoint")
        assertNear(0.256, p20.poseFor("a0").opacity.toDouble(), 2e-3)
        assertEquals(0f, p20.poseFor("a0").strokeDraw)

        val p40 = evaluateDuotonePose(body, 0.4)
        assertNear(3.0, p40.poseFor("0").x.toDouble(), 1e-3)
        assertNear(0.968, p40.poseFor("a0").opacity.toDouble(), 2e-3)
        assertEquals(0f, p40.poseFor("a0").strokeDraw)

        val p50 = evaluateDuotonePose(body, 0.5)
        assertNear(2.5, p50.poseFor("0").x.toDouble(), 1e-3)
        assertEquals(1f, p50.poseFor("a0").opacity)
        assertEquals(0f, p50.poseFor("a0").strokeDraw)

        val p75 = evaluateDuotonePose(body, 0.75)
        assertNear(2.0, p75.poseFor("0").x.toDouble(), 1e-3, "hold plateau")
        assertEquals(1f, p75.poseFor("a0").opacity)
        assertEquals(1f, p75.poseFor("a0").strokeDraw)

        val p100 = evaluateDuotonePose(body, 1.0)
        assertNear(0.0, p100.poseFor("0").x.toDouble(), 1e-3)
        assertEquals(1f, p100.poseFor("a0").opacity)
        assertEquals(1f, p100.poseFor("a0").strokeDraw)
    }

    @Test
    fun midFlightForwardToReturnReversalMatchesUpstreamAtSameTimestamps() {
        val body = DuotoneBody(
            key = "square",
            layers = emptyList(),
            moves = mapOf(
                "0" to DuotoneMove(x = listOf(1f, 3f, 2f, 2f, 0f)),
                "a0" to DuotoneMove(
                    a = listOf(1f, 1f),
                    w = listOf(0f, 1f),
                    rest = DuotoneRestPose(a = 0f, w = 0f),
                ),
            ),
        )

        val engine = DuotoneMotionEngine(body)
        assertEquals(920, engine.forwardDurationMs)
        assertEquals(DUOTONE_BACK_MS, engine.returnDurationMs)
        assertFalse(engine.hovered)
        assertFalse(engine.isAnimating)

        // Hover-only part starts hidden at rest
        assertEquals(0f, engine.currentPoseProvider().poseFor("a0").opacity)
        assertEquals(0f, engine.currentPoseProvider().poseFor("a0").strokeDraw)

        // Start forward at t = 0
        engine.setHover(true, nowMs = 0.0)
        assertTrue(engine.hovered)
        assertTrue(engine.isMovingForward)

        // Advance to 50% of forward (t = 460ms)
        assertTrue(engine.step(460.0))
        val midPose = engine.currentPoseProvider()
        assertNear(2.5, midPose.poseFor("0").x.toDouble(), 1e-3, "mid x")
        assertEquals(1f, midPose.poseFor("a0").opacity)
        assertEquals(0f, midPose.poseFor("a0").strokeDraw)

        // Reverse at exact t = 460ms
        engine.setHover(false, nowMs = 460.0)
        assertFalse(engine.hovered)
        assertTrue(engine.isReturning)

        // At reversal instant (frac = 0): zero jump!
        assertTrue(engine.step(460.0))
        val rev0 = engine.currentPoseProvider()
        assertNear(2.5, rev0.poseFor("0").x.toDouble(), 1e-3, "rev0 x continuity")
        assertEquals(1f, rev0.poseFor("a0").opacity)

        // Return 30% (t = 460 + 108 = 568ms)
        assertTrue(engine.step(568.0))
        val rev30 = engine.currentPoseProvider()
        assertNear(0.861, rev30.poseFor("0").x.toDouble(), 2e-3, "rev30 x")
        assertNear(0.345, rev30.poseFor("a0").opacity.toDouble(), 2e-3, "rev30 a")
        assertEquals(0f, rev30.poseFor("a0").strokeDraw)

        // Return 60% (t = 460 + 216 = 676ms)
        assertTrue(engine.step(676.0))
        val rev60 = engine.currentPoseProvider()
        assertNear(0.166, rev60.poseFor("0").x.toDouble(), 2e-3, "rev60 x")
        assertNear(0.066, rev60.poseFor("a0").opacity.toDouble(), 2e-3, "rev60 a")

        // Return 100% (t = 460 + 360 = 820ms): back at rest and stopped
        assertFalse(engine.step(820.0))
        assertFalse(engine.isAnimating)
        val rev100 = engine.currentPoseProvider()
        assertNear(0.0, rev100.poseFor("0").x.toDouble(), 1e-4, "rev100 x")
        assertEquals(0f, rev100.poseFor("a0").opacity)
        assertEquals(0f, rev100.poseFor("a0").strokeDraw)
    }

    @Test
    fun returnDoesNotReplayIntermediateKeyframesAndReturnToForwardIsContinuous() {
        val body = DuotoneBody(
            key = "square",
            layers = emptyList(),
            moves = mapOf("0" to DuotoneMove(y = listOf(-4f, 4f, 2f))),
        )
        val engine = DuotoneMotionEngine(body)
        val dur = engine.forwardDurationMs.toDouble() // 480 + 220 = 700ms

        // Reach held pose (y = 2)
        engine.setHover(true, nowMs = 0.0)
        assertFalse(engine.step(dur))
        assertNear(2.0, engine.currentPoseProvider().poseFor("0").y.toDouble(), 1e-3)

        // Start return at t = 1000ms: must go monotonically from 2 -> 0 without dipping to -4 or jumping to 4
        engine.setHover(false, nowMs = 1000.0)
        var prevY = 2.0
        for (pct in listOf(0.1, 0.25, 0.5, 0.75, 1.0)) {
            engine.step(1000.0 + DUOTONE_BACK_MS * pct)
            val y = engine.currentPoseProvider().poseFor("0").y.toDouble()
            assertTrue(y in -1e-6..(prevY + 1e-6), "Return must decrease monotonically toward 0: prev=$prevY cur=$y")
            prevY = y
        }
        assertNear(0.0, prevY, 1e-4)

        // Return-to-forward mid-flight reversal continuity
        engine.setHover(true, nowMs = 2000.0, instant = true)
        engine.setHover(false, nowMs = 2100.0)
        engine.step(2100.0 + 180.0) // 50% of return
        val yAtInterrupt = engine.currentPoseProvider().poseFor("0").y.toDouble()
        assertTrue(yAtInterrupt > 0.0 && yAtInterrupt < 2.0)

        engine.setHover(true, nowMs = 2280.0)
        engine.step(2280.0) // exact reversal instant
        assertNear(yAtInterrupt, engine.currentPoseProvider().poseFor("0").y.toDouble(), 1e-4, "return->forward continuity")
    }

    @Test
    fun instantSnapAndReducedMotion() {
        val body = DuotoneBody(
            key = "square",
            layers = emptyList(),
            moves = mapOf(
                "all" to DuotoneMove(x = listOf(2f), a = listOf(0.5f)),
                "badge" to DuotoneMove(r = listOf(90f), ox = 12f, oy = 12f),
            ),
        )
        val engine = DuotoneMotionEngine(body)
        engine.setHover(true, nowMs = 0.0, instant = true)
        assertFalse(engine.isAnimating)
        assertTrue(engine.hovered)
        assertNear(2.0, engine.currentPoseProvider().poseFor("all").x.toDouble(), 1e-4)
        assertNear(0.5, engine.currentPoseProvider().poseFor("all").opacity.toDouble(), 1e-3)
        assertNear(90.0, engine.currentPoseProvider().poseFor("badge").r.toDouble(), 1e-4)

        // Mid-flight snapTo
        engine.setHover(false, nowMs = 100.0, instant = false)
        assertTrue(engine.isAnimating)
        engine.snapTo(false)
        assertFalse(engine.isAnimating)
        assertNear(0.0, engine.currentPoseProvider().poseFor("all").x.toDouble(), 1e-4)
        assertNear(1.0, engine.currentPoseProvider().poseFor("all").opacity.toDouble(), 1e-3)
        assertNear(0.0, engine.currentPoseProvider().poseFor("badge").r.toDouble(), 1e-4)
    }

    @Test
    fun strokeDrawHidesBelowOnePercentThreshold() {
        val body = DuotoneBody(
            key = "square",
            layers = emptyList(),
            moves = mapOf("0" to DuotoneMove(w = listOf(0f, 1f))),
        )
        val engine = DuotoneMotionEngine(body)
        // At rest: w = 1 -> visible
        assertEquals(1f, engine.currentPoseProvider().poseFor("0").strokeDraw)

        engine.setHover(true, nowMs = 0.0)
        // At q = 0.5, w hits 0.0 -> must be hidden (strokeDraw = 0f < 0.01f)
        engine.step(engine.forwardDurationMs * 0.5)
        assertEquals(0f, engine.currentPoseProvider().poseFor("0").strokeDraw)

        // At q = 1.0, w is back to 1.0
        engine.step(engine.forwardDurationMs.toDouble())
        assertEquals(1f, engine.currentPoseProvider().poseFor("0").strokeDraw)
    }
}
