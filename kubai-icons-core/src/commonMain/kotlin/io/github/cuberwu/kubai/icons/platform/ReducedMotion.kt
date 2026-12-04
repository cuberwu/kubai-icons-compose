package io.github.cuberwu.kubai.icons.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf

/**
 * Optional override for reduced-motion behavior (primarily for tests and previews).
 */
val LocalReducedMotionOverride = compositionLocalOf<Boolean?> { null }

/**
 * Reads the platform's "reduce motion" / "remove animations" accessibility preference.
 */
@Composable
expect fun isSystemReducedMotionEnabled(): Boolean

/**
 * Effective reduced-motion flag respecting [LocalReducedMotionOverride] when set.
 */
@Composable
fun isReducedMotionEnabled(): Boolean =
    LocalReducedMotionOverride.current ?: isSystemReducedMotionEnabled()
