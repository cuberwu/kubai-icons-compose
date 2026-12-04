package io.github.cuberwu.kubai.icons

import io.github.cuberwu.kubai.icons.motion.LineMotionController
import io.github.cuberwu.kubai.icons.motion.LineMotionEngine
import io.github.cuberwu.kubai.icons.render.normalizeLineStroke
import io.github.cuberwu.kubai.icons.render.resolveLineVariant
import io.github.cuberwu.kubai.icons.render.selectLineSnapshot
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LineMotionTest {
    private fun assertClose(expected: Double, actual: Double, eps: Double = 1e-6, msg: String = "") {
        assertTrue(
            abs(expected - actual) <= eps,
            "$msg Expected $expected ± $eps, got $actual",
        )
    }

    private fun simpleSnap(key: String = "a", d: String = "M4 12L20 12", ghost: Boolean = false): LineSnapshot =
        LineSnapshot(
            o = listOf(LineLayer(key = key, d = d, part = "#0", ghost = ghost)),
            f = listOf(LineLayer(key = key, d = d, part = "#0", ghost = ghost)),
        )

    private fun bodyWith(
        fx: List<LineFx>,
        w15: LineSnapshot = simpleSnap(),
        w20: LineSnapshot = simpleSnap(),
        w25: LineSnapshot = simpleSnap(),
    ): LineBody = LineBody(
        w = LineWeights(w15 = w15, w20 = w20, w25 = w25),
        fx = fx,
    )

    @Test
    fun strokeNormalizationAndSnapshotSelectionMatchesUpstreamJsTieBreaking() {
        assertEquals(2f, normalizeLineStroke(0f))
        assertEquals(2f, normalizeLineStroke(-1.5f))
        assertEquals(2f, normalizeLineStroke(Float.NaN))
        assertEquals(2f, normalizeLineStroke(Float.POSITIVE_INFINITY))
        assertEquals(1.25f, normalizeLineStroke(1.25f))
        assertEquals(1.75f, normalizeLineStroke(1.75f))
        assertEquals(3f, normalizeLineStroke(3f))

        val s15 = simpleSnap("w15")
        val s20 = simpleSnap("w20")
        val s25 = simpleSnap("w25")
        val body = bodyWith(emptyList(), w15 = s15, w20 = s20, w25 = s25)

        // Exact upstream JS Object.keys(def.w) = ['2', '1.5', '2.5'] tie-breaking:
        assertEquals("w15", selectLineSnapshot(body, 1.0f).o[0].key)
        assertEquals("w15", selectLineSnapshot(body, 1.25f).o[0].key)
        assertEquals("w15", selectLineSnapshot(body, 1.5f).o[0].key)
        assertEquals("w20", selectLineSnapshot(body, 1.75f).o[0].key) // tie -> 2 wins
        assertEquals("w20", selectLineSnapshot(body, 2.0f).o[0].key)
        assertEquals("w20", selectLineSnapshot(body, 2.25f).o[0].key) // tie -> 2 wins
        assertEquals("w25", selectLineSnapshot(body, 2.5f).o[0].key)
        assertEquals("w25", selectLineSnapshot(body, 3.0f).o[0].key)

        // Variant fallback matches lineVariant()
        assertEquals(KubaiVariant.OUTLINE, resolveLineVariant(null))
        assertEquals(KubaiVariant.OUTLINE, resolveLineVariant(KubaiVariant.COLOR))
        assertEquals(KubaiVariant.OUTLINE, resolveLineVariant(KubaiVariant.SOFT))
        assertEquals(KubaiVariant.LINE_DUO, resolveLineVariant(KubaiVariant.LINE_DUO))
        assertEquals(KubaiVariant.FILL, resolveLineVariant(KubaiVariant.FILL))
        assertEquals(KubaiVariant.SOLID_TINT, resolveLineVariant(KubaiVariant.SOLID_TINT))
    }

    @Test
    fun springsAndScalePathMatchUpstreamLineMotionJs() {
        assertClose(0.6391821925523941, LineMotionEngine.impulse(0.2))
        assertClose(-0.04059797197521736, LineMotionEngine.settle(0.2))
        assertEquals(0.0, LineMotionEngine.impulse(0.0))
        assertEquals(1.0, LineMotionEngine.settle(0.0))

        assertEquals(
            "M15 21V5A1 2 0 0 0 14 3H10",
            LineMotionEngine.scalePath("M6 21V5A2 2 0 0 1 8 3H16", -0.5, 1.0, 12.0, 12.0),
        )
        assertEquals(
            "M11 13l2 -3h1v2a1 1.5 0 1 1 2 0z",
            LineMotionEngine.scalePath("M10 10l4 6h2v-4a2 3 0 1 0 4 0z", 0.5, -0.5, 12.0, 12.0),
        )
    }

    @Test
    fun allFourteenEffectsMatchUpstreamGoldenValues() {
        // 1. bounce (up + stagger)
        val bounceSpec = LineFx(t = LineFxType.BOUNCE, amp = 1.4f, by = true, stagger = 90f)
        assertEquals(900.0, LineMotionEngine.effectLengthMs(bounceSpec, 3))
        val bouncePose = LineMotionEngine.evalEffectPose(bounceSpec, 180.0, 1, 3)
        assertClose(-0.5196882607798231, bouncePose.y!!)
        assertClose(1.0200699478015058, bouncePose.sy!!)
        assertClose(1.0, bouncePose.sx!!)

        // 1b. bounce (down)
        val bounceDown = LineFx(t = LineFxType.BOUNCE, dir = "down", amp = 1.6f)
        assertEquals(720.0, LineMotionEngine.effectLengthMs(bounceDown, 1))
        val bdPose = LineMotionEngine.evalEffectPose(bounceDown, 200.0, 0, 1)
        assertClose(1.52791434470522, bdPose.y!!)
        assertClose(1.0058855632546815, bdPose.sy!!)

        // 2. beat
        val beatSpec = LineFx(t = LineFxType.BEAT, amp = 0.22f)
        assertEquals(760.0, LineMotionEngine.effectLengthMs(beatSpec, 1))
        assertClose(1.22, LineMotionEngine.evalEffectPose(beatSpec, 100.0, 0, 1).s!!)
        val beat2 = LineFx(t = LineFxType.BEAT, amp = 0.12f)
        assertClose(1.0759787137637478, LineMotionEngine.evalEffectPose(beat2, 320.0, 0, 1).s!!)

        // 3. wiggle
        val wiggleSpec = LineFx(t = LineFxType.WIGGLE, deg = 7f, hz = 5f, delay = 50f)
        assertEquals(1050.0, LineMotionEngine.effectLengthMs(wiggleSpec, 1))
        assertClose(-4.079237766617927, LineMotionEngine.evalEffectPose(wiggleSpec, 200.0, 0, 1).r!!)

        // 4. shake
        val shakeSpec = LineFx(t = LineFxType.SHAKE, x = listOf(0.8f), ms = 520f)
        assertEquals(520.0, LineMotionEngine.effectLengthMs(shakeSpec, 1))
        assertClose(-0.565685424949238, LineMotionEngine.evalEffectPose(shakeSpec, 130.0, 0, 1).x!!)

        // 5. rotate (big with dip + small)
        val rotBig = LineFx(t = LineFxType.ROTATE, deg = 360f, dip = 0.1f)
        assertEquals(1050.0, LineMotionEngine.effectLengthMs(rotBig, 1))
        val rotBigPose = LineMotionEngine.evalEffectPose(rotBig, 300.0, 0, 1)
        assertClose(319.4370626517285, rotBigPose.r!!)
        assertClose(0.9, rotBigPose.s!!)

        val rotSmall = LineFx(t = LineFxType.ROTATE, deg = 90f)
        assertEquals(820.0, LineMotionEngine.effectLengthMs(rotSmall, 1))
        assertClose(101.0034245502447, LineMotionEngine.evalEffectPose(rotSmall, 250.0, 0, 1).r!!)

        // 6. flip
        val flipSpec = LineFx(t = LineFxType.FLIP, turns = 1f)
        assertEquals(820.0, LineMotionEngine.effectLengthMs(flipSpec, 1))
        assertClose(0.9238795325112867, LineMotionEngine.evalEffectPose(flipSpec, 205.0, 0, 1).sx!!)

        // 7. orbit
        val orbitSpec = LineFx(t = LineFxType.ORBIT, orbitR = 0.9f, turns = 1f)
        assertEquals(700.0, LineMotionEngine.effectLengthMs(orbitSpec, 1))
        val orbitPose = LineMotionEngine.evalEffectPose(orbitSpec, 250.0, 0, 1)
        assertClose(0.8196001592844702, orbitPose.x!!)
        assertClose(-0.4753553841614876, orbitPose.y!!)

        // 8. draw
        val drawSpec = LineFx(t = LineFxType.DRAW, stagger = 150f)
        assertEquals(570.0, LineMotionEngine.effectLengthMs(drawSpec, 2))
        assertClose(0.7782657821839918, LineMotionEngine.evalEffectPose(drawSpec, 300.0, 1, 2).w!!)

        // 9. variable (cumulative & iterative)
        val varCum = LineFx(t = LineFxType.VARIABLE, mode = "cumulative", step = 160f)
        assertEquals(1060.0, LineMotionEngine.effectLengthMs(varCum, 3))
        assertClose(0.6875, LineMotionEngine.evalEffectPose(varCum, 350.0, 1, 3).a!!)

        val varIter = LineFx(t = LineFxType.VARIABLE, mode = "iterative", step = 180f)
        assertEquals(940.0, LineMotionEngine.effectLengthMs(varIter, 2))
        assertClose(1.0, LineMotionEngine.evalEffectPose(varIter, 420.0, 1, 2).a!!)

        // 10. from
        val fromSpec = LineFx(t = LineFxType.FROM, x = listOf(-4f), a = listOf(0f), delay = 40f, by = true, stagger = 80f)
        assertEquals(880.0, LineMotionEngine.effectLengthMs(fromSpec, 2))
        val fromPose = LineMotionEngine.evalEffectPose(fromSpec, 200.0, 1, 2)
        assertClose(-2.456741256684512, fromPose.x!!)
        assertClose(0.8285322359396433, fromPose.a!!)

        // 11. keys (same-direction stretch + ghost + settle home)
        val keysStretch = LineFx(t = LineFxType.KEYS, x = listOf(1f, 3f, 2f), a = listOf(0.5f, 1f), ghost = true)
        assertEquals(910.0, LineMotionEngine.effectLengthMs(keysStretch, 1))
        val ksPose = LineMotionEngine.evalEffectPose(keysStretch, 180.0, 0, 1)
        assertClose(2.7284804800720783, ksPose.x!!)
        assertClose(0.746780678118811, ksPose.a!!)

        val keysHome = LineFx(t = LineFxType.KEYS, y = listOf(1.2f, -0.3f), ms = 300f)
        assertEquals(720.0, LineMotionEngine.effectLengthMs(keysHome, 1))
        assertClose(-0.046981762670611625, LineMotionEngine.evalEffectPose(keysHome, 450.0, 0, 1).y!!)

        // 12. turn
        val turnSpec = LineFx(
            t = LineFxType.TURN,
            at = listOf(-30.74f, 30.74f, -92.22f),
            step = 61.48f,
            ms = 900f,
            edge0 = 66f,
            edge1 = 90f,
        )
        assertEquals(900.0, LineMotionEngine.effectLengthMs(turnSpec, 3))
        val turnPose = LineMotionEngine.evalEffectPose(turnSpec, 450.0, 0, 3)
        assertClose(0.0, turnPose.gx!!, eps = 1e-5)
        assertClose(1.0, turnPose.a!!)

        // 13. leaf
        val leafSpec = LineFx(t = LineFxType.LEAF, ms = 560f, stagger = 220f)
        assertEquals(780.0, LineMotionEngine.effectLengthMs(leafSpec, 2))
        val leafPose = LineMotionEngine.evalEffectPose(leafSpec, 380.0, 1, 2)
        assertClose(0.9573547875816686, leafPose.gx!!)
        assertClose(1.0, leafPose.a!!)

        // 14. scan
        val scanSpec = LineFx(t = LineFxType.SCAN, axis = "y", y0 = 5f, y1 = 19f)
        assertEquals(1240.0, LineMotionEngine.effectLengthMs(scanSpec, 2))
        val scanBar = LineMotionEngine.evalEffectPose(scanSpec, 200.0, 0, 2)
        assertClose(2.397386372976083, scanBar.y!!)
        assertClose(1.0, scanBar.a!!)
        val scanPic = LineMotionEngine.evalEffectPose(scanSpec, 800.0, 1, 2)
        assertClose(6.578696474069204, scanPic.clipY!!)
    }

    @Test
    fun drawEffectConvertsToFadeAndScaleInFillVariant() {
        val body = bodyWith(
            fx = listOf(LineFx(t = LineFxType.DRAW, on = listOf(listOf("a")))),
        )
        val outlinePlan = LineMotionEngine.buildPlan(body, KubaiVariant.OUTLINE, 2f)
        val fillPlan = LineMotionEngine.buildPlan(body, KubaiVariant.FILL, 2f)

        val outlinePose = outlinePlan.evaluateAtElapsedMs(100.0).poseFor("a")
        val outlineStrokeDraw = outlinePose.strokeDraw
        assertTrue(outlineStrokeDraw != null && outlineStrokeDraw > 0f && outlineStrokeDraw < 1f)
        assertEquals(1.0, outlinePose.s)
        assertEquals(1f, outlinePose.opacity)

        val fillPose = fillPlan.evaluateAtElapsedMs(100.0).poseFor("a")
        assertNull(fillPose.strokeDraw)
        val expectedW = LineMotionEngine.easeOut(100.0 / 380.0)
        assertClose(LineMotionEngine.round3(expectedW), fillPose.opacity.toDouble(), eps = 1e-3)
        assertClose(0.7 + 0.3 * expectedW, fillPose.s, eps = 1e-6)
    }

    @Test
    fun fillOverrideClearsAlphaChannelLikeDoorIcon() {
        val snap = LineSnapshot(
            o = listOf(
                LineLayer(key = "leaf", d = "M6 21V3H18V21", part = "#0"),
                LineLayer(key = "swing", d = "M6 21V3H18V21", part = "#1", ghost = true),
            ),
            f = listOf(
                LineLayer(key = "leaf", d = "M6 3H18V21H6Z", k = LineLayerKind.SHELL, part = "#0"),
            ),
        )
        val body = bodyWith(
            fx = listOf(
                LineFx(
                    t = LineFxType.KEYS,
                    on = listOf(listOf("swing")),
                    ox = 6f,
                    oy = 12f,
                    gx = listOf(0.35f, 0.35f, 1.03f),
                    a = listOf(1f),
                    fill = LineFxFillOverride(on = listOf(listOf("leaf")), clearA = true),
                ),
            ),
            w15 = snap,
            w20 = snap,
            w25 = snap,
        )

        val outlinePlan = LineMotionEngine.buildPlan(body, KubaiVariant.OUTLINE, 2f)
        assertEquals(0f, outlinePlan.restPoseProvider().poseFor("swing").opacity)
        assertEquals(1f, outlinePlan.evaluateAtElapsedMs(200.0).poseFor("swing").opacity)

        val fillPlan = LineMotionEngine.buildPlan(body, KubaiVariant.FILL, 2f)
        val fillPose = fillPlan.evaluateAtElapsedMs(200.0).poseFor("leaf")
        assertEquals(1f, fillPose.opacity)
        assertTrue(fillPose.gx < 0.9)
    }

    @Test
    fun nonLoopingControllerFinishesOnHoverFalseAndRestartsOnRetrigger() {
        val body = bodyWith(
            fx = listOf(LineFx(t = LineFxType.SHAKE, on = listOf(listOf("a")), x = listOf(1f), ms = 520f)),
        )
        val plan = LineMotionEngine.buildPlan(body, KubaiVariant.OUTLINE, 2f)
        val ctl = LineMotionController(plan)

        assertFalse(ctl.isRunning)
        assertEquals(0.0, ctl.sampleAt(0.0).poseFor("a").x)

        // hover false -> true starts playback
        ctl.setHover(true, nowMs = 100.0)
        assertTrue(ctl.isRunning)
        assertNotEquals(0.0, ctl.sampleAt(230.0).poseFor("a").x)

        // hover true -> false mid-play does NOTHING; continues playing to completion
        ctl.setHover(false, nowMs = 250.0)
        assertTrue(ctl.isRunning)
        val at300 = ctl.sampleAt(300.0).poseFor("a")
        val expectedAt200Elapsed = plan.evaluateAtElapsedMs(200.0).poseFor("a")
        assertClose(expectedAt200Elapsed.x, at300.x)

        // Retrigger mid-play restarts from t = 0
        ctl.setHover(true, nowMs = 350.0)
        assertTrue(ctl.isRunning)
        val afterRestart = ctl.sampleAt(480.0).poseFor("a") // 130ms elapsed since restart
        val expectedAt130 = plan.evaluateAtElapsedMs(130.0).poseFor("a")
        assertClose(expectedAt130.x, afterRestart.x)

        // Completes cleanly at 350 + 520 = 870ms and returns to rest
        val atEnd = ctl.sampleAt(870.0).poseFor("a")
        assertFalse(ctl.isRunning)
        assertEquals(0.0, atEnd.x)
    }

    @Test
    fun loopingControllerLoopsWhileHoveredIgnoresRetriggerAndFinishesCurrentCycleOnHoverFalse() {
        val body = bodyWith(
            fx = listOf(
                LineFx(
                    t = LineFxType.VARIABLE,
                    on = listOf(listOf("a"), listOf("b")),
                    mode = "cumulative",
                    step = 160f,
                ),
            ),
        )
        val plan = LineMotionEngine.buildPlan(body, KubaiVariant.OUTLINE, 2f)
        assertTrue(plan.loops)
        assertEquals(900.0, plan.spanMs) // 120 + 2 * 160 + 460

        val ctl = LineMotionController(plan)
        ctl.setHover(true, nowMs = 0.0)
        assertTrue(ctl.isRunning)

        // Cycle 1 mid-point
        val c1 = ctl.sampleAt(300.0).poseFor("b")
        assertClose(plan.evaluateAtElapsedMs(300.0).poseFor("b").opacity.toDouble(), c1.opacity.toDouble())

        // Retrigger via play() while running MUST be ignored (no restart!)
        ctl.play(nowMs = 350.0)
        val stillC1 = ctl.sampleAt(400.0).poseFor("b")
        assertClose(plan.evaluateAtElapsedMs(400.0).poseFor("b").opacity.toDouble(), stillC1.opacity.toDouble())

        // Cycle 2 continues smoothly while hover == true
        val c2 = ctl.sampleAt(1200.0).poseFor("b")
        assertTrue(ctl.isRunning)
        assertClose(plan.evaluateAtElapsedMs(300.0).poseFor("b").opacity.toDouble(), c2.opacity.toDouble())

        // Hover turns false mid-cycle-2 at t = 1300ms -> must finish cycle 2 at 1800ms!
        ctl.setHover(false, nowMs = 1300.0)
        assertEquals(1800.0, ctl.stopAtElapsedMs)
        assertTrue(ctl.isRunning)

        // Still running at 1650ms inside cycle 2
        val midRemainder = ctl.sampleAt(1650.0).poseFor("b")
        assertTrue(ctl.isRunning)
        assertClose(plan.evaluateAtElapsedMs(1650.0).poseFor("b").opacity.toDouble(), midRemainder.opacity.toDouble())

        // Stops at rest once cycle 2 completes (1800ms)
        val afterCycle2 = ctl.sampleAt(1800.0).poseFor("b")
        assertFalse(ctl.isRunning)
        assertEquals(1f, afterCycle2.opacity)

        // One-shot play() while hover == false plays exactly 1 cycle (900ms) and stops at rest
        ctl.play(nowMs = 2000.0)
        assertTrue(ctl.isRunning)
        assertEquals(900.0, ctl.stopAtElapsedMs)
        assertTrue(ctl.sampleAt(2300.0).poseFor("b").opacity < 1f)
        assertTrue(ctl.isRunning)
        val afterOneShot = ctl.sampleAt(2900.0).poseFor("b")
        assertFalse(ctl.isRunning)
        assertEquals(1f, afterOneShot.opacity)
    }

    @Test
    fun reducedMotionPreventsLinePlayback() {
        val body = bodyWith(
            fx = listOf(LineFx(t = LineFxType.BOUNCE, on = listOf(listOf("a")))),
        )
        val plan = LineMotionEngine.buildPlan(body, KubaiVariant.OUTLINE, 2f)
        val ctl = LineMotionController(plan, reducedMotion = true)
        ctl.setHover(true, nowMs = 0.0)
        assertFalse(ctl.isRunning)
        assertEquals(0.0, ctl.sampleAt(150.0).poseFor("a").y)
        ctl.play(nowMs = 200.0)
        assertFalse(ctl.isRunning)
    }

    @Test
    fun folderFrontGyBendCoexistsWithAllBounceAt100ms150ms300ms() {
        // Exact upstream icons-line/folder.json fx definition (PR #185):
        // front keys gy=[0.5] about (12, 19) for ms=300, followed by all bounce amp=0.5 about (12, 20).
        val snap = LineSnapshot(
            o = listOf(
                LineLayer(key = "folder", d = "M3 7.7L21 7.7L21 19L3 19Z", k = LineLayerKind.SHELL, part = "#0", tint = true),
                LineLayer(key = "front", d = "M7.4 12L16.6 12", k = LineLayerKind.LINE, part = "#1", lit = true),
            ),
            f = listOf(
                LineLayer(key = "folder", d = "M3 7.7L21 7.7L21 19L3 19Z", k = LineLayerKind.SHELL, part = "#0"),
            ),
        )
        val body = bodyWith(
            fx = listOf(
                LineFx(
                    t = LineFxType.KEYS,
                    on = listOf(listOf("front")),
                    ox = 12f,
                    oy = 19f,
                    gy = listOf(0.5f),
                    ms = 300f,
                ),
                LineFx(
                    t = LineFxType.BOUNCE,
                    on = listOf(listOf("all")),
                    ox = 12f,
                    oy = 20f,
                    amp = 0.5f,
                ),
            ),
            w15 = snap,
            w20 = snap,
            w25 = snap,
        )

        for (variant in listOf(KubaiVariant.OUTLINE, KubaiVariant.LINE_DUO, KubaiVariant.SOLID_TINT)) {
            val plan = LineMotionEngine.buildPlan(body, variant, 2f)
            assertEquals(720.0, plan.spanMs)

            for (tMs in listOf(100.0, 150.0, 300.0)) {
                val poses = plan.evaluateAtElapsedMs(tMs)
                val front = poses.poseFor("front")
                val all = poses.poseFor("all")
                val folder = poses.poseFor("folder")

                // front keeps its own gy shrink about (12, 19) and is NOT reset to 1.0 by `all`!
                assertTrue(front.isBent, "$variant @ ${tMs}ms: front must remain bent")
                assertTrue(front.gy < 0.99, "$variant @ ${tMs}ms: expected front.gy < 0.99, got ${front.gy}")
                assertEquals(12.0, front.ox)
                assertEquals(19.0, front.oy)
                val expectedGy = LineMotionEngine.evalEffectPose(body.fx[0], tMs, 0, 1).gy!!
                assertClose(expectedGy, front.gy, eps = 1e-6, msg = "$variant @ ${tMs}ms front.gy")

                // `all` bounce stays active simultaneously
                assertFalse(all.isBent)
                assertTrue(abs(all.y) > 1e-4 || abs(all.sy - 1.0) > 1e-4, "$variant @ ${tMs}ms: all bounce must be active")
                assertEquals(12.0, all.ox)
                assertEquals(20.0, all.oy)

                // Unbent sibling layer remains unbent when `all` is not bent
                assertFalse(folder.isBent)
            }
        }
    }

    @Test
    fun allBendAppliesToUnbentNormalLayersIncludingUntargetedButNotSelfBentOrMaskLayers() {
        val snap = LineSnapshot(
            o = listOf(
                LineLayer(key = "bentChild", d = "M4 8L20 8", part = "#0"),
                LineLayer(key = "movedChild", d = "M4 12L20 12", part = "#1"),
                LineLayer(key = "plainLayer", d = "M4 16L20 16", part = "#2"),
            ),
            f = listOf(
                LineLayer(key = "bentChild", d = "M4 8L20 8", part = "#0"),
            ),
        )
        val body = bodyWith(
            fx = listOf(
                LineFx(t = LineFxType.KEYS, on = listOf(listOf("bentChild")), ox = 12f, oy = 19f, gy = listOf(0.5f), ms = 300f),
                LineFx(t = LineFxType.SHAKE, on = listOf(listOf("movedChild")), x = listOf(1.5f), ms = 520f),
                LineFx(t = LineFxType.KEYS, on = listOf(listOf("all")), ox = 6f, oy = 10f, gx = listOf(0.6f), ms = 300f),
            ),
            w15 = snap,
            w20 = snap,
            w25 = snap,
        )
        val plan = LineMotionEngine.buildPlan(body, KubaiVariant.OUTLINE, 2f)
        val provider = plan.evaluateAtElapsedMs(150.0)
        val all = provider.poseFor("all")
        assertTrue(all.isBent)
        assertTrue(all.gx < 0.9)

        // Child with its own bend preserves its own gx/gy/ox/oy
        val bentChild = provider.poseFor("bentChild")
        assertClose(1.0, bentChild.gx)
        assertTrue(bentChild.gy < 0.9)
        assertEquals(12.0, bentChild.ox)
        assertEquals(19.0, bentChild.oy)

        // Unbent targeted child inherits `all`'s bend
        val movedChild = provider.poseFor("movedChild")
        assertClose(all.gx, movedChild.gx)
        assertClose(all.gy, movedChild.gy)
        assertEquals(6.0, movedChild.ox)
        assertEquals(10.0, movedChild.oy)

        // Untargeted normal layer (not in targetNames) also inherits `all`'s bend
        val plain = provider.poseFor("plainLayer")
        assertClose(all.gx, plain.gx)
        assertClose(all.gy, plain.gy)
        assertEquals(6.0, plain.ox)
        assertEquals(10.0, plain.oy)

        // Mask lookup does NOT inherit `all`'s bend (masks live in <defs> outside <g data-l="all">)
        val maskAware = provider as io.github.cuberwu.kubai.icons.motion.MaskAwareLinePoseProvider
        assertFalse(maskAware.poseForMask("movedChild").isBent)
        assertFalse(maskAware.poseForMask("plainLayer").isBent)
        assertTrue(maskAware.poseForMask("bentChild").isBent)
    }

    @Test
    fun evaluateAtProgressClampsNonFiniteAndMatchesElapsedMs() {
        val body = bodyWith(
            fx = listOf(LineFx(t = LineFxType.SHAKE, on = listOf(listOf("a")), x = listOf(2f), ms = 520f)),
        )
        val plan = LineMotionEngine.buildPlan(body, KubaiVariant.OUTLINE, 2f)
        assertEquals(0.0, plan.evaluateAtProgress(0f).poseFor("a").x)
        assertEquals(0.0, plan.evaluateAtProgress(-0.5f).poseFor("a").x)
        assertEquals(0.0, plan.evaluateAtProgress(Float.NaN).poseFor("a").x)
        assertEquals(0.0, plan.evaluateAtProgress(Float.POSITIVE_INFINITY).poseFor("a").x)
        assertEquals(0.0, plan.evaluateAtProgress(Float.NEGATIVE_INFINITY).poseFor("a").x)

        val mid = plan.evaluateAtProgress(0.25f).poseFor("a")
        val expectedMid = plan.evaluateAtElapsedMs(0.25 * plan.spanMs).poseFor("a")
        assertClose(expectedMid.x, mid.x)
        assertNotEquals(0.0, mid.x)

        // Non-looping progress >= 1f lands at rest (t == spanMs)
        assertEquals(0.0, plan.evaluateAtProgress(1f).poseFor("a").x)
        assertEquals(0.0, plan.evaluateAtProgress(1.5f).poseFor("a").x)
    }
}
