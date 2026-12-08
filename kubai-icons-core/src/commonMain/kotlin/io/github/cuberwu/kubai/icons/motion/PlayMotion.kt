package io.github.cuberwu.kubai.icons.motion

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import io.github.cuberwu.kubai.icons.DuotoneBody
import io.github.cuberwu.kubai.icons.KubaiPlayHandle
import io.github.cuberwu.kubai.icons.LayeredBody
import io.github.cuberwu.kubai.icons.platform.isReducedMotionEnabled
import io.github.cuberwu.kubai.icons.render.DuotonePoseProvider
import kotlinx.coroutines.channels.Channel

/**
 * Duration in milliseconds that layered and duotone icons hold in their triggered pose
 * after the forward leg completes during a one-shot [KubaiPlayHandle.play] call (R12, D19).
 *
 * The hold end timestamp is always calculated dynamically from the icon's own forward duration
 * (`forwardDurationMs + PLAY_HOLD_DURATION_MS`).
 */
const val PLAY_HOLD_DURATION_MS: Int = 240

/**
 * Current lifecycle phase of a one-shot [KubaiPlayHandle.play] playback for layered and duotone icons.
 */
enum class OneShotPhase {
    IDLE,
    FORWARD,
    HOLD,
    RETURN,
}

/**
 * Pure, deterministic, clock-testable one-shot playback controller for layered icons (R12, D19, A19, A20, A21).
 *
 * - Single `play()`: forward 460 ms -> hold 240 ms (`holdEndMs = t0 + durationMs + PLAY_HOLD_DURATION_MS`)
 *   -> return 460 ms -> idle rest.
 * - Repeated `play()` during [OneShotPhase.FORWARD] or [OneShotPhase.HOLD]: ignored; neither current
 *   frame nor return start time changes.
 * - Repeated `play()` during [OneShotPhase.RETURN]: interrupts from current mid-return snapshot using
 *   D17 decaying delta, replays forward 460 ms -> hold 240 ms -> return 460 ms.
 * - When [reducedMotion] is `true`, `play()` does not start any animation and stays at rest.
 */
class LayeredPlayController(
    val body: LayeredBody,
    val tap: Boolean = false,
    initialActive: Boolean = false,
    reducedMotion: Boolean = false,
) {
    val engine: LayeredMotionEngine = LayeredMotionEngine(body = body, tap = tap)

    val forwardDurationMs: Int = engine.durationMs
    val holdDurationMs: Int = PLAY_HOLD_DURATION_MS
    val returnDurationMs: Int = engine.durationMs

    var reducedMotion: Boolean = reducedMotion
        private set

    var currentActive: Boolean = if (tap) initialActive else false
        private set

    var phase: OneShotPhase = OneShotPhase.IDLE
        private set

    /** Scheduled timestamp (ms) when the hold ends and the return leg begins, or `Double.NaN` if idle. */
    var holdEndMs: Double = Double.NaN
        private set

    /** Timestamp (ms) at which the most recent return leg began, or `Double.NaN` if none yet. */
    var returnStartMs: Double = Double.NaN
        private set

    val isRunning: Boolean
        get() = phase != OneShotPhase.IDLE || engine.isAnimating

    init {
        if (currentActive) {
            engine.snapTo(nextHover = false, nextActive = true)
        }
    }

    fun setReducedMotion(enabled: Boolean) {
        reducedMotion = enabled
        if (enabled && (phase != OneShotPhase.IDLE || engine.isAnimating || engine.hovered)) {
            phase = OneShotPhase.IDLE
            holdEndMs = Double.NaN
            engine.snapTo(nextHover = false, nextActive = currentActive)
        }
    }

    /**
     * Updates the controlled `active` toggle for `tap = true` icons (e.g. `bookmark`).
     */
    fun setActive(nextActive: Boolean, nowMs: Double) {
        val eff = if (tap) nextActive else false
        if (eff == currentActive) return
        currentActive = eff
        if (reducedMotion) {
            phase = OneShotPhase.IDLE
            holdEndMs = Double.NaN
            engine.snapTo(nextHover = false, nextActive = eff)
            return
        }
        if (isRunning) {
            step(nowMs)
        }
        val keepHovered = phase == OneShotPhase.FORWARD || phase == OneShotPhase.HOLD
        engine.setTarget(
            nextHover = keepHovered,
            nextActive = eff,
            nowMs = nowMs,
            instant = false,
        )
    }

    /**
     * Triggers one-shot playback at clock timestamp [nowMs].
     * Follows exact upstream & R12 repeated-click rules with no configuration flags.
     */
    fun play(nowMs: Double) {
        if (reducedMotion || body.channels.isEmpty() || body.tracks.isEmpty()) return
        if (isRunning) {
            step(nowMs)
        }
        when (phase) {
            OneShotPhase.FORWARD,
            OneShotPhase.HOLD,
            -> return // R12 / A20: ignore repeated play during forward or hold; return start time stays fixed.

            OneShotPhase.IDLE,
            OneShotPhase.RETURN,
            -> {
                engine.setTarget(
                    nextHover = true,
                    nextActive = currentActive,
                    nowMs = nowMs,
                    instant = false,
                )
                phase = OneShotPhase.FORWARD
                holdEndMs = nowMs + forwardDurationMs.toDouble() + holdDurationMs.toDouble()
                returnStartMs = Double.NaN
            }
        }
    }

    /**
     * Advances the state machine to [nowMs].
     * Returns `true` while still animating or holding, `false` once completely idle at rest.
     */
    fun step(nowMs: Double): Boolean {
        if (reducedMotion) {
            if (phase != OneShotPhase.IDLE || engine.isAnimating || engine.hovered) {
                phase = OneShotPhase.IDLE
                holdEndMs = Double.NaN
                engine.snapTo(nextHover = false, nextActive = currentActive)
            }
            return false
        }

        return when (phase) {
            OneShotPhase.IDLE -> engine.step(nowMs)

            OneShotPhase.FORWARD -> {
                if (nowMs >= holdEndMs) {
                    // Both forward and hold elapsed before this tick: finish forward at holdEndMs, then start return.
                    engine.step(holdEndMs)
                    beginReturnAt(startMs = holdEndMs, currentMs = nowMs)
                } else {
                    val fwdRunning = engine.step(nowMs)
                    if (!fwdRunning) {
                        phase = OneShotPhase.HOLD
                    }
                    true
                }
            }

            OneShotPhase.HOLD -> {
                if (engine.isAnimating) {
                    engine.step(nowMs)
                }
                if (nowMs >= holdEndMs) {
                    beginReturnAt(startMs = holdEndMs, currentMs = nowMs)
                } else {
                    true
                }
            }

            OneShotPhase.RETURN -> {
                val retRunning = engine.step(nowMs)
                if (!retRunning) {
                    phase = OneShotPhase.IDLE
                    holdEndMs = Double.NaN
                    false
                } else {
                    true
                }
            }
        }
    }

    private fun beginReturnAt(startMs: Double, currentMs: Double): Boolean {
        returnStartMs = startMs
        engine.setTarget(
            nextHover = false,
            nextActive = currentActive,
            nowMs = startMs,
            instant = false,
        )
        phase = OneShotPhase.RETURN
        val retRunning = engine.step(currentMs)
        if (!retRunning) {
            phase = OneShotPhase.IDLE
            holdEndMs = Double.NaN
            return false
        }
        return true
    }

    fun currentFrameSnapshot(): LayeredFrame = engine.currentFrameSnapshot()
}

/**
 * Pure, deterministic, clock-testable one-shot playback controller for duotone icons (R12, D19, A19, A20, A21).
 *
 * - Single `play()`: forward `duotoneDurationMs(body)` -> hold 240 ms (`holdEndMs = t0 + forwardDurationMs + 240`)
 *   -> return 360 ms (`DUOTONE_BACK_MS`) -> idle rest.
 * - Repeated `play()` during [OneShotPhase.FORWARD] or [OneShotPhase.HOLD]: ignored; neither current
 *   pose nor return start time changes.
 * - Repeated `play()` during [OneShotPhase.RETURN]: restarts forward smoothly from the exact current
 *   mid-return numeric layer values, then holds 240 ms and returns 360 ms.
 * - When [reducedMotion] is `true`, `play()` does not start any animation and stays at rest.
 */
class DuotonePlayController(
    val body: DuotoneBody,
    reducedMotion: Boolean = false,
) {
    val engine: DuotoneMotionEngine = DuotoneMotionEngine(body)

    val forwardDurationMs: Int = engine.forwardDurationMs
    val holdDurationMs: Int = PLAY_HOLD_DURATION_MS
    val returnDurationMs: Int = engine.returnDurationMs

    var reducedMotion: Boolean = reducedMotion
        private set

    var phase: OneShotPhase = OneShotPhase.IDLE
        private set

    /** Scheduled timestamp (ms) when the hold ends and the return leg begins, or `Double.NaN` if idle. */
    var holdEndMs: Double = Double.NaN
        private set

    /** Timestamp (ms) at which the most recent return leg began, or `Double.NaN` if none yet. */
    var returnStartMs: Double = Double.NaN
        private set

    val isRunning: Boolean
        get() = phase != OneShotPhase.IDLE || engine.isAnimating

    fun setReducedMotion(enabled: Boolean) {
        reducedMotion = enabled
        if (enabled && (phase != OneShotPhase.IDLE || engine.isAnimating || engine.hovered)) {
            phase = OneShotPhase.IDLE
            holdEndMs = Double.NaN
            engine.snapTo(false)
        }
    }

    /**
     * Triggers one-shot playback at clock timestamp [nowMs].
     * Follows exact upstream & R12 repeated-click rules with no configuration flags.
     */
    fun play(nowMs: Double) {
        if (reducedMotion || body.moves.isEmpty()) return
        if (isRunning) {
            step(nowMs)
        }
        when (phase) {
            OneShotPhase.FORWARD,
            OneShotPhase.HOLD,
            -> return // R12 / A20: ignore repeated play during forward or hold; return start time stays fixed.

            OneShotPhase.IDLE,
            OneShotPhase.RETURN,
            -> {
                engine.setHover(next = true, nowMs = nowMs, instant = false)
                phase = OneShotPhase.FORWARD
                holdEndMs = nowMs + forwardDurationMs.toDouble() + holdDurationMs.toDouble()
                returnStartMs = Double.NaN
            }
        }
    }

    /**
     * Advances the state machine to [nowMs].
     * Returns `true` while still animating or holding, `false` once completely idle at rest.
     */
    fun step(nowMs: Double): Boolean {
        if (reducedMotion) {
            if (phase != OneShotPhase.IDLE || engine.isAnimating || engine.hovered) {
                phase = OneShotPhase.IDLE
                holdEndMs = Double.NaN
                engine.snapTo(false)
            }
            return false
        }

        return when (phase) {
            OneShotPhase.IDLE -> false

            OneShotPhase.FORWARD -> {
                if (nowMs >= holdEndMs) {
                    engine.step(holdEndMs)
                    beginReturnAt(startMs = holdEndMs, currentMs = nowMs)
                } else {
                    val fwdRunning = engine.step(nowMs)
                    if (!fwdRunning) {
                        phase = OneShotPhase.HOLD
                    }
                    true
                }
            }

            OneShotPhase.HOLD -> {
                if (nowMs >= holdEndMs) {
                    beginReturnAt(startMs = holdEndMs, currentMs = nowMs)
                } else {
                    true
                }
            }

            OneShotPhase.RETURN -> {
                val retRunning = engine.step(nowMs)
                if (!retRunning) {
                    phase = OneShotPhase.IDLE
                    holdEndMs = Double.NaN
                    false
                } else {
                    true
                }
            }
        }
    }

    private fun beginReturnAt(startMs: Double, currentMs: Double): Boolean {
        returnStartMs = startMs
        engine.setHover(next = false, nowMs = startMs, instant = false)
        phase = OneShotPhase.RETURN
        val retRunning = engine.step(currentMs)
        if (!retRunning) {
            phase = OneShotPhase.IDLE
            holdEndMs = Double.NaN
            return false
        }
        return true
    }

    fun currentPoseProvider(): DuotonePoseProvider = engine.currentPoseProvider()
}

@Composable
internal fun rememberLayeredPlayFrameState(
    body: LayeredBody,
    tap: Boolean,
    active: Boolean,
    playHandle: KubaiPlayHandle,
    reducedMotion: Boolean = isReducedMotionEnabled(),
): State<LayeredFrame> {
    val effectiveActive = if (tap) active else false
    val controller = remember(body, tap) {
        LayeredPlayController(
            body = body,
            tap = tap,
            initialActive = effectiveActive,
            reducedMotion = reducedMotion,
        )
    }
    val frameState = remember(body, tap) { mutableStateOf(controller.currentFrameSnapshot()) }
    val wakeChannel = remember(body, tap) { Channel<Unit>(Channel.CONFLATED) }
    val handledPlayCount = remember(body, tap, playHandle) { mutableIntStateOf(playHandle.playRequestCount) }
    val desiredActive = remember(body, tap) { mutableStateOf(effectiveActive) }

    DisposableEffect(playHandle, wakeChannel) {
        val listener: () -> Unit = { wakeChannel.trySend(Unit) }
        playHandle.addListener(listener)
        onDispose { playHandle.removeListener(listener) }
    }

    val currentPlayCount = playHandle.playRequestCount
    SideEffect {
        desiredActive.value = effectiveActive
        if (controller.reducedMotion != reducedMotion) {
            controller.setReducedMotion(reducedMotion)
            if (reducedMotion) {
                handledPlayCount.intValue = currentPlayCount
                frameState.value = controller.currentFrameSnapshot()
            }
        }
        if (reducedMotion) {
            if (currentPlayCount != handledPlayCount.intValue) {
                handledPlayCount.intValue = currentPlayCount
            }
            if (effectiveActive != controller.currentActive) {
                controller.setActive(effectiveActive, nowMs = 0.0)
                frameState.value = controller.currentFrameSnapshot()
            }
        } else {
            if (currentPlayCount != handledPlayCount.intValue || effectiveActive != controller.currentActive) {
                wakeChannel.trySend(Unit)
            }
        }
    }

    LaunchedEffect(body, tap, playHandle) {
        while (true) {
            val hasWork = controller.isRunning ||
                (!controller.reducedMotion && (
                    playHandle.playRequestCount != handledPlayCount.intValue ||
                        desiredActive.value != controller.currentActive
                    ))
            if (!hasWork) {
                wakeChannel.receive()
            }
            while (
                controller.isRunning ||
                (!controller.reducedMotion && (
                    playHandle.playRequestCount != handledPlayCount.intValue ||
                        desiredActive.value != controller.currentActive
                    ))
            ) {
                withFrameNanos { frameNanos ->
                    val nowMs = frameNanos / 1_000_000.0
                    val targetAct = desiredActive.value
                    if (targetAct != controller.currentActive) {
                        controller.setActive(targetAct, nowMs)
                    }
                    val reqCount = playHandle.playRequestCount
                    if (reqCount != handledPlayCount.intValue) {
                        handledPlayCount.intValue = reqCount
                        controller.play(nowMs)
                    }
                    controller.step(nowMs)
                    frameState.value = controller.currentFrameSnapshot()
                }
            }
        }
    }

    return frameState
}

@Composable
internal fun rememberDuotonePlayPoseState(
    body: DuotoneBody,
    playHandle: KubaiPlayHandle,
    reducedMotion: Boolean = isReducedMotionEnabled(),
): State<DuotonePoseProvider> {
    val controller = remember(body) {
        DuotonePlayController(
            body = body,
            reducedMotion = reducedMotion,
        )
    }
    val poseState = remember(body) { mutableStateOf(controller.currentPoseProvider()) }
    val wakeChannel = remember(body) { Channel<Unit>(Channel.CONFLATED) }
    val handledPlayCount = remember(body, playHandle) { mutableIntStateOf(playHandle.playRequestCount) }

    DisposableEffect(playHandle, wakeChannel) {
        val listener: () -> Unit = { wakeChannel.trySend(Unit) }
        playHandle.addListener(listener)
        onDispose { playHandle.removeListener(listener) }
    }

    val currentPlayCount = playHandle.playRequestCount
    SideEffect {
        if (controller.reducedMotion != reducedMotion) {
            controller.setReducedMotion(reducedMotion)
            if (reducedMotion) {
                handledPlayCount.intValue = currentPlayCount
                poseState.value = controller.currentPoseProvider()
            }
        }
        if (reducedMotion) {
            if (currentPlayCount != handledPlayCount.intValue) {
                handledPlayCount.intValue = currentPlayCount
            }
        } else if (currentPlayCount != handledPlayCount.intValue) {
            wakeChannel.trySend(Unit)
        }
    }

    LaunchedEffect(body, playHandle) {
        while (true) {
            val hasWork = controller.isRunning ||
                (!controller.reducedMotion && playHandle.playRequestCount != handledPlayCount.intValue)
            if (!hasWork) {
                wakeChannel.receive()
            }
            while (
                controller.isRunning ||
                (!controller.reducedMotion && playHandle.playRequestCount != handledPlayCount.intValue)
            ) {
                withFrameNanos { frameNanos ->
                    val nowMs = frameNanos / 1_000_000.0
                    val reqCount = playHandle.playRequestCount
                    if (reqCount != handledPlayCount.intValue) {
                        handledPlayCount.intValue = reqCount
                        controller.play(nowMs)
                    }
                    controller.step(nowMs)
                    poseState.value = controller.currentPoseProvider()
                }
            }
        }
    }

    return poseState
}
