package io.github.cuberwu.kubai.icons.motion

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.channels.Channel
import io.github.cuberwu.kubai.icons.KubaiPlayHandle
import io.github.cuberwu.kubai.icons.KubaiVariant
import io.github.cuberwu.kubai.icons.LineBody
import io.github.cuberwu.kubai.icons.LineFx
import io.github.cuberwu.kubai.icons.LineFxType
import io.github.cuberwu.kubai.icons.LineLayer
import io.github.cuberwu.kubai.icons.LineSnapshot
import io.github.cuberwu.kubai.icons.platform.isReducedMotionEnabled
import io.github.cuberwu.kubai.icons.render.normalizeLineStroke
import io.github.cuberwu.kubai.icons.render.resolveLineVariant
import io.github.cuberwu.kubai.icons.render.selectLineSnapshot
import io.github.cuberwu.kubai.icons.svg.SvgMatrix
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

private const val TAU: Double = PI * 2.0
private const val SEG_MS: Double = 150.0
private const val HOME_S: Double = 0.42

/**
 * Resolved per-layer pose for line-style icon rendering, faithfully mirroring
 * `packages/core/src/line-motion.js`.
 */
data class LineLayerPose(
    val x: Double = 0.0,
    val y: Double = 0.0,
    val r: Double = 0.0,
    val s: Double = 1.0,
    val sx: Double = 1.0,
    val sy: Double = 1.0,
    val ox: Double = 12.0,
    val oy: Double = 12.0,
    val opacity: Float = 1f,
    /** Stroke draw fraction in `[0, 1]` for non-fill variants; `null` draws full stroke without dash. */
    val strokeDraw: Float? = null,
    /** Geometry scale factor X (`gx`), applied to cached path copies via matrix scaling around `(ox, oy)`. */
    val gx: Double = 1.0,
    /** Geometry scale factor Y (`gy`), applied to cached path copies via matrix scaling around `(ox, oy)`. */
    val gy: Double = 1.0,
    /** Horizontal scan clip position in viewBox coordinates (`clip` in `line-motion.js`). */
    val clipX: Double? = null,
    /** Vertical scan clip position in viewBox coordinates (`clipY` in `line-motion.js`). */
    val clipY: Double? = null,
) {
    val isBent: Boolean
        get() = abs(gx - 1.0) > 1e-6 || abs(gy - 1.0) > 1e-6

    val hasClip: Boolean
        get() = clipX != null || clipY != null

    /**
     * Exact SVG transform matrix matching `transform(p)` in `line-motion.js`:
     * `translate(f(x + ox) f(y + oy)) rotate(f(r)) scale(f(s * sx) f(s * sy)) translate(-ox -oy)`.
     */
    fun toMatrix(): SvgMatrix {
        if (x == 0.0 && y == 0.0 && r == 0.0 && s == 1.0 && sx == 1.0 && sy == 1.0) {
            return SvgMatrix.IDENTITY
        }
        val tx = LineMotionEngine.round3(x + ox).toFloat()
        val ty = LineMotionEngine.round3(y + oy).toFloat()
        val rot = LineMotionEngine.round3(r).toFloat()
        val scaleX = LineMotionEngine.round3(s * sx).toFloat()
        val scaleY = LineMotionEngine.round3(s * sy).toFloat()
        return SvgMatrix.translate(tx, ty) *
            SvgMatrix.rotate(rot) *
            SvgMatrix.scale(scaleX, scaleY) *
            SvgMatrix.translate(-ox.toFloat(), -oy.toFloat())
    }

    companion object {
        val IDENTITY = LineLayerPose()
        val HIDDEN_GHOST = LineLayerPose(opacity = 0f)
    }
}

/**
 * Supplies per-layer poses (`"all"` and every layer `key`) for a line icon frame.
 */
fun interface LinePoseProvider {
    fun poseFor(layerKey: String): LineLayerPose
}

/**
 * Internal extension of [LinePoseProvider] distinguishing normal icon layers (descendants of
 * `<g data-l="all">` which inherit `"all"`'s `gx`/`gy` when not bent themselves) from mask items
 * (inside `<defs><mask>`, which only apply their own `gx`/`gy` bend, matching upstream PR #185).
 */
internal interface MaskAwareLinePoseProvider : LinePoseProvider {
    fun poseForMask(layerKey: String): LineLayerPose
}

/**
 * Internal partial pose matching JS `{ x, y, r, s, sx, sy, gx, gy, a, w, clip, clipY, o }`
 * before merging and defaults are applied.
 */
internal data class RawLinePose(
    val x: Double? = null,
    val y: Double? = null,
    val r: Double? = null,
    val s: Double? = null,
    val sx: Double? = null,
    val sy: Double? = null,
    val a: Double? = null,
    val w: Double? = null,
    val gx: Double? = null,
    val gy: Double? = null,
    val clip: Double? = null,
    val clipY: Double? = null,
    val ox: Double? = null,
    val oy: Double? = null,
) {
    val hasOrigin: Boolean
        get() = ox != null && oy != null

    companion object {
        val EMPTY = RawLinePose()
    }
}

/**
 * Pre-resolved motion plan for a single `(LineBody, variant, strokeWidth)` combination,
 * equivalent to the initialization phase of `attach(svg, fx)` in `line-motion.js`.
 */
class LineMotionPlan internal constructor(
    internal val parts: List<ResolvedPart>,
    internal val targetNames: Set<String>,
    internal val ghostKeys: Set<String>,
    val isFillVariant: Boolean,
    val loops: Boolean,
    val spanMs: Double,
) {
    internal data class ResolvedPart(
        val spec: LineFx,
        val groups: List<List<String>>,
        val lenMs: Double,
        val loops: Boolean,
        val ox: Double?,
        val oy: Double?,
    )

    val hasMotion: Boolean
        get() = parts.isNotEmpty()

    /** Evaluates the rest pose (`paint(0, true)` in `line-motion.js`). */
    fun restPoseProvider(): LinePoseProvider = evaluateInternal(0.0, done = true)

    /**
     * Evaluates the pose at elapsed time [elapsedMs], matching `attach(svg, fx).at(t)` in `line-motion.js`:
     * returns rest when `elapsedMs >= spanMs && !loops`, otherwise paints at `elapsedMs`.
     */
    fun evaluateAtElapsedMs(elapsedMs: Double): LinePoseProvider {
        if (!hasMotion) return restPoseProvider()
        val t = elapsedMs.coerceAtLeast(0.0)
        return if (t >= spanMs && !loops) {
            evaluateInternal(0.0, done = true)
        } else {
            evaluateInternal(t, done = false)
        }
    }

    /**
     * Evaluates a static frame at normalized [progress] in `[0f, 1f]` (R19):
     * non-finite values or `<= 0f` return the rest pose; `> 0f` evaluates at `clamped * spanMs`.
     */
    fun evaluateAtProgress(progress: Float): LinePoseProvider {
        if (!hasMotion || !progress.isFinite() || progress <= 0f) return restPoseProvider()
        val clamped = progress.coerceIn(0f, 1f).toDouble()
        return evaluateAtElapsedMs(clamped * spanMs)
    }

    internal fun evaluateInternal(tMs: Double, done: Boolean): LinePoseProvider {
        if (parts.isEmpty()) {
            return object : MaskAwareLinePoseProvider {
                override fun poseFor(layerKey: String): LineLayerPose =
                    if (layerKey in ghostKeys) LineLayerPose.HIDDEN_GHOST else LineLayerPose.IDENTITY

                override fun poseForMask(layerKey: String): LineLayerPose = poseFor(layerKey)
            }
        }
        val merged = HashMap<String, RawLinePose>(targetNames.size * 2)
        for (part in parts) {
            val n = part.groups.size
            for (i in 0 until n) {
                var q = if (done) {
                    RawLinePose.EMPTY
                } else {
                    LineMotionEngine.evalEffectPose(part.spec, tMs, i, n)
                }
                // In fill variant, stroke-draw converts to fade-in + scale (line-motion.js line 328).
                if (q.w != null && isFillVariant) {
                    val w = q.w
                    q = RawLinePose(a = w, s = 0.7 + 0.3 * w)
                }
                val withOrigin = if (part.ox != null && part.oy != null) {
                    q.copy(ox = part.ox, oy = part.oy)
                } else {
                    q
                }
                for (name in part.groups[i]) {
                    val prev = merged[name]
                    merged[name] = if (prev == null) {
                        LineMotionEngine.mergePose(RawLinePose.EMPTY, withOrigin)
                    } else {
                        LineMotionEngine.mergePose(prev, withOrigin)
                    }
                }
            }
        }

        val resolved = HashMap<String, LineLayerPose>(merged.size * 2)
        for (name in targetNames) {
            val q = merged[name] ?: RawLinePose.EMPTY
            val isGhost = name in ghostKeys
            val opacity = if (q.a != null || isGhost) {
                LineMotionEngine.round3(LineMotionEngine.clamp(q.a ?: 0.0)).toFloat()
            } else {
                1f
            }
            val strokeDraw = if (q.w != null && !isFillVariant) {
                LineMotionEngine.round3(LineMotionEngine.clamp(q.w)).toFloat()
            } else {
                null
            }
            resolved[name] = LineLayerPose(
                x = q.x ?: 0.0,
                y = q.y ?: 0.0,
                r = q.r ?: 0.0,
                s = q.s ?: 1.0,
                sx = q.sx ?: 1.0,
                sy = q.sy ?: 1.0,
                ox = q.ox ?: 12.0,
                oy = q.oy ?: 12.0,
                opacity = opacity,
                strokeDraw = strokeDraw,
                gx = q.gx ?: 1.0,
                gy = q.gy ?: 1.0,
                clipX = q.clip,
                clipY = q.clipY,
            )
        }

        // Upstream PR #185 (`line-motion.js` lines 332-357): each reshaped path takes the bend
        // of its nearest bent ancestor (`data-l` part). A child layer with its own bend (`isBent`)
        // keeps its own `gx`/`gy`/`ox`/`oy`; an unbent normal (non-mask) layer inherits `"all"`'s
        // bend when `allPose.isBent` (including layers not in `targetNames`). Mask items live in
        // `<defs>` outside `<g data-l="all">` and never inherit `"all"`'s bend.
        val allPose = resolved["all"]
        return object : MaskAwareLinePoseProvider {
            override fun poseFor(layerKey: String): LineLayerPose {
                val base = resolved[layerKey]
                    ?: if (layerKey in ghostKeys) LineLayerPose.HIDDEN_GHOST else LineLayerPose.IDENTITY
                if (layerKey != "all" && allPose != null && allPose.isBent && !base.isBent) {
                    return base.copy(
                        gx = allPose.gx,
                        gy = allPose.gy,
                        ox = allPose.ox,
                        oy = allPose.oy,
                    )
                }
                return base
            }

            override fun poseForMask(layerKey: String): LineLayerPose =
                resolved[layerKey]
                    ?: if (layerKey in ghostKeys) LineLayerPose.HIDDEN_GHOST else LineLayerPose.IDENTITY
        }
    }
}

/**
 * Pure, deterministic, clock-testable playback controller for line icons (R11, R12, R13, A11, A19, A20, A21).
 *
 * Semantics ported faithfully from `packages/core/src/line-motion.js`:
 * - Non-looping icons:
 *   - `hover` `false -> true` or `play()` starts from `t = 0` and runs to `spanMs`, then stops at rest.
 *   - `hover` `true -> false` does NOTHING and lets the running animation finish cleanly to rest.
 *   - Retrigger while running restarts from `t = 0`.
 * - Looping icons (`variable`, `turn`):
 *   - Keep looping continuously while `hover == true`.
 *   - Retrigger (`hover` or `play()`) while already running is ignored (no jump/restart).
 *   - When `hover` flips `true -> false`, finishes the CURRENT cycle cleanly and stops at rest.
 *   - One-shot `play()` while `hover == false` plays exactly 1 complete cycle and stops at rest.
 * - `reducedMotion == true`: never starts; if enabled while running, immediately returns to rest.
 */
class LineMotionController(
    val plan: LineMotionPlan,
    reducedMotion: Boolean = false,
) {
    var reducedMotion: Boolean = reducedMotion
        private set

    var isHovered: Boolean = false
        private set

    var isRunning: Boolean = false
        private set

    /** Clock timestamp (ms) when the current playback started, or `null` if awaiting first frame anchor. */
    private var startTimeMs: Double? = null

    /** Elapsed ms at which a looping playback should stop (end of current cycle), or `null` while looping indefinitely. */
    var stopAtElapsedMs: Double? = null
        private set

    val isLooping: Boolean
        get() = plan.loops

    val spanMs: Double
        get() = plan.spanMs

    fun setReducedMotion(enabled: Boolean) {
        reducedMotion = enabled
        if (enabled && isRunning) {
            stop()
        }
    }

    /**
     * Updates controlled `hover` state at clock time [nowMs] (pass `null` to anchor on next [sampleAt]).
     */
    fun setHover(next: Boolean, nowMs: Double? = null) {
        if (next == isHovered) return
        isHovered = next
        if (next) {
            if (isRunning && plan.loops) {
                // Keep looping seamlessly without restarting.
                stopAtElapsedMs = null
                return
            }
            play(nowMs)
        } else if (isRunning && plan.loops) {
            val anchor = startTimeMs
            if (anchor != null && nowMs != null) {
                val elapsed = (nowMs - anchor).coerceAtLeast(0.0)
                stopAtElapsedMs = computeCycleEnd(elapsed, plan.spanMs)
            } else {
                // Will compute exact cycle end on next sampleAt, or stop after 1 cycle if not yet anchored.
                stopAtElapsedMs = plan.spanMs
            }
        }
        // Non-looping icon: hover true -> false does nothing; let it finish playing.
    }

    /**
     * Triggers playback at clock time [nowMs] (pass `null` to anchor on next [sampleAt]).
     */
    fun play(nowMs: Double? = null) {
        if (reducedMotion || !plan.hasMotion) return
        if (nowMs != null && isRunning) {
            // Advance completion check first so a click arriving after a cycle ended starts cleanly.
            sampleAt(nowMs)
        }
        if (isRunning && plan.loops) {
            // Upstream: `if (running && loops) return;`
            if (isHovered) stopAtElapsedMs = null
            return
        }
        isRunning = true
        startTimeMs = nowMs
        stopAtElapsedMs = if (plan.loops) {
            if (isHovered) null else plan.spanMs
        } else {
            plan.spanMs
        }
    }

    /** Immediately stops any running motion and resets to rest. */
    fun stop() {
        isRunning = false
        startTimeMs = null
        stopAtElapsedMs = null
    }

    /**
     * Advances internal state to clock time [nowMs] and returns the pose provider for this instant.
     */
    fun sampleAt(nowMs: Double): LinePoseProvider {
        if (reducedMotion || !isRunning || !plan.hasMotion) {
            if (isRunning) stop()
            return plan.restPoseProvider()
        }
        val start = startTimeMs ?: run {
            startTimeMs = nowMs
            nowMs
        }
        val elapsed = (nowMs - start).coerceAtLeast(0.0)
        if (plan.loops) {
            if (!isHovered) {
                val stopAt = stopAtElapsedMs ?: computeCycleEnd(elapsed, plan.spanMs).also {
                    stopAtElapsedMs = it
                }
                if (elapsed >= stopAt) {
                    stop()
                    return plan.restPoseProvider()
                }
            }
            return plan.evaluateInternal(elapsed, done = false)
        } else {
            if (elapsed >= plan.spanMs) {
                stop()
                return plan.restPoseProvider()
            }
            return plan.evaluateInternal(elapsed, done = false)
        }
    }

    companion object {
        private fun computeCycleEnd(elapsedMs: Double, periodMs: Double): Double {
            if (periodMs <= 0.0) return 0.0
            if (elapsedMs <= 0.0) return periodMs
            return ceil(elapsedMs / periodMs) * periodMs
        }
    }
}

/**
 * Core mathematical & effect engine ported faithfully from upstream `packages/core/src/line-motion.js`.
 */
object LineMotionEngine {
    private val PER_GROUP_TYPES = setOf(
        LineFxType.DRAW,
        LineFxType.VARIABLE,
        LineFxType.TURN,
        LineFxType.LEAF,
        LineFxType.SCAN,
    )

    private val PATH_TOKEN_REGEX = Regex("""[a-zA-Z]|-?(?:\d+\.?\d*|\.\d+)(?:[eE][-+]?\d+)?""")

    private fun commandArgCount(c: Char): Int = when (c) {
        'm' -> 2
        'l' -> 2
        'h' -> 1
        'v' -> 1
        'c' -> 6
        's' -> 4
        'q' -> 4
        't' -> 2
        'a' -> 7
        'z' -> 0
        else -> 0
    }

    fun clamp(v: Double, lo: Double = 0.0, hi: Double = 1.0): Double =
        min(hi, max(lo, v))

    /** Matches JS `+(+v).toFixed(3)` with `-0.0` normalized to `0.0`. */
    fun round3(v: Double): Double {
        if (!v.isFinite()) return 0.0
        val sign = if (v < 0.0) -1.0 else 1.0
        val scaled = floor(abs(v) * 1000.0 + 0.5 + 1e-12)
        val res = sign * (scaled / 1000.0)
        return if (res == 0.0) 0.0 else res
    }

    /** Formats a rounded value cleanly without scientific notation, matching JS `String(+v.toFixed(3))`. */
    internal fun formatRound3(v: Double): String {
        if (!v.isFinite()) return "0"
        val neg = v < 0.0
        val scaled = floor(abs(v) * 1000.0 + 0.5 + 1e-12).toLong()
        if (scaled == 0L) return "0"
        val intPart = scaled / 1000L
        val fracPart = (scaled % 1000L).toInt()
        val prefix = if (neg) "-" else ""
        if (fracPart == 0) return "$prefix$intPart"
        val fracStr = fracPart.toString().padStart(3, '0').trimEnd('0')
        return "$prefix$intPart.$fracStr"
    }

    /** Damped spring impulse (`impulse(t, hz, z)` in `line-motion.js`). */
    fun impulse(t: Double, hz: Double = 1.8, z: Double = 0.42): Double {
        if (t <= 0.0) return 0.0
        val w = TAU * hz
        val wd = w * sqrt(1.0 - z * z)
        val tp = atan(wd / (z * w)) / wd
        val peak = exp(-z * w * tp) * sin(wd * tp)
        return (exp(-z * w * t) * sin(wd * t)) / peak
    }

    /** Damped spring settle from 1 to 0 (`settle(t, hz, z)` in `line-motion.js`). */
    fun settle(t: Double, hz: Double = 2.2, z: Double = 0.55): Double {
        if (t <= 0.0) return 1.0
        val w = TAU * hz
        val wd = w * sqrt(1.0 - z * z)
        return exp(-z * w * t) * (cos(wd * t) + ((z * w) / wd) * sin(wd * t))
    }

    fun easeOut(u: Double): Double {
        val c = clamp(u)
        return 1.0 - (1.0 - c).pow(3.0)
    }

    fun inOut(u: Double): Double {
        val c = clamp(u)
        return if (c < 0.5) 4.0 * c * c * c else 1.0 - (-2.0 * c + 2.0).pow(3.0) / 2.0
    }

    /**
     * Port of `scalePath(d, kx, ky, ox, oy)` from `line-motion.js`:
     * scales path coordinates about `(ox, oy)` while preserving uniform stroke width
     * and flipping arc sweep flags when `kx * ky < 0`.
     */
    fun scalePath(
        d: String,
        kx: Double = 1.0,
        ky: Double = 1.0,
        ox: Double = 12.0,
        oy: Double = 12.0,
    ): String {
        val tok = PATH_TOKEN_REGEX.findAll(d).map { it.value }.toList()
        fun sx(v: Double, rel: Boolean): String = formatRound3(if (rel) v * kx else ox + (v - ox) * kx)
        fun sy(v: Double, rel: Boolean): String = formatRound3(if (rel) v * ky else oy + (v - oy) * ky)

        val out = StringBuilder(d.length + 16)
        var cmd = '\u0000'
        var i = 0
        while (i < tok.length()) {
            val cur = tok[i]
            if (cur.length == 1 && cur[0].isLetter()) {
                cmd = cur[0]
                i++
                out.append(cmd)
                if (commandArgCount(cmd.lowercaseChar()) == 0) continue
            }
            val c = cmd.lowercaseChar()
            val rel = cmd != cmd.uppercaseChar()
            val n = commandArgCount(c)
            if (n == 0 || i + n > tok.size) break

            if (out.isNotEmpty() && !out[out.length - 1].isLetter()) {
                out.append(' ')
            }

            when (c) {
                'h' -> out.append(sx(tok[i].toDouble(), rel))
                'v' -> out.append(sy(tok[i].toDouble(), rel))
                'a' -> {
                    val rx = tok[i].toDouble()
                    val ry = tok[i + 1].toDouble()
                    val rot = tok[i + 2].toDouble()
                    val largeArc = tok[i + 3].toDouble().toInt()
                    val sweep = tok[i + 4].toDouble().toInt()
                    val x = tok[i + 5].toDouble()
                    val y = tok[i + 6].toDouble()
                    val flippedSweep = if (kx * ky < 0.0) 1 - sweep else sweep
                    out.append(formatRound3(abs(rx * kx))).append(' ')
                    out.append(formatRound3(abs(ry * ky))).append(' ')
                    out.append(formatRound3(rot)).append(' ')
                    out.append(largeArc).append(' ')
                    out.append(flippedSweep).append(' ')
                    out.append(sx(x, rel)).append(' ')
                    out.append(sy(y, rel))
                }

                else -> {
                    for (j in 0 until n) {
                        if (j > 0) out.append(' ')
                        val q = tok[i + j].toDouble()
                        out.append(if (j % 2 == 1) sy(q, rel) else sx(q, rel))
                    }
                }
            }
            i += n
        }
        return out.toString()
    }

    private fun List<String>.length(): Int = size

    /**
     * Port of `pathCenter(el)` from `line-motion.js` for `oBadge` pivot computation.
     */
    fun pathCenter(paths: List<String>): Pair<Double, Double> {
        var x0 = Double.POSITIVE_INFINITY
        var y0 = Double.POSITIVE_INFINITY
        var x1 = Double.NEGATIVE_INFINITY
        var y1 = Double.NEGATIVE_INFINITY

        fun add(px: Double, py: Double) {
            if (px < x0) x0 = px
            if (px > x1) x1 = px
            if (py < y0) y0 = py
            if (py > y1) y1 = py
        }

        for (d in paths) {
            val tok = PATH_TOKEN_REGEX.findAll(d).map { it.value }.toList()
            var cmd = '\u0000'
            var i = 0
            var x = 0.0
            var y = 0.0
            var sx = 0.0
            var sy = 0.0
            while (i < tok.size) {
                val cur = tok[i]
                if (cur.length == 1 && cur[0].isLetter()) {
                    cmd = cur[0]
                    i++
                    if (cmd.lowercaseChar() == 'z') {
                        x = sx
                        y = sy
                        continue
                    }
                }
                val c = cmd.lowercaseChar()
                val rel = cmd != cmd.uppercaseChar()
                val n = commandArgCount(c)
                if (n == 0 || i + n > tok.size) break
                when (c) {
                    'h' -> {
                        x = if (rel) x + tok[i].toDouble() else tok[i].toDouble()
                        add(x, y)
                    }

                    'v' -> {
                        y = if (rel) y + tok[i].toDouble() else tok[i].toDouble()
                        add(x, y)
                    }

                    'a' -> {
                        x = if (rel) x + tok[i + 5].toDouble() else tok[i + 5].toDouble()
                        y = if (rel) y + tok[i + 6].toDouble() else tok[i + 6].toDouble()
                        add(x, y)
                    }

                    else -> {
                        var j = 0
                        while (j < n) {
                            val px = if (rel) x + tok[i + j].toDouble() else tok[i + j].toDouble()
                            val py = if (rel) y + tok[i + j + 1].toDouble() else tok[i + j + 1].toDouble()
                            add(px, py)
                            if (j == n - 2) {
                                x = px
                                y = py
                            }
                            j += 2
                        }
                        if (c == 'm') {
                            sx = x
                            sy = y
                            cmd = if (rel) 'l' else 'L'
                        }
                    }
                }
                i += n
            }
        }
        return if (x0 <= x1) {
            round3((x0 + x1) / 2.0) to round3((y0 + y1) / 2.0)
        } else {
            12.0 to 12.0
        }
    }

    /** Resolves target layer groups for one [LineFx] (`groups(spec)` in `line-motion.js`). */
    fun resolveGroups(spec: LineFx): List<List<String>> {
        if (spec.on.isEmpty() || (spec.on.size == 1 && spec.on[0].size == 1 && spec.on[0][0] == "all")) {
            return listOf(listOf("all"))
        }
        return if (spec.by || spec.t in PER_GROUP_TYPES) {
            spec.on
        } else {
            listOf(spec.on.flatten())
        }
    }

    /** Whether [type] loops continuously while hovered (`EFFECTS[t].loop` in `line-motion.js`). */
    fun isLoopEffect(type: LineFxType): Boolean =
        type == LineFxType.VARIABLE || type == LineFxType.TURN

    /** Duration (or single-cycle period for looping effects) in ms (`EFFECTS[t].len(spec, n)`). */
    fun effectLengthMs(spec: LineFx, groupCount: Int): Double = when (spec.t) {
        LineFxType.BOUNCE ->
            720.0 + if (spec.by) (groupCount - 1) * (spec.stagger?.toDouble() ?: 90.0) else 0.0

        LineFxType.BEAT -> 760.0

        LineFxType.WIGGLE -> 1000.0 + (spec.delay?.toDouble() ?: 0.0)

        LineFxType.SHAKE -> spec.ms?.toDouble() ?: 520.0

        LineFxType.ROTATE -> {
            val deg = spec.deg?.toDouble() ?: 360.0
            if (abs(deg) >= 180.0) 1050.0 else 820.0
        }

        LineFxType.FLIP -> 820.0 * (spec.turns?.toDouble() ?: 1.0)

        LineFxType.ORBIT -> 700.0 * (spec.turns?.toDouble() ?: 1.0)

        LineFxType.DRAW -> 380.0 + (groupCount - 1) * (spec.stagger?.toDouble() ?: 150.0) + 40.0

        LineFxType.VARIABLE -> 120.0 + groupCount * (spec.step?.toDouble() ?: 160.0) + 460.0

        LineFxType.FROM ->
            760.0 + (spec.delay?.toDouble() ?: 0.0) +
                if (spec.by) (groupCount - 1) * (spec.stagger?.toDouble() ?: 80.0) else 0.0

        LineFxType.KEYS -> {
            val ms = spec.ms?.toDouble()
            if (ms != null && ms != 0.0) {
                ms + HOME_S * 1000.0
            } else {
                val maxKeys = listOfNotNull(
                    spec.x?.size,
                    spec.y?.size,
                    spec.r?.size,
                    spec.s?.size,
                    spec.sx?.size,
                    spec.sy?.size,
                    spec.gx?.size,
                    spec.gy?.size,
                    spec.a?.size,
                ).fold(1) { acc, sz -> max(acc, sz) }
                190.0 + (maxKeys - 1) * SEG_MS + HOME_S * 1000.0 + if (spec.by) 70.0 else 0.0
            }
        }

        LineFxType.TURN -> spec.ms?.toDouble() ?: 1100.0

        LineFxType.LEAF -> (spec.ms?.toDouble() ?: 560.0) + (groupCount - 1) * (spec.stagger?.toDouble() ?: 200.0)

        LineFxType.SCAN -> 2.0 * (spec.ms?.toDouble() ?: 460.0) + (spec.hold?.toDouble() ?: 200.0) + 120.0
    }

    /** Evaluates one effect's raw pose at `t` ms for group `i` of `n` (`EFFECTS[t].pose(spec, t, i, n)`). */
    internal fun evalEffectPose(spec: LineFx, t: Double, i: Int, n: Int): RawLinePose = when (spec.t) {
        LineFxType.BOUNCE -> {
            val stagger = spec.stagger?.toDouble() ?: 90.0
            val u = (t - if (spec.by) i * stagger else 0.0) / 1000.0
            val amp = spec.amp?.toDouble() ?: 1.6
            val lift = impulse(u - 0.07, 1.9, 0.45)
            val pre = if (u > 0.0 && u < 0.07) sin((PI * u) / 0.07) else 0.0
            val land = impulse(u - 0.07, 3.8, 0.5)
            RawLinePose(
                y = if (spec.dir == "down") amp * lift else -amp * max(lift, -0.35),
                sy = 1.0 - 0.07 * pre + 0.03 * max(land, -0.6),
                sx = 1.0 + 0.04 * pre,
            )
        }

        LineFxType.BEAT -> {
            fun pulse(c: Double): Double {
                val u = (t - c) / 200.0
                if (u <= 0.0 || u >= 1.0) return 0.0
                val s = sin(PI * u)
                return s * s
            }
            val tail = impulse((t - 420.0) / 1000.0, 3.0, 0.5)
            val amp = spec.amp?.toDouble() ?: 0.12
            RawLinePose(
                s = 1.0 + amp * pulse(0.0) + amp * 0.7 * pulse(240.0) + 0.015 * max(0.0, tail),
            )
        }

        LineFxType.WIGGLE -> {
            val u = (t - (spec.delay?.toDouble() ?: 0.0)) / 1000.0
            if (u <= 0.0) {
                RawLinePose.EMPTY
            } else {
                val hz = spec.hz?.toDouble() ?: 3.0
                val env = exp(-u * 3.6) * clamp(u / 0.05)
                val deg = spec.deg?.toDouble() ?: 10.0
                RawLinePose(r = deg * env * sin(TAU * hz * u))
            }
        }

        LineFxType.SHAKE -> {
            val len = spec.ms?.toDouble() ?: 520.0
            val u = t / len
            val ampX = spec.x?.firstOrNull()?.toDouble() ?: 0.7
            RawLinePose(x = ampX * sin(TAU * 7.0 * u) * sin(PI * clamp(u)))
        }

        LineFxType.ROTATE -> {
            val u = t / 1000.0
            val deg = spec.deg?.toDouble() ?: 360.0
            val big = abs(deg) >= 180.0
            val len = if (big) 1050.0 else 820.0
            val r = deg * (1.0 - settle(u, if (big) 1.25 else 1.9, if (big) 0.62 else 0.5))
            val dip = spec.dip?.toDouble()
            val s = if (dip != null && dip != 0.0) {
                1.0 - dip * clamp(t / 50.0) * clamp((len - t) / 260.0)
            } else {
                null
            }
            RawLinePose(r = r, s = s)
        }

        LineFxType.FLIP -> {
            val turns = spec.turns?.toDouble() ?: 1.0
            val len = 820.0 * turns
            RawLinePose(sx = cos(TAU * turns * inOut(t / len)))
        }

        LineFxType.ORBIT -> {
            val turns = spec.turns?.toDouble() ?: 1.0
            val len = 700.0 * turns
            val q = TAU * turns * inOut(t / len)
            val rad = spec.orbitR?.toDouble() ?: 0.9
            RawLinePose(x = rad * sin(q), y = rad * (cos(q) - 1.0) * 0.9)
        }

        LineFxType.DRAW -> {
            val stagger = spec.stagger?.toDouble() ?: 150.0
            val u = (t - i * stagger) / 380.0
            RawLinePose(w = easeOut(u))
        }

        LineFxType.VARIABLE -> {
            val step = spec.step?.toDouble() ?: 160.0
            val period = 120.0 + n * step + 460.0
            val q = t % period
            val dim = 0.25
            fun fade(v: Double): Double = clamp(v / 120.0)
            val a = if (q < 120.0) {
                1.0 - (1.0 - dim) * fade(q)
            } else {
                val on = q - 120.0 - i * step
                if (spec.mode != "iterative") {
                    if (on < 0.0) dim else dim + (1.0 - dim) * fade(on)
                } else {
                    val lit = when {
                        on < 0.0 -> 0.0
                        on < step * 1.5 -> fade(on)
                        else -> 1.0 - fade(on - step * 1.5)
                    }
                    val end = period - 140.0
                    dim + (1.0 - dim) * max(lit, if (q > end) fade(q - end) else 0.0)
                }
            }
            RawLinePose(a = a)
        }

        LineFxType.FROM -> {
            val delay = spec.delay?.toDouble() ?: 0.0
            val stagger = spec.stagger?.toDouble() ?: 80.0
            val u = (t - delay - if (spec.by) i * stagger else 0.0) / 1000.0
            val k = settle(max(u, 0.0), spec.hz?.toDouble() ?: 2.2, spec.z?.toDouble() ?: 0.55)
            fun channel(vals: List<Float>?, rest: Double): Double? {
                val v = vals?.firstOrNull()?.toDouble() ?: return null
                return rest + (v - rest) * k
            }
            val alpha = spec.a?.firstOrNull()?.toDouble()?.let { a0 ->
                a0 + (1.0 - a0) * easeOut(u / 0.18)
            }
            RawLinePose(
                x = channel(spec.x, 0.0),
                y = channel(spec.y, 0.0),
                r = channel(spec.r, 0.0),
                s = channel(spec.s, 1.0),
                sx = channel(spec.sx, 1.0),
                sy = channel(spec.sy, 1.0),
                gx = channel(spec.gx, 1.0),
                gy = channel(spec.gy, 1.0),
                a = alpha,
            )
        }

        LineFxType.KEYS -> evalKeysPose(spec, t, i)

        LineFxType.TURN -> {
            val len = spec.ms?.toDouble() ?: 1100.0
            val rad = PI / 180.0
            val at = (spec.at?.getOrNull(i) ?: 0f).toDouble()
            val step = spec.step?.toDouble() ?: 0.0
            val q = at + step * ((t % len) / len)
            val e0 = spec.edge0?.toDouble() ?: 70.0
            val e1 = spec.edge1?.toDouble() ?: 90.0
            val off = abs(((q + 540.0) % 360.0) - 180.0)
            RawLinePose(
                gx = sin(q * rad) / sin(at * rad),
                a = 1.0 - clamp((off - e0) / (e1 - e0)),
            )
        }

        LineFxType.LEAF -> {
            val stagger = spec.stagger?.toDouble() ?: 200.0
            val len = spec.ms?.toDouble() ?: 560.0
            val u = (t - i * stagger) / len
            if (u <= 0.0 || u >= 1.0) {
                RawLinePose(a = 0.0)
            } else {
                val fold = cos(PI * inOut(u))
                if (spec.axis == "y") {
                    RawLinePose(gy = fold, a = 1.0)
                } else {
                    RawLinePose(gx = fold, a = 1.0)
                }
            }
        }

        LineFxType.SCAN -> {
            val sMs = spec.ms?.toDouble() ?: 460.0
            val hMs = spec.hold?.toDouble() ?: 200.0
            val fMs = 90.0
            val yAxis = spec.axis == "y"
            val p0 = (if (yAxis) spec.y0 else spec.x0)?.toDouble() ?: 3.0
            val p1 = (if (yAxis) spec.y1 else spec.x1)?.toDouble() ?: 21.0
            val back = t >= sMs + hMs
            val u = if (back) (t - sMs - hMs) / sMs else t / sMs
            val pos = when {
                t < sMs -> p1 + (p0 - p1) * inOut(u)
                back -> p0 + (p1 - p0) * inOut(u)
                else -> p0
            }
            if (i > 0) {
                if (yAxis) RawLinePose(clipY = pos) else RawLinePose(clip = pos)
            } else {
                val a = if (back) {
                    clamp((t - sMs - hMs) / fMs) * (1.0 - clamp((t - 2.0 * sMs - hMs) / 120.0))
                } else {
                    clamp(t / 60.0) * (1.0 - clamp((t - sMs + fMs) / fMs))
                }
                if (yAxis) RawLinePose(y = pos - 12.0, a = a) else RawLinePose(x = pos - 12.0, a = a)
            }
        }
    }

    private fun evalKeysPose(spec: LineFx, tIn: Double, i: Int): RawLinePose {
        val kMax = listOfNotNull(
            spec.x?.size,
            spec.y?.size,
            spec.r?.size,
            spec.s?.size,
            spec.sx?.size,
            spec.sy?.size,
            spec.gx?.size,
            spec.gy?.size,
            spec.a?.size,
        ).fold(1) { acc, sz -> max(acc, sz) }

        val t = tIn - if (spec.by) i * (spec.stagger?.toDouble() ?: 70.0) else 0.0
        val ms = spec.ms?.toDouble()
        val go = if (ms != null && ms != 0.0) ms else 190.0 + (kMax - 1) * SEG_MS

        fun evalChannel(values: List<Float>?, rest: Double, isAlpha: Boolean): Double? {
            if (values == null || values.isEmpty()) return null
            val home = if (isAlpha && spec.ghost) 0.0 else rest
            val pts = DoubleArray(values.size + 1)
            pts[0] = home
            for (idx in values.indices) pts[idx + 1] = values[idx].toDouble()
            val last = pts[values.size]
            if (t <= 0.0) return home
            if (t < go) {
                val seg = go / values.size
                fun way(q: Int): Double = sign(pts[q + 1] - pts[q])
                var a = min(values.size - 1, floor(t / seg).toInt())
                var b = a + 1
                val dir = way(a)
                if (dir != 0.0) {
                    while (a > 0 && way(a - 1) == dir) a--
                    while (b < values.size && way(b) == dir) b++
                }
                val u = (t - a * seg) / ((b - a) * seg)
                val eased = if (a == 0) easeOut(u) else inOut(u)
                return pts[a] + (pts[b] - pts[a]) * eased
            }
            return if (isAlpha) {
                last + (home - last) * easeOut((t - go) / (HOME_S * 600.0))
            } else {
                rest + (last - rest) * settle((t - go) / 1000.0)
            }
        }

        return RawLinePose(
            x = evalChannel(spec.x, 0.0, isAlpha = false),
            y = evalChannel(spec.y, 0.0, isAlpha = false),
            r = evalChannel(spec.r, 0.0, isAlpha = false),
            s = evalChannel(spec.s, 1.0, isAlpha = false),
            sx = evalChannel(spec.sx, 1.0, isAlpha = false),
            sy = evalChannel(spec.sy, 1.0, isAlpha = false),
            gx = evalChannel(spec.gx, 1.0, isAlpha = false),
            gy = evalChannel(spec.gy, 1.0, isAlpha = false),
            a = evalChannel(spec.a, 1.0, isAlpha = true),
        )
    }

    internal fun mergePose(a: RawLinePose, b: RawLinePose): RawLinePose = RawLinePose(
        x = (a.x ?: 0.0) + (b.x ?: 0.0),
        y = (a.y ?: 0.0) + (b.y ?: 0.0),
        r = (a.r ?: 0.0) + (b.r ?: 0.0),
        s = (a.s ?: 1.0) * (b.s ?: 1.0),
        sx = (a.sx ?: 1.0) * (b.sx ?: 1.0),
        sy = (a.sy ?: 1.0) * (b.sy ?: 1.0),
        a = when {
            a.a == null -> b.a
            b.a == null -> a.a
            else -> a.a * b.a
        },
        w = when {
            a.w == null -> b.w
            b.w == null -> a.w
            else -> min(a.w, b.w)
        },
        gx = when {
            a.gx == null -> b.gx
            b.gx == null -> a.gx
            else -> a.gx * b.gx
        },
        gy = when {
            a.gy == null -> b.gy
            b.gy == null -> a.gy
            else -> a.gy * b.gy
        },
        clip = when {
            a.clip == null -> b.clip
            b.clip == null -> a.clip
            else -> min(a.clip, b.clip)
        },
        clipY = when {
            a.clipY == null -> b.clipY
            b.clipY == null -> a.clipY
            else -> min(a.clipY, b.clipY)
        },
        ox = if (b.hasOrigin) b.ox else a.ox,
        oy = if (b.hasOrigin) b.oy else a.oy,
    )

    /**
     * Builds a pre-resolved [LineMotionPlan] matching `attach(svg, fx)` in `line-motion.js`.
     */
    fun buildPlan(
        body: LineBody,
        variant: KubaiVariant? = null,
        strokeWidth: Float = 2f,
    ): LineMotionPlan {
        val resolvedVariant = resolveLineVariant(variant)
        val isFill = resolvedVariant == KubaiVariant.FILL
        val normalizedStroke = normalizeLineStroke(strokeWidth)
        val snap = selectLineSnapshot(body, normalizedStroke)
        val layers = if (isFill) snap.f else snap.o
        return buildPlanForSnapshot(body.fx, snap, layers, isFill)
    }

    private fun buildPlanForSnapshot(
        fxList: List<LineFx>,
        snap: LineSnapshot,
        layers: List<LineLayer>,
        isFill: Boolean,
    ): LineMotionPlan {
        val ghostKeys = HashSet<String>()
        for (l in layers) {
            if (l.ghost) ghostKeys.add(l.key)
        }

        val parts = ArrayList<LineMotionPlan.ResolvedPart>(fxList.size)
        val targetNames = LinkedHashSet<String>()
        var loops = false
        var spanMs = 0.0

        for (given in fxList) {
            val spec = if (isFill && given.fill != null) given.resolvedForFill() else given
            val gs = resolveGroups(spec)
            val partLen = effectLengthMs(spec, gs.size)
            val partLoops = isLoopEffect(spec.t)
            val (ox, oy) = if (spec.oBadge) {
                val firstTarget = gs.firstOrNull()?.firstOrNull()
                if (firstTarget != null) {
                    computeBadgeCenter(firstTarget, snap, layers, isFill)
                } else {
                    12.0 to 12.0
                }
            } else {
                spec.ox?.toDouble() to spec.oy?.toDouble()
            }

            parts.add(
                LineMotionPlan.ResolvedPart(
                    spec = spec,
                    groups = gs,
                    lenMs = partLen,
                    loops = partLoops,
                    ox = ox,
                    oy = oy,
                ),
            )
            if (partLoops) loops = true
            if (partLen > spanMs) spanMs = partLen
            for (g in gs) targetNames.addAll(g)
        }

        return LineMotionPlan(
            parts = parts,
            targetNames = targetNames,
            ghostKeys = ghostKeys,
            isFillVariant = isFill,
            loops = loops,
            spanMs = spanMs,
        )
    }

    private fun computeBadgeCenter(
        layerKey: String,
        snap: LineSnapshot,
        layers: List<LineLayer>,
        isFill: Boolean,
    ): Pair<Double, Double> {
        val layer = layers.firstOrNull { it.key == layerKey }
        if (layer != null) {
            return pathCenter(listOf(layer.d))
        }
        if (!isFill) {
            val extra = snap.x.firstOrNull { it.key == layerKey } ?: snap.a.firstOrNull { it.key == layerKey }
            if (extra != null) {
                return pathCenter(listOf(extra.d))
            }
        }
        return 12.0 to 12.0
    }
}

/**
 * Convenience rest pose provider for a [LineBody] at the given [variant] and [strokeWidth].
 */
fun lineRestPoseProvider(
    body: LineBody,
    variant: KubaiVariant? = null,
    strokeWidth: Float = 2f,
): LinePoseProvider = LineMotionEngine.buildPlan(body, variant, strokeWidth).restPoseProvider()

/**
 * Compose runtime bridge connecting [LineMotionController] to `withFrameNanos`, `hover`,
 * [KubaiPlayHandle], and system reduced-motion settings (R11, R12, R13).
 */
@Composable
internal fun rememberLinePoseProvider(
    body: LineBody,
    variant: KubaiVariant?,
    strokeWidth: Float,
    hover: Boolean,
    playHandle: KubaiPlayHandle?,
): LinePoseProvider {
    val reducedMotion = isReducedMotionEnabled()
    val resolvedVariant = resolveLineVariant(variant)
    val normalizedStroke = normalizeLineStroke(strokeWidth)

    val plan = remember(body, resolvedVariant, normalizedStroke) {
        LineMotionEngine.buildPlan(body, resolvedVariant, normalizedStroke)
    }
    val controller = remember(plan) { LineMotionController(plan, reducedMotion) }
    val wakeChannel = remember(plan) { Channel<Unit>(Channel.CONFLATED) }
    var poseProvider by remember(plan) { mutableStateOf(plan.restPoseProvider()) }
    var lastFrameMs by remember(plan) { mutableDoubleStateOf(Double.NaN) }
    val lastHandledPlayCount = remember(plan, playHandle) {
        mutableIntStateOf(playHandle?.playRequestCount ?: 0)
    }

    DisposableEffect(playHandle, wakeChannel) {
        if (playHandle != null) {
            val listener: () -> Unit = { wakeChannel.trySend(Unit) }
            playHandle.addListener(listener)
            onDispose { playHandle.removeListener(listener) }
        } else {
            onDispose {}
        }
    }

    val currentPlayCount = playHandle?.playRequestCount ?: 0
    SideEffect {
        if (controller.reducedMotion != reducedMotion) {
            controller.setReducedMotion(reducedMotion)
            if (reducedMotion) {
                lastFrameMs = Double.NaN
                lastHandledPlayCount.intValue = currentPlayCount
                poseProvider = plan.restPoseProvider()
            }
        }
        val now = if (lastFrameMs.isNaN()) null else lastFrameMs
        if (hover != controller.isHovered) {
            controller.setHover(hover, now)
            if (controller.isRunning) {
                wakeChannel.trySend(Unit)
            }
        }
        if (playHandle != null && currentPlayCount != lastHandledPlayCount.intValue) {
            if (reducedMotion) {
                lastHandledPlayCount.intValue = currentPlayCount
            } else {
                wakeChannel.trySend(Unit)
            }
        }
    }

    LaunchedEffect(plan, playHandle) {
        while (true) {
            val pendingPlay = playHandle != null &&
                !controller.reducedMotion &&
                playHandle.playRequestCount != lastHandledPlayCount.intValue
            if (!controller.isRunning && !pendingPlay) {
                wakeChannel.receive()
            }
            while (
                controller.isRunning ||
                (playHandle != null &&
                    !controller.reducedMotion &&
                    playHandle.playRequestCount != lastHandledPlayCount.intValue)
            ) {
                withFrameNanos { frameNanos ->
                    val nowMs = frameNanos / 1_000_000.0
                    lastFrameMs = nowMs
                    if (playHandle != null) {
                        val reqCount = playHandle.playRequestCount
                        if (reqCount != lastHandledPlayCount.intValue) {
                            lastHandledPlayCount.intValue = reqCount
                            controller.play(nowMs)
                        }
                    }
                    poseProvider = controller.sampleAt(nowMs)
                }
            }
            lastFrameMs = Double.NaN
            poseProvider = plan.restPoseProvider()
        }
    }

    return remember(plan) {
        object : MaskAwareLinePoseProvider {
            override fun poseFor(layerKey: String): LineLayerPose = poseProvider.poseFor(layerKey)

            override fun poseForMask(layerKey: String): LineLayerPose =
                (poseProvider as? MaskAwareLinePoseProvider)?.poseForMask(layerKey)
                    ?: poseProvider.poseFor(layerKey)
        }
    }
}
