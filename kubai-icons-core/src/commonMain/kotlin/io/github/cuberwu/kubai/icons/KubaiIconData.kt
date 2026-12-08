package io.github.cuberwu.kubai.icons

/**
 * The three visual styles ported from upstream kubai-icons.
 */
enum class KubaiIconStyle {
    LAYERED,
    DUOTONE,
    LINE,
}

/**
 * SVG viewBox bounds in icon canvas coordinates.
 */
data class KubaiViewBox(
    val minX: Float,
    val minY: Float,
    val width: Float,
    val height: Float,
) {
    companion object {
        val LAYERED = KubaiViewBox(0f, -3f, 31f, 31f)
        val DUOTONE = KubaiViewBox(0f, 0f, 16f, 16f)
        val LINE = KubaiViewBox(0f, 0f, 24f, 24f)
    }
}

/**
 * Style-specific icon payload carried inside [KubaiIconData].
 */
sealed interface KubaiIconBody

/**
 * Shared immutable shell for every generated Kubai icon (R5).
 *
 * @property name Exact kebab-case upstream icon name.
 * @property style Icon style ([KubaiIconStyle.LAYERED], [KubaiIconStyle.DUOTONE], [KubaiIconStyle.LINE]).
 * @property viewBox Icon canvas viewBox.
 * @property tap Whether clicking toggles an `active` state (upstream `tap` flag).
 * @property tone Optional ARGB semantic badge color (upstream `tone`, e.g. `0xFF16A34AL`).
 * @property body Style-specific geometry and motion definition.
 */
data class KubaiIconData(
    val name: String,
    val style: KubaiIconStyle,
    val viewBox: KubaiViewBox,
    val tap: Boolean = false,
    val tone: Long? = null,
    val body: KubaiIconBody,
)
