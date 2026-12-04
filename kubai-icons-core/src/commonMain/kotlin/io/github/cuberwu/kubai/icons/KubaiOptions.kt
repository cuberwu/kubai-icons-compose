package io.github.cuberwu.kubai.icons

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

/**
 * Visual variant corresponding to upstream `variant` options across layered and line styles (R6).
 */
enum class KubaiVariant {
    /** Layered default look. */
    COLOR,

    /** Layered soft look: lifted fills, deeper outlines, white marks turned deep. */
    SOFT,

    /** Line default look: single-color strokes. */
    OUTLINE,

    /** Line two-tone look: lit parts in a light tone underneath dark strokes. */
    LINE_DUO,

    /** Line filled look: closed shapes filled with details knocked out. */
    FILL,

    /** Line solid-tint look: dark strokes over light-tinted fills. */
    SOLID_TINT,
}

/**
 * Badge ink selection matching upstream `badgeColor` option (R6).
 */
sealed interface KubaiBadgeColor {
    /** Upstream default: monochrome disc on layered, follows icon color on duotone and line. */
    data object Default : KubaiBadgeColor

    /** Uses the icon badge's own semantic color (`icon.tone`). */
    data object Semantic : KubaiBadgeColor

    /** Uses an explicit custom color for the corner badge. */
    data class Custom(val color: Color) : KubaiBadgeColor
}

/**
 * One-shot playback handle owned by caller app code and passed to [KubaiIcon] (R12, D19).
 *
 * Intentionally exposes NO repeated-click policy parameters; repeated calls to [play]
 * follow upstream semantics for each icon style (R12, A20).
 */
@Stable
class KubaiPlayHandle {
    internal var playRequestCount by mutableIntStateOf(0)
        private set

    private val listeners = ArrayList<() -> Unit>(2)

    internal fun addListener(listener: () -> Unit) {
        if (listener !in listeners) {
            listeners.add(listener)
        }
    }

    internal fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    /** Triggers a single complete playback of the icon's motion. */
    fun play() {
        playRequestCount++
        for (i in listeners.indices) {
            listeners[i].invoke()
        }
    }
}

/**
 * Remembers a [KubaiPlayHandle] across recompositions for driving one-shot [KubaiIcon] playback (R12).
 */
@Composable
fun rememberKubaiPlayHandle(): KubaiPlayHandle = remember { KubaiPlayHandle() }
