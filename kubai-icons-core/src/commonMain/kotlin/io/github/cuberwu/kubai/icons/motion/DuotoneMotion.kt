package io.github.cuberwu.kubai.icons.motion

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import io.github.cuberwu.kubai.icons.DuotoneBody
import io.github.cuberwu.kubai.icons.DuotoneMove
import io.github.cuberwu.kubai.icons.KubaiIconData
import io.github.cuberwu.kubai.icons.KubaiPlayHandle
import io.github.cuberwu.kubai.icons.platform.isReducedMotionEnabled
import io.github.cuberwu.kubai.icons.render.DuotoneLayerPose
import io.github.cuberwu.kubai.icons.render.DuotonePoseProvider
import io.github.cuberwu.kubai.icons.render.DuotoneRenderer
import io.github.cuberwu.kubai.icons.render.ParsedDuotoneBody
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign

/** Base forward hover duration in milliseconds (`DUO_DURATION` in upstream `duotone.js`). */
const val DUOTONE_DURATION_MS: Int = 480

/** Additional milliseconds per extra keyframe beyond the first (`DUO_STEP` in upstream `duotone.js`). */
const val DUOTONE_STEP_MS: Int = 110

/** Fixed return-to-rest duration in milliseconds (`DUO_BACK` in upstream `duotone.js`). */
const val DUOTONE_BACK_MS: Int = 360

/** Forward overshoot curve `cubic-bezier(.34, 1.56, .64, 1)` (`EASE` in upstream `duotone.js`). */
val DUOTONE_EASE: CubicBezierEasing = CubicBezierEasing(0.34, 1.56, 0.64, 1.0)

/** Return ease-out curve `cubic-bezier(.33, 1, .68, 1)` without overshoot (`EASE_BACK` in upstream `duotone.js`). */
val DUOTONE_EASE_BACK: CubicBezierEasing = CubicBezierEasing(0.33, 1.0, 0.68, 1.0)

/**
 * Computes the forward hover motion duration in milliseconds for a [DuotoneBody],
 * matching upstream `duoDuration(ic)` in `packages/core/src/duotone.js`:
 * uses `body.ms` if present, otherwise `480 + 110 * (maxKeyframes - 1)`.
 */
fun duotoneDurationMs(body: DuotoneBody): Int {
    body.ms?.let { return it }
    var maxSteps = 1
    for (move in body.moves.values) {
        val count = moveKeyframeCount(move)
        if (count > maxSteps) maxSteps = count
    }
    return DUOTONE_DURATION_MS + DUOTONE_STEP_MS * (maxSteps - 1)
}

/**
 * Convenience overload returning `duotoneDurationMs` for a duotone [KubaiIconData].
 */
fun duotoneDurationMs(icon: KubaiIconData): Int {
    val body = icon.body as? DuotoneBody
        ?: throw IllegalArgumentException("Expected DuotoneBody for icon '${icon.name}', got ${icon.body::class.simpleName}")
    return duotoneDurationMs(body)
}

private fun moveKeyframeCount(move: DuotoneMove): Int {
    var m = 1
    move.x?.let { if (it.size > m) m = it.size }
    move.y?.let { if (it.size > m) m = it.size }
    move.r?.let { if (it.size > m) m = it.size }
    move.s?.let { if (it.size > m) m = it.size }
    move.sx?.let { if (it.size > m) m = it.size }
    move.sy?.let { if (it.size > m) m = it.size }
    move.a?.let { if (it.size > m) m = it.size }
    move.w?.let { if (it.size > m) m = it.size }
    return m
}

/**
 * Unclamped double-precision numeric pose state for one duotone layer,
 * matching upstream `el.cur` in `animateDuotone`.
 *
 * Keeping raw unclamped values preserves exact mid-flight reversal continuity even when
 * forward overshoot pushes opacity or stroke draw slightly beyond `[0, 1]`.
 */
data class DuotoneLayerValues(
    val x: Double = 0.0,
    val y: Double = 0.0,
    val r: Double = 0.0,
    val s: Double = 1.0,
    val sx: Double = 1.0,
    val sy: Double = 1.0,
    val a: Double = 1.0,
    val w: Double = 1.0,
) {
    fun toLayerPose(move: DuotoneMove): DuotoneLayerPose {
        val hasA = move.a != null || move.rest?.a != null
        val hasW = move.w != null || move.rest?.w != null
        return DuotoneLayerPose(
            x = x.toFloat(),
            y = y.toFloat(),
            r = r.toFloat(),
            s = s.toFloat(),
            sx = sx.toFloat(),
            sy = sy.toFloat(),
            ox = move.ox,
            oy = move.oy,
            opacity = if (hasA) unitRound3(a) else 1f,
            strokeDraw = if (hasW) {
                if (w < 0.01) 0f else unitRound3(w)
            } else {
                null
            },
        )
    }

    companion object {
        val REST: DuotoneLayerValues = DuotoneLayerValues()

        fun restOf(move: DuotoneMove): DuotoneLayerValues {
            val rest = move.rest ?: return REST
            return DuotoneLayerValues(
                x = rest.x?.toDouble() ?: 0.0,
                y = rest.y?.toDouble() ?: 0.0,
                r = rest.r?.toDouble() ?: 0.0,
                s = rest.s?.toDouble() ?: 1.0,
                sx = rest.sx?.toDouble() ?: 1.0,
                sy = rest.sy?.toDouble() ?: 1.0,
                a = rest.a?.toDouble() ?: 1.0,
                w = rest.w?.toDouble() ?: 1.0,
            )
        }
    }
}

/** Matches JS `unit(v) = +Math.min(1, Math.max(0, v)).toFixed(3)` (round half away from zero). */
private fun unitRound3(v: Double): Float {
    val clamped = v.coerceIn(0.0, 1.0)
    return (floor(clamped * 1000.0 + 0.5) / 1000.0).toFloat()
}

/**
 * Cubic ease-in-out used for interior stretches of multi-keyframe tracks (`inOut` in upstream `duotone.js`).
 */
internal fun duotoneInOut(t: Double): Double =
    if (t < 0.5) {
        4.0 * t * t * t
    } else {
        val u = -2.0 * t + 2.0
        1.0 - (u * u * u) / 2.0
    }

/**
 * Exact port of upstream `track(from, v, q, ease)` from `packages/core/src/duotone.js`.
 *
 * Consecutive keyframes moving in the same direction form a single uninterrupted stretch
 * so the motion slows only where it reverses direction or holds still; the final stretch
 * uses [ease] (`EASE` forward, `EASE_BACK` return) while interior stretches use [duotoneInOut].
 */
internal fun duotoneTrack(
    from: Double,
    targets: List<Float>,
    q: Double,
    ease: CubicBezierEasing,
): Double {
    val m = targets.size
    if (m <= 0) return from
    if (m == 1) {
        return from + (targets[0].toDouble() - from) * ease.transform(q)
    }
    val pts = DoubleArray(m + 1)
    pts[0] = from
    for (i in 0 until m) {
        pts[i + 1] = targets[i].toDouble()
    }
    val k = min(m.toDouble() - 1e-9, max(0.0, q * m.toDouble()))
    var a = floor(k).toInt()
    var b = a + 1
    fun way(j: Int): Double = sign(pts[j + 1] - pts[j])
    val d = way(a)
    if (d != 0.0) {
        while (a > 0 && way(a - 1) == d) a--
        while (b < m && way(b) == d) b++
    }
    val t = (k - a.toDouble()) / (b - a).toDouble()
    val progress = if (b == m) ease.transform(t) else duotoneInOut(t)
    return pts[a] + (pts[b] - pts[a]) * progress
}

/**
 * Exact port of upstream `values(p, q, from, on)` from `packages/core/src/duotone.js`.
 *
 * When [forward] is `true`, each animated property traverses its forward keyframe track with [DUOTONE_EASE].
 * When [forward] is `false`, each property returns directly from [from] to `restOf(move)` with [DUOTONE_EASE_BACK]
 * without replaying intermediate forward keyframes.
 */
fun evaluateMoveValues(
    move: DuotoneMove,
    q: Double,
    from: DuotoneLayerValues? = null,
    forward: Boolean = true,
): DuotoneLayerValues {
    val rest = DuotoneLayerValues.restOf(move)
    val start = from ?: rest
    val ease = if (forward) DUOTONE_EASE else DUOTONE_EASE_BACK

    fun evalProp(
        startVal: Double,
        restVal: Double,
        moveList: List<Float>?,
        hasRestProp: Boolean,
    ): Double {
        if (moveList == null && !hasRestProp) return startVal
        return if (forward && moveList != null) {
            duotoneTrack(startVal, moveList, q, ease)
        } else {
            startVal + (restVal - startVal) * ease.transform(q)
        }
    }

    val r = move.rest
    return DuotoneLayerValues(
        x = evalProp(start.x, rest.x, move.x, r?.x != null),
        y = evalProp(start.y, rest.y, move.y, r?.y != null),
        r = evalProp(start.r, rest.r, move.r, r?.r != null),
        s = evalProp(start.s, rest.s, move.s, r?.s != null),
        sx = evalProp(start.sx, rest.sx, move.sx, r?.sx != null),
        sy = evalProp(start.sy, rest.sy, move.sy, r?.sy != null),
        a = evalProp(start.a, rest.a, move.a, r?.a != null),
        w = evalProp(start.w, rest.w, move.w, r?.w != null),
    )
}

/**
 * Stateless forward pose evaluator matching upstream `duoPose(ic, t)` (`0` = rest, `1` = held).
 */
fun evaluateDuotonePose(
    body: DuotoneBody,
    t: Double,
): DuotonePoseProvider {
    if (body.moves.isEmpty()) return DuotonePoseProvider { DuotoneLayerPose.IDENTITY }
    val poses = HashMap<String, DuotoneLayerPose>(body.moves.size)
    for ((key, move) in body.moves) {
        val values = evaluateMoveValues(move = move, q = t, from = null, forward = true)
        poses[key] = values.toLayerPose(move)
    }
    return DuotonePoseProvider { key -> poses[key] ?: DuotoneLayerPose.IDENTITY }
}

/**
 * Evaluates a static duotone pose at normalized forward [progress] in `[0f, 1f]` (R19):
 * samples from rest toward triggered at `progress * duotoneDurationMs(body)` (non-finite values
 * become `0f`; finite values clamp to `[0f, 1f]`).
 */
fun evaluateDuotoneProgress(
    body: DuotoneBody,
    progress: Float,
): DuotonePoseProvider {
    if (body.moves.isEmpty()) return DuotonePoseProvider { DuotoneLayerPose.IDENTITY }
    val p = if (!progress.isFinite()) 0.0 else progress.coerceIn(0f, 1f).toDouble()
    val durationMs = duotoneDurationMs(body).toDouble()
    val elapsedMs = p * durationMs
    val t = if (durationMs <= 0.0) 0.0 else (elapsedMs / durationMs).coerceIn(0.0, 1.0)
    return evaluateDuotonePose(body, t)
}

/**
 * Pure, deterministic, clock-testable motion state machine porting upstream
 * `animateDuotone(svg, ic)` from `packages/core/src/duotone.js` (R10, A9).
 *
 * Drives forward overshoot motion (`duotoneDurationMs(body)`), held hover pose,
 * fixed 360ms direct return without replaying keyframes, mid-flight reversals in either
 * direction starting from the exact numeric pose at interruption, and instant snapping
 * for reduced-motion or initial state setup.
 */
class DuotoneMotionEngine(
    val body: DuotoneBody,
) {
    val forwardDurationMs: Int = duotoneDurationMs(body)
    val returnDurationMs: Int = DUOTONE_BACK_MS

    var hovered: Boolean = false
        private set

    var isAnimating: Boolean = false
        private set

    val isMovingForward: Boolean
        get() = isAnimating && hovered

    val isReturning: Boolean
        get() = isAnimating && !hovered

    private var startTimeMs: Double = 0.0
    private var activeDurationMs: Double = 0.0

    private val currentValues: MutableMap<String, DuotoneLayerValues> =
        LinkedHashMap<String, DuotoneLayerValues>(body.moves.size).apply {
            for ((key, move) in body.moves) {
                put(key, DuotoneLayerValues.restOf(move))
            }
        }

    private val fromValues: MutableMap<String, DuotoneLayerValues> =
        LinkedHashMap<String, DuotoneLayerValues>(body.moves.size).apply {
            putAll(currentValues)
        }

    /**
     * Requests a transition to [next] hover state at timestamp [nowMs].
     * Matches upstream `animateDuotone(...).hover(next, instant)`.
     */
    fun setHover(
        next: Boolean,
        nowMs: Double,
        instant: Boolean = false,
    ) {
        if (next == hovered || body.moves.isEmpty()) return
        if (isAnimating) {
            step(nowMs)
        }
        hovered = next
        for ((key, cur) in currentValues) {
            fromValues[key] = cur
        }
        if (instant) {
            for ((key, move) in body.moves) {
                currentValues[key] = evaluateMoveValues(
                    move = move,
                    q = 1.0,
                    from = fromValues[key],
                    forward = hovered,
                )
            }
            isAnimating = false
            startTimeMs = nowMs
            activeDurationMs = 0.0
            return
        }
        startTimeMs = nowMs
        activeDurationMs = (if (hovered) forwardDurationMs else returnDurationMs).toDouble()
        isAnimating = true
    }

    /**
     * Immediately snaps to the target pose for [next] (even if already animating toward [next]),
     * used when reduced-motion is enabled (R13).
     */
    fun snapTo(next: Boolean) {
        hovered = next
        if (body.moves.isEmpty()) {
            isAnimating = false
            return
        }
        for ((key, cur) in currentValues) {
            fromValues[key] = cur
        }
        for ((key, move) in body.moves) {
            currentValues[key] = evaluateMoveValues(
                move = move,
                q = 1.0,
                from = fromValues[key],
                forward = hovered,
            )
        }
        isAnimating = false
        activeDurationMs = 0.0
    }

    /**
     * Advances the active transition to [nowMs].
     * Returns `true` while the transition is still in progress (`q < 1.0`), `false` once settled.
     */
    fun step(nowMs: Double): Boolean {
        if (!isAnimating) return false
        val q = if (activeDurationMs <= 0.0) {
            1.0
        } else {
            ((nowMs - startTimeMs) / activeDurationMs).coerceIn(0.0, 1.0)
        }
        for ((key, move) in body.moves) {
            currentValues[key] = evaluateMoveValues(
                move = move,
                q = q,
                from = fromValues[key],
                forward = hovered,
            )
        }
        if (q >= 1.0) {
            isAnimating = false
        }
        return isAnimating
    }

    /** Returns the raw unclamped numeric values for [layerKey], or `null` if that key has no move. */
    fun currentValuesFor(layerKey: String): DuotoneLayerValues? = currentValues[layerKey]

    /** Captures an immutable [DuotonePoseProvider] snapshot of all moving layers at the current instant. */
    fun currentPoseProvider(): DuotonePoseProvider {
        if (body.moves.isEmpty()) return DuotonePoseProvider { DuotoneLayerPose.IDENTITY }
        val snapshot = HashMap<String, DuotoneLayerPose>(body.moves.size)
        for ((key, move) in body.moves) {
            val values = currentValues[key] ?: DuotoneLayerValues.restOf(move)
            snapshot[key] = values.toLayerPose(move)
        }
        return DuotonePoseProvider { key -> snapshot[key] ?: DuotoneLayerPose.IDENTITY }
    }
}

@Stable
internal class DuotoneRenderState(
    val parsedBody: ParsedDuotoneBody,
    val poseState: State<DuotonePoseProvider>,
)

/**
 * Remembers and drives a [DuotoneMotionEngine] via Compose's frame clock (`withFrameNanos`).
 *
 * - Initial composition with `hover = false` stays in exact rest pose with zero frame callbacks.
 * - Initial composition with `hover = true` snaps immediately to the held pose (matching upstream React binding).
 * - Subsequent `hover` changes animate smoothly (or snap immediately when [reducedMotion] is `true`).
 */
@Composable
fun rememberDuotonePoseState(
    body: DuotoneBody,
    hover: Boolean,
    reducedMotion: Boolean = isReducedMotionEnabled(),
): State<DuotonePoseProvider> {
    val engine = remember(body) {
        DuotoneMotionEngine(body).apply {
            if (hover) {
                setHover(next = true, nowMs = 0.0, instant = true)
            }
        }
    }
    val poseState = remember(body) { mutableStateOf(engine.currentPoseProvider()) }

    LaunchedEffect(body, hover, reducedMotion) {
        if (body.moves.isEmpty()) return@LaunchedEffect
        if (reducedMotion) {
            if (hover != engine.hovered || engine.isAnimating) {
                engine.snapTo(hover)
                poseState.value = engine.currentPoseProvider()
            }
            return@LaunchedEffect
        }
        if (hover == engine.hovered && !engine.isAnimating) return@LaunchedEffect

        var anchored = (hover == engine.hovered)
        while (true) {
            val stillRunning = withFrameNanos { frameTimeNanos ->
                val nowMs = frameTimeNanos / 1_000_000.0
                if (!anchored) {
                    engine.setHover(next = hover, nowMs = nowMs, instant = false)
                    anchored = true
                }
                val active = engine.step(nowMs)
                poseState.value = engine.currentPoseProvider()
                active
            }
            if (!stillRunning) break
        }
    }

    return poseState
}

@Composable
internal fun rememberDuotoneRenderState(
    body: DuotoneBody,
    hover: Boolean,
    playHandle: KubaiPlayHandle? = null,
): DuotoneRenderState {
    val reducedMotion = isReducedMotionEnabled()
    val parsedBody = remember(body) { DuotoneRenderer.parse(body) }
    val poseState = if (playHandle != null) {
        rememberDuotonePlayPoseState(
            body = body,
            playHandle = playHandle,
            reducedMotion = reducedMotion,
        )
    } else {
        rememberDuotonePoseState(
            body = body,
            hover = hover,
            reducedMotion = reducedMotion,
        )
    }
    return remember(parsedBody, poseState) {
        DuotoneRenderState(parsedBody = parsedBody, poseState = poseState)
    }
}
