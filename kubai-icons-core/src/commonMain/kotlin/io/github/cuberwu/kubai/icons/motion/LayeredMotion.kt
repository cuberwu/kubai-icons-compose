package io.github.cuberwu.kubai.icons.motion

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import io.github.cuberwu.kubai.icons.EMPTY_FLOAT_ARRAY
import io.github.cuberwu.kubai.icons.KubaiPlayHandle
import io.github.cuberwu.kubai.icons.LayeredAttr
import io.github.cuberwu.kubai.icons.LayeredBody
import io.github.cuberwu.kubai.icons.LayeredChannelTrack
import io.github.cuberwu.kubai.icons.LayeredTrack
import io.github.cuberwu.kubai.icons.platform.isReducedMotionEnabled
import kotlin.math.abs

/** Layered transition duration in milliseconds (`DURATION` in upstream `packages/core/src/motion.js`). */
const val LAYERED_DURATION_MS: Int = 460

/**
 * Exact layered easing curve `cubic-bezier(0.22, 1, 0.36, 1)`
 * (`EASE` in upstream `packages/core/src/motion.js`).
 */
val LAYERED_EASE: CubicBezierEasing = CubicBezierEasing(0.22, 1.0, 0.36, 1.0)

/**
 * Encodes `(hover, active)` into a compact pose index matching recorded track endpoints:
 * - Normal icons (`tap == false`): `0 = rest`, `1 = hovered`
 * - Tap icons (`tap == true`): `0 = (F,F)`, `1 = (T,F)`, `2 = (F,T)`, `3 = (T,T)`
 */
fun layeredPoseIndex(hover: Boolean, active: Boolean, tap: Boolean): Int =
    (if (hover) 1 else 0) or (if (tap && active) 2 else 0)

/**
 * Evaluated numeric state across all animated channels of a [LayeredBody] at one instant.
 */
class LayeredFrame(
    val skeletons: Array<String>,
    val values: Array<FloatArray>,
) {
    fun deepCopy(): LayeredFrame = LayeredFrame(
        skeletons = skeletons.copyOf(),
        values = Array(values.size) { i -> values[i].copyOf() },
    )

    companion object {
        val EMPTY: LayeredFrame = LayeredFrame(emptyArray(), emptyArray())
    }
}

/**
 * O(1) lookup table mapping `(animId, attr)` -> `channelIndex` (`-1` if static).
 */
@Stable
class LayeredChannelIndex(body: LayeredBody) {
    private val attrCount: Int = LayeredAttr.entries.size
    private val maxAnimId: Int
    private val table: IntArray

    init {
        var maxId = -1
        for (ch in body.channels) {
            for (id in ch.animIds) {
                if (id > maxId) maxId = id
            }
        }
        maxAnimId = maxId
        table = IntArray((maxAnimId + 1).coerceAtLeast(0) * attrCount) { -1 }
        for (c in body.channels.indices) {
            val ch = body.channels[c]
            val attrOrd = ch.attr.ordinal
            for (id in ch.animIds) {
                if (id >= 0) {
                    table[id * attrCount + attrOrd] = c
                }
            }
        }
    }

    fun channelOf(animId: Int, attr: LayeredAttr): Int {
        if (animId < 0 || animId > maxAnimId) return -1
        return table[animId * attrCount + attr.ordinal]
    }
}

internal data class ResolvedLayeredTrack(
    val track: LayeredTrack,
    val reversed: Boolean,
)

/**
 * Resolves the track transitioning from [fromPose] to [toPose], supporting reversible
 * tracks compressed by R8 Step 5 #2.
 */
internal fun findLayeredTrack(
    body: LayeredBody,
    fromPose: Int,
    toPose: Int,
): ResolvedLayeredTrack? {
    for (t in body.tracks) {
        if (t.fromPose == fromPose && t.toPose == toPose) {
            return ResolvedLayeredTrack(t, reversed = false)
        }
    }
    for (t in body.tracks) {
        if (t.fromPose == toPose && t.toPose == fromPose && t.reversible) {
            return ResolvedLayeredTrack(t, reversed = true)
        }
    }
    return null
}

/**
 * Evaluates a recorded [LayeredTrack] at normalized time [k] in `[0, 1]`:
 * - Reverses lookup (`t = 1 - k`) when [reversed] is `true`.
 * - Linearly interpolates numeric arrays between surrounding sample points.
 * - Switches immediately without interpolation across breakpoint intervals (R8, R9).
 */
fun evaluateLayeredTrack(
    body: LayeredBody,
    track: LayeredTrack,
    k: Float,
    reversed: Boolean = false,
): LayeredFrame {
    val channelCount = body.channels.size
    if (channelCount == 0) return LayeredFrame.EMPTY

    val t = if (reversed) (1f - k).coerceIn(0f, 1f) else k.coerceIn(0f, 1f)
    val times = track.times
    val sampleCount = times.size

    var exactIdx = -1
    var lo = 0
    var hi = 0
    var alpha = 0f

    if (sampleCount <= 1 || t <= times[0]) {
        exactIdx = 0
    } else if (t >= times[sampleCount - 1]) {
        exactIdx = sampleCount - 1
    } else {
        var l = 0
        var r = sampleCount - 1
        while (r - l > 1) {
            val mid = (l + r) ushr 1
            if (times[mid] <= t) l = mid else r = mid
        }
        val t0 = times[l]
        val t1 = times[l + 1]
        when {
            t == t0 -> exactIdx = l
            t == t1 -> exactIdx = l + 1
            isBreakpointInterval(track.breakpoints, l) -> {
                // Breakpoint: switch immediately without cross-skeleton interpolation.
                exactIdx = if (t < (t0 + t1) * 0.5f) l else l + 1
            }

            else -> {
                lo = l
                hi = l + 1
                val span = t1 - t0
                alpha = if (span > 0f) (t - t0) / span else 0f
            }
        }
    }

    val outSkels = Array(channelCount) { "" }
    val outVals = Array(channelCount) { EMPTY_FLOAT_ARRAY }
    val skeletonTable = body.skeletons

    for (ct in track.channels) {
        val c = ct.channelIndex
        if (ct.constant) {
            outSkels[c] = if (ct.skeletonId >= 0) skeletonTable[ct.skeletonId] else ""
            outVals[c] = ct.values.copyOf()
        } else if (exactIdx >= 0) {
            extractExactSample(ct, skeletonTable, sampleCount, exactIdx, outSkels, outVals, c)
        } else {
            interpolateChannelSample(ct, skeletonTable, sampleCount, lo, hi, alpha, outSkels, outVals, c)
        }
    }

    return LayeredFrame(outSkels, outVals)
}

private fun isBreakpointInterval(breakpoints: IntArray, intervalIndex: Int): Boolean {
    if (breakpoints.isEmpty()) return false
    var l = 0
    var r = breakpoints.size - 1
    while (l <= r) {
        val mid = (l + r) ushr 1
        val v = breakpoints[mid]
        when {
            v == intervalIndex -> return true
            v < intervalIndex -> l = mid + 1
            else -> r = mid - 1
        }
    }
    return false
}

private fun extractExactSample(
    ct: LayeredChannelTrack,
    skeletonTable: List<String>,
    sampleCount: Int,
    sampleIdx: Int,
    outSkels: Array<String>,
    outVals: Array<FloatArray>,
    channelIndex: Int,
) {
    val skelIds = ct.skeletonIds
    val offsets = ct.offsets
    if (skelIds != null && offsets != null) {
        val sid = skelIds[sampleIdx]
        outSkels[channelIndex] = if (sid >= 0) skeletonTable[sid] else ""
        val start = offsets[sampleIdx]
        val end = offsets[sampleIdx + 1]
        outVals[channelIndex] = if (end > start) ct.values.copyOfRange(start, end) else EMPTY_FLOAT_ARRAY
    } else {
        outSkels[channelIndex] = if (ct.skeletonId >= 0) skeletonTable[ct.skeletonId] else ""
        val arity = if (sampleCount > 0) ct.values.size / sampleCount else 0
        if (arity <= 0) {
            outVals[channelIndex] = EMPTY_FLOAT_ARRAY
        } else {
            val start = sampleIdx * arity
            outVals[channelIndex] = ct.values.copyOfRange(start, start + arity)
        }
    }
}

private fun interpolateChannelSample(
    ct: LayeredChannelTrack,
    skeletonTable: List<String>,
    sampleCount: Int,
    lo: Int,
    hi: Int,
    alpha: Float,
    outSkels: Array<String>,
    outVals: Array<FloatArray>,
    channelIndex: Int,
) {
    val skelIds = ct.skeletonIds
    val offsets = ct.offsets
    if (skelIds != null && offsets != null) {
        val sid0 = skelIds[lo]
        val sid1 = skelIds[hi]
        val start0 = offsets[lo]
        val end0 = offsets[lo + 1]
        val start1 = offsets[hi]
        val end1 = offsets[hi + 1]
        val len0 = end0 - start0
        val len1 = end1 - start1
        if (sid0 != sid1 || len0 != len1) {
            val pick = if (alpha < 0.5f) lo else hi
            extractExactSample(ct, skeletonTable, sampleCount, pick, outSkels, outVals, channelIndex)
            return
        }
        outSkels[channelIndex] = if (sid0 >= 0) skeletonTable[sid0] else ""
        if (len0 <= 0) {
            outVals[channelIndex] = EMPTY_FLOAT_ARRAY
        } else {
            val res = FloatArray(len0)
            val src = ct.values
            for (j in 0 until len0) {
                val a = src[start0 + j]
                val b = src[start1 + j]
                res[j] = a + (b - a) * alpha
            }
            outVals[channelIndex] = res
        }
    } else {
        outSkels[channelIndex] = if (ct.skeletonId >= 0) skeletonTable[ct.skeletonId] else ""
        val arity = if (sampleCount > 0) ct.values.size / sampleCount else 0
        if (arity <= 0) {
            outVals[channelIndex] = EMPTY_FLOAT_ARRAY
        } else {
            val start0 = lo * arity
            val start1 = hi * arity
            val res = FloatArray(arity)
            val src = ct.values
            for (j in 0 until arity) {
                val a = src[start0 + j]
                val b = src[start1 + j]
                res[j] = a + (b - a) * alpha
            }
            outVals[channelIndex] = res
        }
    }
}

/**
 * Evaluates the exact static pose frame for [poseIndex] (0 = rest, 1 = hovered, etc.).
 */
fun evaluateLayeredStaticPose(body: LayeredBody, poseIndex: Int): LayeredFrame {
    if (body.channels.isEmpty() || body.tracks.isEmpty()) return LayeredFrame.EMPTY
    for (t in body.tracks) {
        if (t.fromPose == poseIndex) {
            return evaluateLayeredTrack(body, t, k = 0f, reversed = false)
        }
    }
    for (t in body.tracks) {
        if (t.toPose == poseIndex) {
            return evaluateLayeredTrack(body, t, k = 1f, reversed = false)
        }
    }
    return LayeredFrame.EMPTY
}

/**
 * Evaluates a static layered frame at normalized forward [progress] in `[0f, 1f]` (R19):
 * samples the forward recorded track from `(hover = false, active)` to `(hover = true, active)`
 * at normalized time `k = progress` (non-finite values become `0f`; finite values clamp to `[0f, 1f]`).
 */
fun evaluateLayeredProgress(
    body: LayeredBody,
    progress: Float,
    active: Boolean = false,
    tap: Boolean = false,
): LayeredFrame {
    if (body.channels.isEmpty() || body.tracks.isEmpty()) return LayeredFrame.EMPTY
    val k = if (!progress.isFinite()) 0f else progress.coerceIn(0f, 1f)
    val effectiveActive = if (tap) active else false
    val fromPose = layeredPoseIndex(hover = false, active = effectiveActive, tap = tap)
    val toPose = layeredPoseIndex(hover = true, active = effectiveActive, tap = tap)
    val resolved = findLayeredTrack(body, fromPose = fromPose, toPose = toPose)
    return if (resolved != null) {
        evaluateLayeredTrack(body, resolved.track, k = k, reversed = resolved.reversed)
    } else {
        evaluateLayeredStaticPose(body, if (k >= 1f) toPose else fromPose)
    }
}

/**
 * Pure, deterministic, clock-testable motion state machine for layered icons (R9, D17, A14, A15).
 *
 * - Plays 460 ms recorded tracks between any pair of distinct poses (2 poses for standard icons,
 *   4 poses `{hover} x {active}` for `tap` icons).
 * - On mid-flight interruption (D17 / R9):
 *   1. Snapshots current rendered numeric values across all channels.
 *   2. Starts playing the track toward the new target pose from `k = 0`.
 *   3. Computes `delta = snapshot - newTrackFrame(k = 0)` for channels whose skeletons match
 *      (channels with differing skeletons carry zero delta and switch directly).
 *   4. Every subsequent frame adds `delta * (1 - LAYERED_EASE(k))`, guaranteeing zero visual jump
 *      at reversal, exact landing on the target static pose at `k = 1`, and zero delta when uninterrupted.
 */
class LayeredMotionEngine(
    val body: LayeredBody,
    val tap: Boolean = false,
) {
    val durationMs: Int = LAYERED_DURATION_MS

    var hovered: Boolean = false
        private set

    var active: Boolean = false
        private set

    var targetPose: Int = 0
        private set

    var isAnimating: Boolean = false
        private set

    val isMovingForward: Boolean
        get() = isAnimating && hovered

    val isReturning: Boolean
        get() = isAnimating && !hovered

    private var activeTrack: LayeredTrack? = null
    private var activeReversed: Boolean = false
    private var startTimeMs: Double = 0.0

    private var currentFrame: LayeredFrame = evaluateLayeredStaticPose(body, poseIndex = 0)

    private var hasDelta: Boolean = false
    private var deltaSkeletons: Array<String>? = null
    private var deltaValues: Array<FloatArray?>? = null

    /**
     * Requests a transition to `(nextHover, nextActive)` at timestamp [nowMs].
     * When [instant] is `true`, snaps immediately to the target static pose with zero delta.
     */
    fun setTarget(
        nextHover: Boolean,
        nextActive: Boolean = active,
        nowMs: Double,
        instant: Boolean = false,
    ) {
        val effectiveActive = if (tap) nextActive else false
        val nextPose = layeredPoseIndex(nextHover, effectiveActive, tap)
        if (nextPose == targetPose) {
            hovered = nextHover
            active = effectiveActive
            return
        }
        if (body.channels.isEmpty() || body.tracks.isEmpty()) {
            hovered = nextHover
            active = effectiveActive
            targetPose = nextPose
            isAnimating = false
            clearDelta()
            return
        }

        if (isAnimating) {
            step(nowMs)
        }

        val prevPose = targetPose
        val snapshot = currentFrame.deepCopy()

        hovered = nextHover
        active = effectiveActive
        targetPose = nextPose

        if (instant) {
            currentFrame = evaluateLayeredStaticPose(body, nextPose)
            isAnimating = false
            activeTrack = null
            activeReversed = false
            startTimeMs = nowMs
            clearDelta()
            return
        }

        val resolved = findLayeredTrack(body, fromPose = prevPose, toPose = nextPose)
            ?: error("Missing layered track from pose $prevPose to pose $nextPose")

        val startFrame = evaluateLayeredTrack(body, resolved.track, k = 0f, reversed = resolved.reversed)
        computeDelta(snapshot = snapshot, startFrame = startFrame)

        activeTrack = resolved.track
        activeReversed = resolved.reversed
        startTimeMs = nowMs
        isAnimating = true

        // Apply k = 0 immediately so the reversal instant reflects startFrame + delta (= snapshot for matching skeletons).
        currentFrame = applyDelta(startFrame, decay = 1f)
    }

    /** Convenience method for standard (non-tap) hover transitions. */
    fun setHover(next: Boolean, nowMs: Double, instant: Boolean = false) {
        setTarget(nextHover = next, nextActive = active, nowMs = nowMs, instant = instant)
    }

    /** Immediately snaps to `(nextHover, nextActive)` even if already animating (used for reduced motion, R13). */
    fun snapTo(nextHover: Boolean, nextActive: Boolean = active) {
        val effectiveActive = if (tap) nextActive else false
        val nextPose = layeredPoseIndex(nextHover, effectiveActive, tap)
        hovered = nextHover
        active = effectiveActive
        targetPose = nextPose
        currentFrame = evaluateLayeredStaticPose(body, nextPose)
        isAnimating = false
        activeTrack = null
        activeReversed = false
        clearDelta()
    }

    /**
     * Advances the active transition to [nowMs].
     * Returns `true` while still animating (`k < 1.0`), `false` once settled at [targetPose].
     */
    fun step(nowMs: Double): Boolean {
        if (!isAnimating) return false
        val track = activeTrack ?: run {
            isAnimating = false
            return false
        }

        val k = ((nowMs - startTimeMs) / durationMs.toDouble()).coerceIn(0.0, 1.0)
        val rawFrame = evaluateLayeredTrack(body, track, k = k.toFloat(), reversed = activeReversed)

        if (k >= 1.0) {
            currentFrame = rawFrame
            isAnimating = false
            activeTrack = null
            clearDelta()
            return false
        }

        currentFrame = if (hasDelta) {
            val decay = (1.0 - LAYERED_EASE.transform(k)).toFloat()
            applyDelta(rawFrame, decay)
        } else {
            rawFrame
        }
        return true
    }

    /** Returns an immutable snapshot of the current rendered frame. */
    fun currentFrameSnapshot(): LayeredFrame = currentFrame.deepCopy()

    /** Indicates whether a non-zero D17 interruption delta is currently decaying. */
    val isDecayingDelta: Boolean
        get() = hasDelta

    private fun clearDelta() {
        hasDelta = false
        deltaSkeletons = null
        deltaValues = null
    }

    private fun computeDelta(snapshot: LayeredFrame, startFrame: LayeredFrame) {
        val count = body.channels.size
        if (count == 0) {
            clearDelta()
            return
        }
        val dSkels = Array(count) { "" }
        val dVals = arrayOfNulls<FloatArray>(count)
        var anyNonZero = false

        for (c in 0 until count) {
            val snapSkel = snapshot.skeletons[c]
            val startSkel = startFrame.skeletons[c]
            val snapArr = snapshot.values[c]
            val startArr = startFrame.values[c]
            // R9 #5: attributes with differing skeletons cannot be subtracted -> zero delta, direct switch.
            if (snapSkel != startSkel || snapArr.size != startArr.size) {
                dVals[c] = null
                continue
            }
            if (snapArr.isEmpty()) {
                dVals[c] = null
                continue
            }
            var channelNonZero = false
            val diff = FloatArray(snapArr.size)
            for (j in snapArr.indices) {
                val d = snapArr[j] - startArr[j]
                diff[j] = d
                if (abs(d) > 1e-6f) {
                    channelNonZero = true
                }
            }
            if (channelNonZero) {
                dSkels[c] = startSkel
                dVals[c] = diff
                anyNonZero = true
            }
        }

        if (anyNonZero) {
            hasDelta = true
            deltaSkeletons = dSkels
            deltaValues = dVals
        } else {
            clearDelta()
        }
    }

    private fun applyDelta(rawFrame: LayeredFrame, decay: Float): LayeredFrame {
        if (!hasDelta || decay <= 0f) return rawFrame
        val dSkels = deltaSkeletons ?: return rawFrame
        val dVals = deltaValues ?: return rawFrame
        val outVals = Array(rawFrame.values.size) { c ->
            val base = rawFrame.values[c]
            val delta = dVals[c]
            if (delta != null && rawFrame.skeletons[c] == dSkels[c] && base.size == delta.size) {
                FloatArray(base.size) { j -> base[j] + delta[j] * decay }
            } else {
                base
            }
        }
        return LayeredFrame(rawFrame.skeletons, outVals)
    }
}

@Stable
internal class LayeredRenderState(
    val channelIndex: LayeredChannelIndex,
    val frameState: State<LayeredFrame>,
)

/**
 * Remembers and drives a [LayeredMotionEngine] via Compose's frame clock (`withFrameNanos`).
 *
 * - Initial composition with default `(hover = false, active = false)` stays in rest pose with zero frame callbacks.
 * - Initial composition with non-default `hover` or `active` snaps immediately to that pose.
 * - Subsequent changes play the 460 ms recorded track (with D17 decaying-delta interruption if mid-flight),
 *   or snap immediately when [reducedMotion] is `true` (R13).
 */
@Composable
fun rememberLayeredFrameState(
    body: LayeredBody,
    tap: Boolean,
    hover: Boolean,
    active: Boolean,
    reducedMotion: Boolean = isReducedMotionEnabled(),
): State<LayeredFrame> {
    val effectiveActive = if (tap) active else false
    val engine = remember(body, tap) {
        LayeredMotionEngine(body = body, tap = tap).apply {
            if (hover || effectiveActive) {
                snapTo(nextHover = hover, nextActive = effectiveActive)
            }
        }
    }
    val frameState = remember(body, tap) { mutableStateOf(engine.currentFrameSnapshot()) }

    LaunchedEffect(body, tap, hover, effectiveActive, reducedMotion) {
        if (body.channels.isEmpty() || body.tracks.isEmpty()) return@LaunchedEffect
        val desiredPose = layeredPoseIndex(hover, effectiveActive, tap)

        if (reducedMotion) {
            if (desiredPose != engine.targetPose || engine.isAnimating) {
                engine.snapTo(nextHover = hover, nextActive = effectiveActive)
                frameState.value = engine.currentFrameSnapshot()
            }
            return@LaunchedEffect
        }

        if (desiredPose == engine.targetPose && !engine.isAnimating) return@LaunchedEffect

        var anchored = (desiredPose == engine.targetPose)
        while (true) {
            val stillRunning = withFrameNanos { frameTimeNanos ->
                val nowMs = frameTimeNanos / 1_000_000.0
                if (!anchored) {
                    engine.setTarget(
                        nextHover = hover,
                        nextActive = effectiveActive,
                        nowMs = nowMs,
                        instant = false,
                    )
                    anchored = true
                }
                val running = engine.step(nowMs)
                frameState.value = engine.currentFrameSnapshot()
                running
            }
            if (!stillRunning) break
        }
    }

    return frameState
}

@Composable
internal fun rememberLayeredRenderState(
    body: LayeredBody,
    tap: Boolean,
    hover: Boolean,
    active: Boolean,
    playHandle: KubaiPlayHandle? = null,
): LayeredRenderState {
    val reducedMotion = isReducedMotionEnabled()
    val channelIndex = remember(body) { LayeredChannelIndex(body) }
    val frameState = if (playHandle != null) {
        rememberLayeredPlayFrameState(
            body = body,
            tap = tap,
            active = active,
            playHandle = playHandle,
            reducedMotion = reducedMotion,
        )
    } else {
        rememberLayeredFrameState(
            body = body,
            tap = tap,
            hover = hover,
            active = active,
            reducedMotion = reducedMotion,
        )
    }
    return remember(channelIndex, frameState) {
        LayeredRenderState(channelIndex = channelIndex, frameState = frameState)
    }
}
