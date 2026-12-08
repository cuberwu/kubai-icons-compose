package io.github.cuberwu.kubai.icons

import io.github.cuberwu.kubai.icons.motion.LAYERED_DURATION_MS
import io.github.cuberwu.kubai.icons.motion.LAYERED_EASE
import io.github.cuberwu.kubai.icons.motion.LayeredChannelIndex
import io.github.cuberwu.kubai.icons.motion.LayeredMotionEngine
import io.github.cuberwu.kubai.icons.motion.evaluateLayeredStaticPose
import io.github.cuberwu.kubai.icons.motion.evaluateLayeredTrack
import io.github.cuberwu.kubai.icons.motion.layeredPoseIndex
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LayeredMotionTest {
    private fun assertApprox(expected: Float, actual: Float, tol: Float = 1e-4f, msg: String = "") {
        assertTrue(
            abs(expected - actual) <= tol,
            "Expected $expected ± $tol, got $actual. $msg",
        )
    }

    private fun buildLinearSlidingBody(): LayeredBody {
        // Synthetic 1-channel sliding icon: translates X from 0 to 10 following LAYERED_EASE(k)
        // on forward (0 -> 1) and from 10 to 0 following LAYERED_EASE(k) on return (1 -> 0).
        val steps = 16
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
                    x = 0f,
                    y = 0f,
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

    private fun buildBreakpointBody(): LayeredBody {
        // Channel 0 switches skeleton from "" (empty path) at k <= 0.5 to "ML" at k >= 0.5625 (breakpoint at interval 1).
        val times = floatArrayOf(0f, 0.5f, 0.5625f, 1f)
        return LayeredBody(
            nodes = listOf(
                LayeredNode.Path(
                    pathSkeleton = "",
                    pathNumbers = floatArrayOf(),
                    stroke = LayeredColor.Role(LayeredColorRole.EDGE_PRIMARY),
                    animId = 0,
                ),
            ),
            skeletons = listOf("", "ML"),
            channels = listOf(LayeredChannel(intArrayOf(0), LayeredAttr.D)),
            tracks = listOf(
                LayeredTrack(
                    fromPose = 0,
                    toPose = 1,
                    times = times,
                    breakpoints = intArrayOf(1),
                    channels = listOf(
                        LayeredChannelTrack(
                            channelIndex = 0,
                            skeletonId = -1,
                            skeletonIds = intArrayOf(0, 0, 1, 1),
                            offsets = intArrayOf(0, 0, 0, 4, 8),
                            values = floatArrayOf(1f, 2f, 3f, 4f, 5f, 6f, 7f, 8f),
                        ),
                    ),
                ),
                LayeredTrack(
                    fromPose = 1,
                    toPose = 0,
                    times = times,
                    breakpoints = intArrayOf(1),
                    channels = listOf(
                        LayeredChannelTrack(
                            channelIndex = 0,
                            skeletonId = -1,
                            skeletonIds = intArrayOf(1, 1, 0, 0),
                            offsets = intArrayOf(0, 4, 8, 8, 8),
                            values = floatArrayOf(5f, 6f, 7f, 8f, 1f, 2f, 3f, 4f),
                        ),
                    ),
                ),
            ),
        )
    }

    private fun buildReversibleBody(): LayeredBody {
        val times = floatArrayOf(0f, 1f)
        return LayeredBody(
            nodes = listOf(
                LayeredNode.Circle(cx = 15.5f, cy = 12.5f, r = 5f, animId = 0),
            ),
            skeletons = listOf(""),
            channels = listOf(LayeredChannel(intArrayOf(0), LayeredAttr.OPACITY)),
            tracks = listOf(
                LayeredTrack(
                    fromPose = 0,
                    toPose = 1,
                    reversible = true,
                    times = times,
                    channels = listOf(
                        LayeredChannelTrack(channelIndex = 0, skeletonId = 0, values = floatArrayOf(0f, 1f)),
                    ),
                ),
            ),
        )
    }

    private fun buildTapBody(): LayeredBody {
        // 4 poses: 0=(F,F)->0, 1=(T,F)->10, 2=(F,T)->20, 3=(T,T)->30
        val targets = floatArrayOf(0f, 10f, 20f, 30f)
        val times = floatArrayOf(0f, 1f)
        val tracks = mutableListOf<LayeredTrack>()
        for (from in 0..3) {
            for (to in 0..3) {
                if (from == to) continue
                tracks.add(
                    LayeredTrack(
                        fromPose = from,
                        toPose = to,
                        times = times,
                        channels = listOf(
                            LayeredChannelTrack(
                                channelIndex = 0,
                                skeletonId = 0,
                                values = floatArrayOf(targets[from], targets[to]),
                            ),
                        ),
                    ),
                )
            }
        }
        return LayeredBody(
            nodes = listOf(LayeredNode.Circle(cx = 0f, cy = 0f, r = 2f, animId = 0)),
            skeletons = listOf(""),
            channels = listOf(LayeredChannel(intArrayOf(0), LayeredAttr.CX)),
            tracks = tracks,
        )
    }

    @Test
    fun easeCurveMatchesUpstreamBezier() {
        assertEquals(0.0, LAYERED_EASE.transform(0.0))
        assertEquals(1.0, LAYERED_EASE.transform(1.0))
        assertTrue(abs(0.7648647197493043 - LAYERED_EASE.transform(0.25)) < 1e-12)
        assertTrue(abs(0.9613825939439035 - LAYERED_EASE.transform(0.50)) < 1e-12)
        assertTrue(abs(0.9968942176126774 - LAYERED_EASE.transform(0.75)) < 1e-12)
    }

    @Test
    fun chunkedFloatAndIntDecodersHandleWhitespaceAndMultipleChunks() {
        val f = layeredFloats("1 2.5 -3.25", "  0  4.75 ")
        assertEquals(5, f.size)
        assertEquals(1f, f[0])
        assertEquals(2.5f, f[1])
        assertEquals(-3.25f, f[2])
        assertEquals(0f, f[3])
        assertEquals(4.75f, f[4])

        val ints = layeredInts("0 1 2", "10 -1")
        assertEquals(listOf(0, 1, 2, 10, -1), ints.toList())
    }

    @Test
    fun decodeLayeredBodyRoundTripsStructureAndEscapedText() {
        // 1 gradient, 0 clips, 0 masks, 1 text node (with escaped pipe & Unicode), 1 skeleton, 1 channel, 1 track
        val spec = listOf(
            "1", "0", "0", "1", "1", "1", "1",
            // gradient: userSpace=1, 2 stops
            "1", "2", "K", "W",
            // text node: animId=0, clip=-1, mask=-1, trSkel="", hasOp=0, text="A\\|文", fontWeight=700, anchor=1, fill=R19, hasFillOp=0
            "t", "0", "-1", "-1", "", "0", "A\\|文", "700", "1", "R19", "0",
            // skeleton 0
            "",
            // channel 0: attr=OPACITY(2), 1 animId=0
            "2", "1", "0",
            // track 0->1: rev=1, 2 samples, 0 bp, 1 ct (ch=0, mode=1, skel=0, 2 vals)
            "0", "1", "1", "2", "0", "1", "0", "1", "0", "2",
        ).joinToString("|")
        val floats = "0 15 0 26 0 1 15.5 17.4 8.4 0 1 0 1"

        val body = decodeLayeredBody(spec, floats)
        assertEquals(1, body.gradients.size)
        assertTrue(body.gradients[0].userSpaceOnUse)
        assertEquals(2, body.gradients[0].stops.size)
        assertEquals(LayeredColor.Black, body.gradients[0].stops[0].color)
        assertEquals(LayeredColor.PureWhite, body.gradients[0].stops[1].color)

        val textNode = body.nodes[0] as LayeredNode.Text
        assertEquals("A|文", textNode.text)
        assertEquals(15.5f, textNode.x)
        assertEquals(17.4f, textNode.y)
        assertEquals(8.4f, textNode.fontSize)
        assertEquals(LayeredColor.Role(LayeredColorRole.WHITE_MARK), textNode.fill)

        val index = LayeredChannelIndex(body)
        assertEquals(0, index.channelOf(0, LayeredAttr.OPACITY))
        assertEquals(-1, index.channelOf(0, LayeredAttr.TRANSFORM))
    }

    @Test
    fun breakpointSwitchesImmediatelyWithoutCrossSkeletonInterpolation() {
        val body = buildBreakpointBody()
        val track = body.tracks[0]

        val beforeBp = evaluateLayeredTrack(body, track, k = 0.52f)
        assertEquals("", beforeBp.skeletons[0])
        assertEquals(0, beforeBp.values[0].size)

        val afterBp = evaluateLayeredTrack(body, track, k = 0.54f)
        assertEquals("ML", afterBp.skeletons[0])
        assertEquals(listOf(1f, 2f, 3f, 4f), afterBp.values[0].toList())

        val midAfter = evaluateLayeredTrack(body, track, k = (0.5625f + 1f) / 2f)
        assertEquals("ML", midAfter.skeletons[0])
        assertApprox(3f, midAfter.values[0][0])
        assertApprox(4f, midAfter.values[0][1])
        assertApprox(5f, midAfter.values[0][2])
        assertApprox(6f, midAfter.values[0][3])
    }

    @Test
    fun reversibleTrackPlaysBackwardWithoutDuplicateStorage() {
        val body = buildReversibleBody()
        val engine = LayeredMotionEngine(body, tap = false)

        engine.setHover(true, nowMs = 0.0)
        engine.step(LAYERED_DURATION_MS.toDouble())
        assertApprox(1f, engine.currentFrameSnapshot().values[0][0])
        assertFalse(engine.isAnimating)

        engine.setHover(false, nowMs = 1000.0)
        assertFalse(engine.isDecayingDelta)
        engine.step(1000.0 + LAYERED_DURATION_MS * 0.25)
        assertApprox(0.75f, engine.currentFrameSnapshot().values[0][0])
        engine.step(1000.0 + LAYERED_DURATION_MS.toDouble())
        assertApprox(0f, engine.currentFrameSnapshot().values[0][0])
        assertFalse(engine.isAnimating)
    }

    @Test
    fun uninterruptedForwardAndBackHaveZeroDelta() {
        val body = buildLinearSlidingBody()
        val engine = LayeredMotionEngine(body, tap = false)

        engine.setHover(true, nowMs = 0.0)
        assertFalse(engine.isDecayingDelta)
        assertTrue(engine.isMovingForward)

        engine.step(LAYERED_DURATION_MS * 0.5)
        assertApprox(10f * LAYERED_EASE.transform(0.5).toFloat(), engine.currentFrameSnapshot().values[0][0], tol = 0.02f)

        engine.step(LAYERED_DURATION_MS.toDouble())
        assertFalse(engine.isAnimating)
        assertApprox(10f, engine.currentFrameSnapshot().values[0][0])

        engine.setHover(false, nowMs = 1000.0)
        assertFalse(engine.isDecayingDelta)
        assertTrue(engine.isReturning)

        engine.step(1000.0 + LAYERED_DURATION_MS.toDouble())
        assertFalse(engine.isAnimating)
        assertApprox(0f, engine.currentFrameSnapshot().values[0][0])
    }

    @Test
    fun interruptionAtQuarterHalfThreeQuartersHasZeroJumpAndExactLanding() {
        val body = buildLinearSlidingBody()
        val restPose = evaluateLayeredStaticPose(body, 0).values[0][0]
        val hoverPose = evaluateLayeredStaticPose(body, 1).values[0][0]

        for (fraction in listOf(0.25, 0.50, 0.75)) {
            // 1. Interrupt forward -> return
            val engineFwd = LayeredMotionEngine(body, tap = false)
            engineFwd.setHover(true, nowMs = 0.0)
            val tInt = LAYERED_DURATION_MS * fraction
            engineFwd.step(tInt)
            val preReversalX = engineFwd.currentFrameSnapshot().values[0][0]

            engineFwd.setHover(false, nowMs = tInt)
            assertTrue(engineFwd.isDecayingDelta)
            val atReversalX = engineFwd.currentFrameSnapshot().values[0][0]
            assertApprox(preReversalX, atReversalX, tol = 1e-5f, msg = "Forward->Return jump at fraction=$fraction")

            // Mid-way through return: for linear motion, D17 delta formula equals exact interp(preReversalX, restPose, EASE(k))
            val kMid = 0.5
            engineFwd.step(tInt + LAYERED_DURATION_MS * kMid)
            val expectedMidX = preReversalX + (restPose - preReversalX) * LAYERED_EASE.transform(kMid).toFloat()
            assertApprox(expectedMidX, engineFwd.currentFrameSnapshot().values[0][0], tol = 0.02f)

            // Final landing at tInt + 460ms equals exact static rest pose
            engineFwd.step(tInt + LAYERED_DURATION_MS)
            assertFalse(engineFwd.isAnimating)
            assertFalse(engineFwd.isDecayingDelta)
            assertApprox(restPose, engineFwd.currentFrameSnapshot().values[0][0], tol = 1e-5f)

            // 2. Interrupt return -> forward
            val engineBack = LayeredMotionEngine(body, tap = false)
            engineBack.snapTo(nextHover = true)
            engineBack.setHover(false, nowMs = 1000.0)
            val tInt2 = 1000.0 + LAYERED_DURATION_MS * fraction
            engineBack.step(tInt2)
            val preRev2 = engineBack.currentFrameSnapshot().values[0][0]

            engineBack.setHover(true, nowMs = tInt2)
            assertTrue(engineBack.isDecayingDelta)
            val atRev2 = engineBack.currentFrameSnapshot().values[0][0]
            assertApprox(preRev2, atRev2, tol = 1e-5f, msg = "Return->Forward jump at fraction=$fraction")

            engineBack.step(tInt2 + LAYERED_DURATION_MS)
            assertFalse(engineBack.isAnimating)
            assertFalse(engineBack.isDecayingDelta)
            assertApprox(hoverPose, engineBack.currentFrameSnapshot().values[0][0], tol = 1e-5f)
        }
    }

    @Test
    fun interruptionAcrossDifferentSkeletonsSkipsDeltaCleanly() {
        val body = buildBreakpointBody()
        val engine = LayeredMotionEngine(body, tap = false)

        // Start 0 -> 1 where k=0.25 still has skeleton ""
        engine.setHover(true, nowMs = 0.0)
        val tInt = LAYERED_DURATION_MS * 0.25
        engine.step(tInt)
        assertEquals("", engine.currentFrameSnapshot().skeletons[0])

        // Interrupt to return 1 -> 0 whose k=0 starts with skeleton "ML": skeleton differs -> skip delta cleanly
        engine.setHover(false, nowMs = tInt)
        assertFalse(engine.isDecayingDelta)
        assertEquals("ML", engine.currentFrameSnapshot().skeletons[0])

        engine.step(tInt + LAYERED_DURATION_MS)
        assertFalse(engine.isAnimating)
        assertEquals("", engine.currentFrameSnapshot().skeletons[0])
    }

    @Test
    fun tapIconNavigatesAllFourPosesAndReducedMotionSnapsInstantly() {
        val body = buildTapBody()
        val engine = LayeredMotionEngine(body, tap = true)

        assertEquals(0, layeredPoseIndex(hover = false, active = false, tap = true))
        assertEquals(1, layeredPoseIndex(hover = true, active = false, tap = true))
        assertEquals(2, layeredPoseIndex(hover = false, active = true, tap = true))
        assertEquals(3, layeredPoseIndex(hover = true, active = true, tap = true))

        // (F,F) -> (T,F)
        engine.setTarget(nextHover = true, nextActive = false, nowMs = 0.0)
        engine.step(LAYERED_DURATION_MS.toDouble())
        assertApprox(10f, engine.currentFrameSnapshot().values[0][0])

        // (T,F) -> (T,T)
        engine.setTarget(nextHover = true, nextActive = true, nowMs = 500.0)
        engine.step(500.0 + LAYERED_DURATION_MS * 0.5)
        assertApprox(20f, engine.currentFrameSnapshot().values[0][0])
        engine.step(500.0 + LAYERED_DURATION_MS)
        assertApprox(30f, engine.currentFrameSnapshot().values[0][0])

        // Reduced motion snap mid-flight
        engine.setTarget(nextHover = false, nextActive = true, nowMs = 1000.0)
        engine.step(1100.0)
        assertTrue(engine.isAnimating)
        engine.snapTo(nextHover = false, nextActive = false)
        assertFalse(engine.isAnimating)
        assertFalse(engine.isDecayingDelta)
        assertApprox(0f, engine.currentFrameSnapshot().values[0][0])
    }
}
