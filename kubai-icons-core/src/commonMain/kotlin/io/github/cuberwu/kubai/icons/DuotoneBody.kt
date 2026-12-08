package io.github.cuberwu.kubai.icons

/**
 * Color role for a duotone layer (R5). No primary color hex is stored in icon data.
 */
enum class DuotoneTone {
    /** Accent / primary ink (`currentColor`, or badge ink when `part == "badge"`). */
    PRIMARY,

    /** Light tint: primary color mixed at 40% over white (`color-mix(in srgb, currentColor 40%, #fff)`). */
    LIGHT,
}

/**
 * A single knockout cut shape applied to a duotone layer.
 */
data class DuotoneCut(
    val d: String,
    val sw: Float? = null,
)

/**
 * One layer inside an upstream `icons-duotone` JSON definition.
 */
data class DuotoneLayer(
    val n: String,
    val d: String,
    val tone: DuotoneTone = DuotoneTone.PRIMARY,
    val sw: Float? = null,
    val gap: Float? = null,
    val part: String? = null,
    val clip: String? = null,
    val cut: List<DuotoneCut> = emptyList(),
)

/**
 * Initial rest overrides for a layer that differs from the identity rest pose
 * (e.g. hover-only parts starting at `a = 0` or `w = 0`).
 */
data class DuotoneRestPose(
    val x: Float? = null,
    val y: Float? = null,
    val r: Float? = null,
    val s: Float? = null,
    val sx: Float? = null,
    val sy: Float? = null,
    val a: Float? = null,
    val w: Float? = null,
)

/**
 * Upstream `moves[key]` definition for one duotone layer or `"all"`.
 * Scalar targets in upstream JSON are stored as 1-element lists so every
 * animated property shares a uniform keyframe representation.
 */
data class DuotoneMove(
    val x: List<Float>? = null,
    val y: List<Float>? = null,
    val r: List<Float>? = null,
    val s: List<Float>? = null,
    val sx: List<Float>? = null,
    val sy: List<Float>? = null,
    val a: List<Float>? = null,
    val w: List<Float>? = null,
    val ox: Float = 8f,
    val oy: Float = 8f,
    val rest: DuotoneRestPose? = null,
)

/**
 * Duotone icon payload preserving upstream `key`, `layers`, `moves`, and `ms` (R5).
 */
data class DuotoneBody(
    val key: String,
    val layers: List<DuotoneLayer>,
    val moves: Map<String, DuotoneMove> = emptyMap(),
    val ms: Int? = null,
) : KubaiIconBody
