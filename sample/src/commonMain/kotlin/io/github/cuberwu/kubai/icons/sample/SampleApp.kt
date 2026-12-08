package io.github.cuberwu.kubai.icons.sample

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.cuberwu.kubai.icons.*
import io.github.cuberwu.kubai.icons.layered.Sparkles as LayeredSparkles
import io.github.cuberwu.kubai.icons.line.Moon as LineMoon
import io.github.cuberwu.kubai.icons.line.Search as LineSearch
import io.github.cuberwu.kubai.icons.line.Sun as LineSun
import io.github.cuberwu.kubai.icons.line.X as LineX
import io.github.cuberwu.kubai.icons.platform.LocalReducedMotionOverride
import io.github.cuberwu.kubai.icons.platform.isSystemReducedMotionEnabled

internal val BrandBlue = Color(0xFF5393FF)
internal val DarkCanvasColor = Color(0xFF0B1120)
internal val ContentMaxWidth = 1120.dp
internal val ContentHorizontalPadding = 20.dp

internal data class ColorPreset(val name: String, val hex: String, val color: Color)

internal val SampleColorPresets = listOf(
    ColorPreset("Blue", "0xFF5393FF", Color(0xFF5393FF)),
    ColorPreset("Indigo", "0xFF6366F1", Color(0xFF6366F1)),
    ColorPreset("Violet", "0xFF8B5CF6", Color(0xFF8B5CF6)),
    ColorPreset("Rose", "0xFFF43F5E", Color(0xFFF43F5E)),
    ColorPreset("Amber", "0xFFF59E0B", Color(0xFFF59E0B)),
    ColorPreset("Emerald", "0xFF10B981", Color(0xFF10B981)),
    ColorPreset("Cyan", "0xFF06B6D4", Color(0xFF06B6D4)),
    ColorPreset("Slate", "0xFF334155", Color(0xFF334155)),
)

internal val SampleDuotoneLightPresets = listOf(
    ColorPreset("Amber", "0xFFFDE68A", Color(0xFFFDE68A)),
    ColorPreset("Lavender", "0xFFDDD6FE", Color(0xFFDDD6FE)),
    ColorPreset("Mint", "0xFFA7F3D0", Color(0xFFA7F3D0)),
    ColorPreset("Rose", "0xFFFECDD3", Color(0xFFFECDD3)),
    ColorPreset("Subtle", "0x445393FF", Color(0x445393FF)),
)

internal enum class BadgeColorOption(val label: String) {
    DEFAULT("Default"),
    SEMANTIC("Semantic"),
    CUSTOM("Custom"),
    ;

    fun toKubaiBadgeColor(): KubaiBadgeColor = when (this) {
        DEFAULT -> KubaiBadgeColor.Default
        SEMANTIC -> KubaiBadgeColor.Semantic
        CUSTOM -> KubaiBadgeColor.Custom(Color(0xFF7C3AED))
    }
}

internal data class AppearanceConfig(
    val color: ColorPreset = SampleColorPresets.first(),
    val layeredVariant: KubaiVariant = KubaiVariant.COLOR,
    val lineVariant: KubaiVariant = KubaiVariant.OUTLINE,
    val duotoneLight: ColorPreset? = null,
    val strokeWidth: Float = 2f,
    val badgeOption: BadgeColorOption = BadgeColorOption.SEMANTIC,
) {
    fun variantFor(style: KubaiIconStyle): KubaiVariant? = when (style) {
        KubaiIconStyle.LAYERED -> layeredVariant
        KubaiIconStyle.DUOTONE -> null
        KubaiIconStyle.LINE -> lineVariant
    }
}

internal val KubaiIconStyle.label: String
    get() = when (this) {
        KubaiIconStyle.LAYERED -> "Layered"
        KubaiIconStyle.DUOTONE -> "Duotone"
        KubaiIconStyle.LINE -> "Line"
    }

internal val KubaiVariant.label: String
    get() = when (this) {
        KubaiVariant.COLOR -> "Color"
        KubaiVariant.SOFT -> "Soft"
        KubaiVariant.OUTLINE -> "Line"
        KubaiVariant.LINE_DUO -> "Line duo"
        KubaiVariant.FILL -> "Solid"
        KubaiVariant.SOLID_TINT -> "Solid tint"
    }

internal val LayeredVariants = listOf(KubaiVariant.COLOR, KubaiVariant.SOFT)
internal val LineVariants = listOf(
    KubaiVariant.OUTLINE,
    KubaiVariant.LINE_DUO,
    KubaiVariant.FILL,
    KubaiVariant.SOLID_TINT,
)
internal val StrokeWidthOptions = listOf(1.5f, 2f, 2.5f)

private enum class SampleTab(val label: String) { GALLERY("Icons"), PLAYGROUND("Playground") }

private val SampleLightScheme = lightColorScheme(
    primary = Color(0xFF0F172A),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFF1F5F9),
    onPrimaryContainer = Color(0xFF0F172A),
    secondary = Color(0xFF475569),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFF1F5F9),
    onSecondaryContainer = Color(0xFF0F172A),
    background = Color(0xFFFAFAFC),
    onBackground = Color(0xFF0F172A),
    surface = Color.White,
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFF1F5F9),
    onSurfaceVariant = Color(0xFF64748B),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFAFAFC),
    surfaceContainer = Color(0xFFF8FAFC),
    surfaceContainerHigh = Color(0xFFF1F5F9),
    surfaceContainerHighest = Color(0xFFE2E8F0),
    outline = Color(0xFFCBD5E1),
    outlineVariant = Color(0xFFE2E8F0),
)

private val SampleDarkScheme = darkColorScheme(
    primary = Color(0xFFE2E8F0),
    onPrimary = DarkCanvasColor,
    primaryContainer = Color(0xFF1E293B),
    onPrimaryContainer = Color(0xFFF1F5F9),
    secondary = Color(0xFF94A3B8),
    onSecondary = DarkCanvasColor,
    secondaryContainer = Color(0xFF1E293B),
    onSecondaryContainer = Color(0xFFF1F5F9),
    background = DarkCanvasColor,
    onBackground = Color(0xFFF1F5F9),
    surface = Color(0xFF111827),
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = Color(0xFF1E293B),
    onSurfaceVariant = Color(0xFF94A3B8),
    surfaceContainerLowest = DarkCanvasColor,
    surfaceContainerLow = Color(0xFF111827),
    surfaceContainer = Color(0xFF111827),
    surfaceContainerHigh = Color(0xFF1E293B),
    surfaceContainerHighest = Color(0xFF334155),
    outline = Color(0xFF475569),
    outlineVariant = Color(0xFF1F2937),
)

@Composable
fun SampleApp() {
    var darkTheme by remember { mutableStateOf(false) }
    var activeTab by remember { mutableStateOf(SampleTab.GALLERY) }
    var forceMotionPreview by remember { mutableStateOf(true) }

    val systemReducedMotion = isSystemReducedMotionEnabled()

    CompositionLocalProvider(LocalReducedMotionOverride provides if (forceMotionPreview) false else null) {
        MaterialTheme(colorScheme = if (darkTheme) SampleDarkScheme else SampleLightScheme) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
                    .navigationBarsPadding(),
            ) {
                Surface(color = MaterialTheme.colorScheme.surface) {
                    val brand = @Composable {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            KubaiIcon(icon = LayeredSparkles, size = 22.dp, color = BrandBlue)
                            Text("Kubai Icons", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    val tabs = @Composable {
                        SegmentedChoiceRow(
                            options = SampleTab.entries,
                            selected = activeTab,
                            label = { it.label },
                            onSelect = { activeTab = it },
                        )
                    }
                    val actions = @Composable {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (systemReducedMotion) {
                                SampleChip(
                                    selected = forceMotionPreview,
                                    onClick = { forceMotionPreview = !forceMotionPreview },
                                    label = if (forceMotionPreview) "Motion: On" else "System Motion",
                                )
                            }
                            IconButton(onClick = { darkTheme = !darkTheme }) {
                                KubaiIcon(
                                    icon = if (darkTheme) LineSun else LineMoon,
                                    size = 20.dp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    contentDescription = "Toggle theme",
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier.fillMaxWidth().statusBarsPadding(),
                        contentAlignment = Alignment.Center,
                    ) {
                        BoxWithConstraints(
                            modifier = Modifier
                                .widthIn(max = ContentMaxWidth)
                                .fillMaxWidth()
                                .padding(horizontal = ContentHorizontalPadding, vertical = 10.dp),
                        ) {
                            if (maxWidth >= 560.dp) {
                                Box(modifier = Modifier.fillMaxWidth()) {
                                    Box(Modifier.align(Alignment.CenterStart)) { brand() }
                                    Box(Modifier.align(Alignment.Center)) { tabs() }
                                    Box(Modifier.align(Alignment.CenterEnd)) { actions() }
                                }
                            } else {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        brand()
                                        Spacer(Modifier.weight(1f))
                                        actions()
                                    }
                                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { tabs() }
                                }
                            }
                        }
                    }
                }
                HorizontalDivider()

                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    when (activeTab) {
                        SampleTab.GALLERY -> IconGalleryScreen(darkTheme = darkTheme)
                        SampleTab.PLAYGROUND -> PlaygroundScreen()
                    }
                }
            }
        }
    }
}

@Composable
internal fun AppearanceControls(
    config: AppearanceConfig,
    onChange: (AppearanceConfig) -> Unit,
    style: KubaiIconStyle? = null,
    showBadge: Boolean = true,
) {
    ColorDotRow(
        label = "Color",
        selected = config.color,
        onSelect = { if (it != null) onChange(config.copy(color = it)) },
    )
    if (style == null || style == KubaiIconStyle.LAYERED) {
        OptionRow(
            label = if (style == null) "Layered" else "Variant",
            options = LayeredVariants,
            selected = config.layeredVariant,
            optionLabel = { it.label },
            onSelect = { onChange(config.copy(layeredVariant = it)) },
        )
    }
    if (style == null || style == KubaiIconStyle.DUOTONE) {
        ColorDotRow(
            label = "Light tone",
            autoLabel = "Auto",
            presets = SampleDuotoneLightPresets,
            selected = config.duotoneLight,
            onSelect = { onChange(config.copy(duotoneLight = it)) },
            borderedDots = true,
        )
    }
    if (style == null || style == KubaiIconStyle.LINE) {
        OptionRow(
            label = if (style == null) "Line" else "Variant",
            options = LineVariants,
            selected = config.lineVariant,
            optionLabel = { it.label },
            onSelect = { onChange(config.copy(lineVariant = it)) },
        )
        OptionRow(
            label = "Stroke",
            options = StrokeWidthOptions,
            selected = config.strokeWidth,
            optionLabel = { it.toString() },
            onSelect = { onChange(config.copy(strokeWidth = it)) },
        )
    }
    if (showBadge) {
        OptionRow(
            label = "Badge",
            options = BadgeColorOption.entries,
            selected = config.badgeOption,
            optionLabel = { it.label },
            onSelect = { onChange(config.copy(badgeOption = it)) },
        )
    }
}

@Composable
internal fun <T> SegmentedChoiceRow(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SegmentedButtonDefaults.colors(
        activeContainerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f),
        activeContentColor = MaterialTheme.colorScheme.onSurface,
        activeBorderColor = MaterialTheme.colorScheme.outline,
        inactiveContainerColor = Color.Transparent,
        inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        inactiveBorderColor = MaterialTheme.colorScheme.outlineVariant,
    )
    SingleChoiceSegmentedButtonRow(modifier = modifier) {
        options.forEachIndexed { index, item ->
            SegmentedButton(
                selected = item == selected,
                onClick = { onSelect(item) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                colors = colors,
                contentPadding = PaddingValues(horizontal = 14.dp),
                icon = {},
            ) {
                Text(
                    text = label(item).replace(' ', '\u00A0'),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun CompactSearchBar(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    countText: String,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (focused) 1.25.dp else 1.dp,
            color = if (focused) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = modifier.height(40.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            KubaiIcon(LineSearch, size = 16.dp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    interactionSource = interaction,
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Text(
                text = countText,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (value.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .clickable { onValueChange("") },
                    contentAlignment = Alignment.Center,
                ) {
                    KubaiIcon(LineX, size = 14.dp, color = MaterialTheme.colorScheme.onSurfaceVariant, contentDescription = "Clear")
                }
            }
        }
    }
}

@Composable
internal fun SampleChip(selected: Boolean, onClick: () -> Unit, label: String) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        elevation = null,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = Color.Transparent,
            labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
            selectedContainerColor = Color.Transparent,
            selectedLabelColor = MaterialTheme.colorScheme.onSurface,
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = MaterialTheme.colorScheme.outlineVariant,
            selectedBorderColor = MaterialTheme.colorScheme.onSurfaceVariant,
            borderWidth = 1.dp,
            selectedBorderWidth = 1.25.dp,
        ),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> OptionRow(
    label: String,
    options: List<T>,
    selected: T,
    optionLabel: (T) -> String,
    onSelect: (T) -> Unit,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        OptionLabel(label)
        options.forEach { item ->
            SampleChip(selected = item == selected, onClick = { onSelect(item) }, label = optionLabel(item))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColorDotRow(
    selected: ColorPreset?,
    onSelect: (ColorPreset?) -> Unit,
    presets: List<ColorPreset> = SampleColorPresets,
    label: String? = null,
    autoLabel: String? = null,
    borderedDots: Boolean = false,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        if (label != null) OptionLabel(label)
        if (autoLabel != null) {
            SampleChip(selected = selected == null, onClick = { onSelect(null) }, label = autoLabel)
        }
        presets.forEach { preset ->
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .border(
                        width = if (preset == selected) 2.dp else 0.dp,
                        color = if (preset == selected) MaterialTheme.colorScheme.onSurfaceVariant else Color.Transparent,
                        shape = CircleShape,
                    )
                    .padding(3.dp)
                    .clip(CircleShape)
                    .background(preset.color)
                    .then(
                        if (borderedDots) Modifier.border(0.75.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                        else Modifier,
                    )
                    .clickable { onSelect(preset) },
            )
        }
    }
}

@Composable
internal fun OptionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.width(68.dp),
    )
}

@Composable
internal fun SectionCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    OutlinedCard(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            content = content,
        )
    }
}
