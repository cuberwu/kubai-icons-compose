package io.github.cuberwu.kubai.icons

/**
 * Layer geometry kind matching upstream `icons-line JSON` `k` field (`line.js`).
 */
enum class LineLayerKind {
    /** Stroked open or closed path (`k = "line"`). */
    LINE,

    /** Outer shell: stroked in outline/line-duo/solid-tint, filled+stroked in fill (`k = "shell"`). */
    SHELL,

    /** Always filled solid shape (`k = "solid"`). */
    SOLID,
}

/**
 * Line stroke cap override matching upstream `cap` field (`line.js`).
 */
enum class LineCap {
    ROUND,
    BUTT,
}

/**
 * Explicit stroke knockout cut (`m.cut` in `line.js`).
 */
data class LineCut(
    val d: String,
    val w: Float,
)

/**
 * Masking mode for `line-duo` lit-layer edge clipping (`l.clip` in `line.js`).
 */
enum class LineClipKind {
    IN,
    OUT,
    SIDE,
    STRIP,
}

/**
 * Single `line-duo` clip rule `[key, kind, d?]` (`l.clip` in `line.js`).
 */
data class LineClip(
    val key: String,
    val kind: LineClipKind,
    val d: String? = null,
)

/**
 * Single geometry layer inside a [LineSnapshot] (`snap.o` or `snap.f` in `line.js`).
 */
data class LineLayer(
    val key: String,
    val d: String,
    val k: LineLayerKind = LineLayerKind.LINE,
    val part: String,
    val on: String? = null,
    val lit: Boolean = false,
    val tint: Boolean = false,
    val gap: Boolean = false,
    val occ: Boolean = false,
    val ghost: Boolean = false,
    val cap: LineCap = LineCap.ROUND,
    val sc: Float = 1f,
    val tf: String? = null,
    val cutD: String? = null,
    val cut: LineCut? = null,
    val clip: List<LineClip> = emptyList(),
    val vc: Int? = null,
)

/**
 * Auxiliary under-fill area used by the `solid-tint` variant (`snap.x` and `snap.a` in `line.js`).
 */
data class LineTintFill(
    val key: String,
    val d: String,
    val tf: String? = null,
)

/**
 * Geometry snapshot for one built-in stroke weight (`1.5`, `2`, or `2.5` in `icons-line JSON`).
 */
data class LineSnapshot(
    val o: List<LineLayer>,
    val f: List<LineLayer>,
    val x: List<LineTintFill> = emptyList(),
    val a: List<LineTintFill> = emptyList(),
)

/**
 * Built-in stroke weight snapshots (`w` in upstream `icons-line JSON`: `1.5`, `2`, `2.5`).
 */
data class LineWeights(
    val w15: LineSnapshot,
    val w20: LineSnapshot,
    val w25: LineSnapshot,
)

/**
 * All 14 motion effect types supported by upstream `packages/core/src/line-motion.js`.
 */
enum class LineFxType {
    BOUNCE,
    BEAT,
    WIGGLE,
    SHAKE,
    ROTATE,
    FLIP,
    ORBIT,
    DRAW,
    VARIABLE,
    FROM,
    KEYS,
    TURN,
    LEAF,
    SCAN,
}

/**
 * Per-effect property overrides applied only in the `fill` variant (`spec.fill` in `line-motion.js`).
 * Supports explicit clearing of inherited channel arrays (e.g. `"a": null` in upstream JSON).
 */
data class LineFxFillOverride(
    val on: List<List<String>>? = null,
    val ox: Float? = null,
    val oy: Float? = null,
    val edge0: Float? = null,
    val edge1: Float? = null,
    val x: List<Float>? = null,
    val y: List<Float>? = null,
    val r: List<Float>? = null,
    val s: List<Float>? = null,
    val sx: List<Float>? = null,
    val sy: List<Float>? = null,
    val gx: List<Float>? = null,
    val gy: List<Float>? = null,
    val a: List<Float>? = null,
    val clearX: Boolean = false,
    val clearY: Boolean = false,
    val clearR: Boolean = false,
    val clearS: Boolean = false,
    val clearSx: Boolean = false,
    val clearSy: Boolean = false,
    val clearGx: Boolean = false,
    val clearGy: Boolean = false,
    val clearA: Boolean = false,
    val ms: Float? = null,
    val deg: Float? = null,
    val amp: Float? = null,
    val stagger: Float? = null,
    val delay: Float? = null,
    val step: Float? = null,
    val at: List<Float>? = null,
)

/**
 * Declarative motion effect specification matching upstream `fx` items in `icons-line JSON`
 * and `packages/core/src/line-motion.js`.
 */
data class LineFx(
    val t: LineFxType,
    /** Target layer groups; empty list denotes `"all"`. */
    val on: List<List<String>> = emptyList(),
    val by: Boolean = false,
    val ghost: Boolean = false,
    val ox: Float? = null,
    val oy: Float? = null,
    val oBadge: Boolean = false,
    val amp: Float? = null,
    val dir: String? = null,
    val deg: Float? = null,
    val hz: Float? = null,
    val z: Float? = null,
    val dip: Float? = null,
    val turns: Float? = null,
    /** Orbit radius (`R` in upstream `orbit` effect). */
    val orbitR: Float? = null,
    val ms: Float? = null,
    val hold: Float? = null,
    val delay: Float? = null,
    val stagger: Float? = null,
    val step: Float? = null,
    val mode: String? = null,
    val axis: String? = null,
    val x0: Float? = null,
    val x1: Float? = null,
    val y0: Float? = null,
    val y1: Float? = null,
    val at: List<Float>? = null,
    val edge0: Float? = null,
    val edge1: Float? = null,
    val x: List<Float>? = null,
    val y: List<Float>? = null,
    val r: List<Float>? = null,
    val s: List<Float>? = null,
    val sx: List<Float>? = null,
    val sy: List<Float>? = null,
    val gx: List<Float>? = null,
    val gy: List<Float>? = null,
    val a: List<Float>? = null,
    val fill: LineFxFillOverride? = null,
) {
    /** Returns the effective spec when rendering in the `fill` variant (`{ ...given, ...given.fill }`). */
    fun resolvedForFill(): LineFx {
        val ov = fill ?: return this
        return copy(
            on = ov.on ?: on,
            ox = ov.ox ?: ox,
            oy = ov.oy ?: oy,
            edge0 = ov.edge0 ?: edge0,
            edge1 = ov.edge1 ?: edge1,
            x = if (ov.clearX) null else (ov.x ?: x),
            y = if (ov.clearY) null else (ov.y ?: y),
            r = if (ov.clearR) null else (ov.r ?: r),
            s = if (ov.clearS) null else (ov.s ?: s),
            sx = if (ov.clearSx) null else (ov.sx ?: sx),
            sy = if (ov.clearSy) null else (ov.sy ?: sy),
            gx = if (ov.clearGx) null else (ov.gx ?: gx),
            gy = if (ov.clearGy) null else (ov.gy ?: gy),
            a = if (ov.clearA) null else (ov.a ?: a),
            ms = ov.ms ?: ms,
            deg = ov.deg ?: deg,
            amp = ov.amp ?: amp,
            stagger = ov.stagger ?: stagger,
            delay = ov.delay ?: delay,
            step = ov.step ?: step,
            at = ov.at ?: at,
            fill = null,
        )
    }
}

/**
 * Line-style icon payload preserving upstream `w` (1.5, 2, 2.5 weight snapshots) and `fx` verbatim (R5).
 * Upstream `enter` metadata is intentionally excluded per R5 / non-goals.
 */
data class LineBody(
    val w: LineWeights,
    val fx: List<LineFx> = emptyList(),
) : KubaiIconBody
