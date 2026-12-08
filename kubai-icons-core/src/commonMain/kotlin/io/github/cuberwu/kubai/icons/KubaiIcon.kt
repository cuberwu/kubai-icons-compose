package io.github.cuberwu.kubai.icons

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.cuberwu.kubai.icons.motion.LayeredChannelIndex
import io.github.cuberwu.kubai.icons.motion.LineMotionEngine
import io.github.cuberwu.kubai.icons.motion.evaluateDuotoneProgress
import io.github.cuberwu.kubai.icons.motion.evaluateLayeredProgress
import io.github.cuberwu.kubai.icons.motion.lineRestPoseProvider
import io.github.cuberwu.kubai.icons.motion.rememberDuotoneRenderState
import io.github.cuberwu.kubai.icons.motion.rememberLayeredRenderState
import io.github.cuberwu.kubai.icons.motion.rememberLinePoseProvider
import io.github.cuberwu.kubai.icons.render.DuotoneRenderer
import io.github.cuberwu.kubai.icons.render.DuotoneRenderer.drawDuotoneIcon
import io.github.cuberwu.kubai.icons.render.LayeredRenderer.drawLayeredIcon
import io.github.cuberwu.kubai.icons.render.LinePathCache
import io.github.cuberwu.kubai.icons.render.LineRenderer.drawLineIconInternal
import io.github.cuberwu.kubai.icons.render.normalizeLineStroke
import io.github.cuberwu.kubai.icons.render.resolveLineVariant

/**
 * Renders any Kubai icon (layered, duotone, or line) using Compose Canvas with controlled [hover]
 * and [active] motion state (R6, R18, D4, D7).
 *
 * This component intentionally does NOT register touch or pointer handlers (`clickable` / `pointerInput`).
 * To trigger one-shot playback from an outer container's click callback instead of [hover], use the
 * [KubaiIcon] overload accepting [KubaiPlayHandle]; to sample a static normalized forward progress,
 * use the [KubaiIcon] overload accepting `progress: Float`.
 *
 * @param icon Top-level icon property from one of the Kubai data packages.
 * @param modifier Standard Compose modifier.
 * @param size Width and height of the icon. Defaults to `24.dp`.
 * @param color Primary accent color. Defaults to [LocalContentColor.current].
 * @param light Optional color for duotone light layers, including their alpha. Defaults to the light tone derived from [color].
 * @param variant Style variant (layered: `COLOR` / `SOFT`; line: `OUTLINE` / `LINE_DUO` / `FILL` / `SOLID_TINT`).
 * @param strokeWidth Line-style stroke width (any value > 0). Defaults to `2f`.
 * @param background Mix target color for line `LINE_DUO` (42%) and `SOLID_TINT` (20%); `null` uses white in light mode and black in dark mode. Ignored by other styles/variants.
 * @param badgeColor Corner badge color (`Default`, `Semantic`, or `Custom`).
 * @param contentDescription Optional accessibility label (upstream `title`). Hidden from screen readers when `null`.
 * @param hover Controlled trigger state.
 * @param active Controlled toggled state for icons with `icon.tap == true`.
 */
@Composable
fun KubaiIcon(
    icon: KubaiIconData,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    color: Color = LocalContentColor.current,
    variant: KubaiVariant? = null,
    strokeWidth: Float = 2f,
    badgeColor: KubaiBadgeColor = KubaiBadgeColor.Default,
    contentDescription: String? = null,
    hover: Boolean = false,
    active: Boolean = false,
    background: Color? = null,
    light: Color? = null,
) {
    KubaiIconImpl(
        icon = icon,
        modifier = modifier,
        size = size,
        color = color,
        variant = variant,
        strokeWidth = strokeWidth,
        background = background,
        light = light,
        badgeColor = badgeColor,
        contentDescription = contentDescription,
        hover = hover,
        active = active,
        playHandle = null,
    )
}

/**
 * Renders any Kubai icon (layered, duotone, or line) using Compose Canvas driven by a one-shot
 * [KubaiPlayHandle] (R6, R12, R18, D4, D7, D19).
 *
 * Mutually exclusive with controlled `hover` and static `progress` per R6; call [KubaiPlayHandle.play]
 * from an outer clickable element to play one complete icon animation cycle.
 *
 * @param icon Top-level icon property from one of the Kubai data packages.
 * @param playHandle One-shot playback handle created via [rememberKubaiPlayHandle].
 * @param modifier Standard Compose modifier.
 * @param size Width and height of the icon. Defaults to `24.dp`.
 * @param color Primary accent color. Defaults to [LocalContentColor.current].
 * @param light Optional color for duotone light layers, including their alpha. Defaults to the light tone derived from [color].
 * @param variant Style variant (layered: `COLOR` / `SOFT`; line: `OUTLINE` / `LINE_DUO` / `FILL` / `SOLID_TINT`).
 * @param strokeWidth Line-style stroke width (any value > 0). Defaults to `2f`.
 * @param background Mix target color for line `LINE_DUO` (42%) and `SOLID_TINT` (20%); `null` uses white in light mode and black in dark mode. Ignored by other styles/variants.
 * @param badgeColor Corner badge color (`Default`, `Semantic`, or `Custom`).
 * @param contentDescription Optional accessibility label (upstream `title`). Hidden from screen readers when `null`.
 * @param active Controlled toggled state for icons with `icon.tap == true`.
 */
@Composable
fun KubaiIcon(
    icon: KubaiIconData,
    playHandle: KubaiPlayHandle,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    color: Color = LocalContentColor.current,
    variant: KubaiVariant? = null,
    strokeWidth: Float = 2f,
    badgeColor: KubaiBadgeColor = KubaiBadgeColor.Default,
    contentDescription: String? = null,
    active: Boolean = false,
    background: Color? = null,
    light: Color? = null,
) {
    KubaiIconImpl(
        icon = icon,
        modifier = modifier,
        size = size,
        color = color,
        variant = variant,
        strokeWidth = strokeWidth,
        background = background,
        light = light,
        badgeColor = badgeColor,
        contentDescription = contentDescription,
        hover = false,
        active = active,
        playHandle = playHandle,
    )
}

/**
 * Renders any Kubai icon (layered, duotone, or line) frozen statically at normalized forward
 * motion [progress] in `[0f, 1f]` without registering any frame-clock animation coroutine (R6, R18, R19).
 *
 * Mutually exclusive with controlled `hover` and one-shot `playHandle`. Non-finite values are treated
 * as `0f`, and finite values are clamped to `[0f, 1f]`. System reduced-motion settings do not block
 * rendering the requested [progress] pose.
 *
 * @param icon Top-level icon property from one of the Kubai data packages.
 * @param progress Normalized forward motion progress (`0f` = rest, `1f` = forward end).
 * @param modifier Standard Compose modifier.
 * @param size Width and height of the icon. Defaults to `24.dp`.
 * @param color Primary accent color. Defaults to [LocalContentColor.current].
 * @param light Optional color for duotone light layers, including their alpha. Defaults to the light tone derived from [color].
 * @param variant Style variant (layered: `COLOR` / `SOFT`; line: `OUTLINE` / `LINE_DUO` / `FILL` / `SOLID_TINT`).
 * @param strokeWidth Line-style stroke width (any value > 0). Defaults to `2f`.
 * @param background Mix target color for line `LINE_DUO` (42%) and `SOLID_TINT` (20%); `null` uses white in light mode and black in dark mode. Ignored by other styles/variants.
 * @param badgeColor Corner badge color (`Default`, `Semantic`, or `Custom`).
 * @param contentDescription Optional accessibility label (upstream `title`). Hidden from screen readers when `null`.
 * @param active Controlled toggled state for icons with `icon.tap == true`.
 */
@Composable
fun KubaiIcon(
    icon: KubaiIconData,
    progress: Float,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    color: Color = LocalContentColor.current,
    variant: KubaiVariant? = null,
    strokeWidth: Float = 2f,
    badgeColor: KubaiBadgeColor = KubaiBadgeColor.Default,
    contentDescription: String? = null,
    active: Boolean = false,
    background: Color? = null,
    light: Color? = null,
) {
    KubaiIconProgressImpl(
        icon = icon,
        progress = progress,
        modifier = modifier,
        size = size,
        color = color,
        variant = variant,
        strokeWidth = strokeWidth,
        background = background,
        light = light,
        badgeColor = badgeColor,
        contentDescription = contentDescription,
        active = active,
    )
}

@Deprecated("Retained for binary compatibility with 0.21.0", level = DeprecationLevel.HIDDEN)
@Composable
fun KubaiIcon(
    icon: KubaiIconData,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    color: Color = LocalContentColor.current,
    variant: KubaiVariant? = null,
    strokeWidth: Float = 2f,
    badgeColor: KubaiBadgeColor = KubaiBadgeColor.Default,
    contentDescription: String? = null,
    hover: Boolean = false,
    active: Boolean = false,
    background: Color? = null,
) {
    KubaiIcon(
        icon = icon,
        modifier = modifier,
        size = size,
        color = color,
        variant = variant,
        strokeWidth = strokeWidth,
        badgeColor = badgeColor,
        contentDescription = contentDescription,
        hover = hover,
        active = active,
        background = background,
        light = null,
    )
}

@Deprecated("Retained for binary compatibility with 0.21.0", level = DeprecationLevel.HIDDEN)
@Composable
fun KubaiIcon(
    icon: KubaiIconData,
    playHandle: KubaiPlayHandle,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    color: Color = LocalContentColor.current,
    variant: KubaiVariant? = null,
    strokeWidth: Float = 2f,
    badgeColor: KubaiBadgeColor = KubaiBadgeColor.Default,
    contentDescription: String? = null,
    active: Boolean = false,
    background: Color? = null,
) {
    KubaiIcon(
        icon = icon,
        playHandle = playHandle,
        modifier = modifier,
        size = size,
        color = color,
        variant = variant,
        strokeWidth = strokeWidth,
        badgeColor = badgeColor,
        contentDescription = contentDescription,
        active = active,
        background = background,
        light = null,
    )
}

@Deprecated("Retained for binary compatibility with 0.21.0", level = DeprecationLevel.HIDDEN)
@Composable
fun KubaiIcon(
    icon: KubaiIconData,
    progress: Float,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    color: Color = LocalContentColor.current,
    variant: KubaiVariant? = null,
    strokeWidth: Float = 2f,
    badgeColor: KubaiBadgeColor = KubaiBadgeColor.Default,
    contentDescription: String? = null,
    active: Boolean = false,
    background: Color? = null,
) {
    KubaiIcon(
        icon = icon,
        progress = progress,
        modifier = modifier,
        size = size,
        color = color,
        variant = variant,
        strokeWidth = strokeWidth,
        badgeColor = badgeColor,
        contentDescription = contentDescription,
        active = active,
        background = background,
        light = null,
    )
}

@Deprecated("Retained for binary compatibility with 0.19.0", level = DeprecationLevel.HIDDEN)
@Composable
fun KubaiIcon(
    icon: KubaiIconData,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    color: Color = LocalContentColor.current,
    variant: KubaiVariant? = null,
    strokeWidth: Float = 2f,
    badgeColor: KubaiBadgeColor = KubaiBadgeColor.Default,
    contentDescription: String? = null,
    hover: Boolean = false,
    active: Boolean = false,
) {
    KubaiIcon(
        icon = icon,
        modifier = modifier,
        size = size,
        color = color,
        variant = variant,
        strokeWidth = strokeWidth,
        badgeColor = badgeColor,
        contentDescription = contentDescription,
        hover = hover,
        active = active,
        background = null,
    )
}

@Deprecated("Retained for binary compatibility with 0.19.0", level = DeprecationLevel.HIDDEN)
@Composable
fun KubaiIcon(
    icon: KubaiIconData,
    playHandle: KubaiPlayHandle,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    color: Color = LocalContentColor.current,
    variant: KubaiVariant? = null,
    strokeWidth: Float = 2f,
    badgeColor: KubaiBadgeColor = KubaiBadgeColor.Default,
    contentDescription: String? = null,
    active: Boolean = false,
) {
    KubaiIcon(
        icon = icon,
        playHandle = playHandle,
        modifier = modifier,
        size = size,
        color = color,
        variant = variant,
        strokeWidth = strokeWidth,
        badgeColor = badgeColor,
        contentDescription = contentDescription,
        active = active,
        background = null,
    )
}

private fun buildIconSemanticsModifier(contentDescription: String?): Modifier =
    if (contentDescription != null) {
        Modifier.semantics {
            this.contentDescription = contentDescription
            this.role = Role.Image
        }
    } else {
        Modifier.clearAndSetSemantics {
            hideFromAccessibility()
        }
    }

@Composable
private fun resolveLineBackground(background: Color?): Color =
    background ?: if (isSystemInDarkTheme()) Color.Black else Color.White

@Composable
private fun KubaiIconImpl(
    icon: KubaiIconData,
    modifier: Modifier,
    size: Dp,
    color: Color,
    variant: KubaiVariant?,
    strokeWidth: Float,
    background: Color?,
    light: Color?,
    badgeColor: KubaiBadgeColor,
    contentDescription: String?,
    hover: Boolean,
    active: Boolean,
    playHandle: KubaiPlayHandle?,
) {
    val semanticsModifier = buildIconSemanticsModifier(contentDescription)

    val duotoneRenderState = when (val body = icon.body) {
        is DuotoneBody -> rememberDuotoneRenderState(
            body = body,
            hover = hover,
            playHandle = playHandle,
        )

        else -> null
    }
    val linePoseProvider = (icon.body as? LineBody)?.let { lineBody ->
        rememberLinePoseProvider(
            body = lineBody,
            variant = variant,
            strokeWidth = strokeWidth,
            hover = hover,
            playHandle = playHandle,
        )
    }
    val linePathCache = (icon.body as? LineBody)?.let { lineBody ->
        remember(lineBody) { LinePathCache() }
    }
    val lineBackground = if (icon.body is LineBody) resolveLineBackground(background) else Color.White

    val layeredRenderState = when (val body = icon.body) {
        is LayeredBody -> rememberLayeredRenderState(
            body = body,
            tap = icon.tap,
            hover = hover,
            active = active,
            playHandle = playHandle,
        )

        else -> null
    }
    val layeredTextMeasurer = if (icon.body is LayeredBody) rememberTextMeasurer() else null

    Canvas(
        modifier = modifier
            .size(size)
            .then(semanticsModifier),
    ) {
        when (val body = icon.body) {
            is DuotoneBody -> {
                val renderState = duotoneRenderState!!
                drawDuotoneIcon(
                    icon = icon,
                    body = body,
                    color = color,
                    light = light,
                    badgeColor = badgeColor,
                    poseProvider = renderState.poseState.value,
                    parsedBody = renderState.parsedBody,
                )
            }

            is LineBody -> {
                drawLineIconInternal(
                    icon = icon,
                    body = body,
                    color = color,
                    variant = variant,
                    strokeWidth = strokeWidth,
                    background = lineBackground,
                    badgeColor = badgeColor,
                    poseProvider = linePoseProvider ?: lineRestPoseProvider(body, variant, strokeWidth),
                    pathCache = linePathCache ?: LinePathCache(),
                )
            }

            is LayeredBody -> {
                val renderState = layeredRenderState!!
                drawLayeredIcon(
                    icon = icon,
                    body = body,
                    color = color,
                    variant = variant,
                    badgeColor = badgeColor,
                    frame = renderState.frameState.value,
                    channelIndex = renderState.channelIndex,
                    textMeasurer = layeredTextMeasurer,
                )
            }
        }
    }
}

@Composable
private fun KubaiIconProgressImpl(
    icon: KubaiIconData,
    progress: Float,
    modifier: Modifier,
    size: Dp,
    color: Color,
    variant: KubaiVariant?,
    strokeWidth: Float,
    background: Color?,
    light: Color?,
    badgeColor: KubaiBadgeColor,
    contentDescription: String?,
    active: Boolean,
) {
    val semanticsModifier = buildIconSemanticsModifier(contentDescription)
    val clampedProgress = if (!progress.isFinite()) 0f else progress.coerceIn(0f, 1f)

    val duotoneParsedBody = (icon.body as? DuotoneBody)?.let { body ->
        remember(body) { DuotoneRenderer.parse(body) }
    }
    val duotonePoseProvider = (icon.body as? DuotoneBody)?.let { body ->
        remember(body, clampedProgress) { evaluateDuotoneProgress(body, clampedProgress) }
    }

    val linePlan = (icon.body as? LineBody)?.let { body ->
        val resolvedVariant = resolveLineVariant(variant)
        val normalizedStroke = normalizeLineStroke(strokeWidth)
        remember(body, resolvedVariant, normalizedStroke) {
            LineMotionEngine.buildPlan(body, resolvedVariant, normalizedStroke)
        }
    }
    val linePoseProvider = linePlan?.let { plan ->
        remember(plan, clampedProgress) { plan.evaluateAtProgress(clampedProgress) }
    }
    val linePathCache = (icon.body as? LineBody)?.let { body ->
        remember(body) { LinePathCache() }
    }
    val lineBackground = if (icon.body is LineBody) resolveLineBackground(background) else Color.White

    val layeredChannelIndex = (icon.body as? LayeredBody)?.let { body ->
        remember(body) { LayeredChannelIndex(body) }
    }
    val layeredFrame = (icon.body as? LayeredBody)?.let { body ->
        val effectiveActive = if (icon.tap) active else false
        remember(body, icon.tap, effectiveActive, clampedProgress) {
            evaluateLayeredProgress(
                body = body,
                progress = clampedProgress,
                active = effectiveActive,
                tap = icon.tap,
            )
        }
    }
    val layeredTextMeasurer = if (icon.body is LayeredBody) rememberTextMeasurer() else null

    Canvas(
        modifier = modifier
            .size(size)
            .then(semanticsModifier),
    ) {
        when (val body = icon.body) {
            is DuotoneBody -> {
                drawDuotoneIcon(
                    icon = icon,
                    body = body,
                    color = color,
                    light = light,
                    badgeColor = badgeColor,
                    poseProvider = duotonePoseProvider!!,
                    parsedBody = duotoneParsedBody!!,
                )
            }

            is LineBody -> {
                drawLineIconInternal(
                    icon = icon,
                    body = body,
                    color = color,
                    variant = variant,
                    strokeWidth = strokeWidth,
                    background = lineBackground,
                    badgeColor = badgeColor,
                    poseProvider = linePoseProvider!!,
                    pathCache = linePathCache ?: LinePathCache(),
                )
            }

            is LayeredBody -> {
                drawLayeredIcon(
                    icon = icon,
                    body = body,
                    color = color,
                    variant = variant,
                    badgeColor = badgeColor,
                    frame = layeredFrame!!,
                    channelIndex = layeredChannelIndex!!,
                    textMeasurer = layeredTextMeasurer,
                )
            }
        }
    }
}
