package io.github.cuberwu.kubai.icons.sample

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import io.github.cuberwu.kubai.icons.*
import io.github.cuberwu.kubai.icons.duotone.KubaiDuotoneCatalog
import io.github.cuberwu.kubai.icons.layered.KubaiLayeredCatalog
import io.github.cuberwu.kubai.icons.line.Check as LineCheck
import io.github.cuberwu.kubai.icons.line.Copy as LineCopy
import io.github.cuberwu.kubai.icons.line.KubaiLineCatalog
import io.github.cuberwu.kubai.icons.line.Sliders as LineSliders
import io.github.cuberwu.kubai.icons.line.X as LineX
import kotlinx.coroutines.delay

private enum class InspectorMode(val label: String) { PLAY("Play"), HOVER("Hover"), PROGRESS("Progress") }

private data class CatalogGroups(val baseIndices: List<Int>, val variantsByBase: Map<String, List<Int>>)

@OptIn(KubaiFullCatalogApi::class)
private fun buildCatalogGroups(catalog: KubaiIconCatalog): CatalogGroups {
    val baseIndices = mutableListOf<Int>()
    val byBase = linkedMapOf<String, MutableList<Int>>()
    catalog.entries.forEachIndexed { index, entry ->
        val bucket = byBase.getOrPut(entry.baseName ?: entry.name) { mutableListOf() }
        if (entry.baseName == null) {
            baseIndices += index
            bucket.add(0, index)
        } else {
            bucket += index
        }
    }
    return CatalogGroups(baseIndices, byBase)
}

@OptIn(KubaiFullCatalogApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun IconGalleryScreen(darkTheme: Boolean) {
    var selectedStyle by remember { mutableStateOf(KubaiIconStyle.LAYERED) }
    var query by remember { mutableStateOf("") }
    var selectedColor by remember { mutableStateOf(SampleColorPresets.first()) }
    var layeredVariant by remember { mutableStateOf(KubaiVariant.COLOR) }
    var lineVariant by remember { mutableStateOf(KubaiVariant.OUTLINE) }
    var inspectingIndex by remember { mutableStateOf<Int?>(null) }

    val catalogs = remember {
        mapOf(
            KubaiIconStyle.LAYERED to KubaiLayeredCatalog,
            KubaiIconStyle.DUOTONE to KubaiDuotoneCatalog,
            KubaiIconStyle.LINE to KubaiLineCatalog,
        )
    }
    val groupsByStyle = remember { catalogs.mapValues { (_, cat) -> buildCatalogGroups(cat) } }
    val catalog = catalogs.getValue(selectedStyle)
    val groups = groupsByStyle.getValue(selectedStyle)
    val activeVariant = when (selectedStyle) {
        KubaiIconStyle.LAYERED -> layeredVariant
        KubaiIconStyle.DUOTONE -> null
        KubaiIconStyle.LINE -> lineVariant
    }

    val filteredIndices = remember(selectedStyle, query) {
        val terms = query.trim().lowercase().split(' ').filter { it.isNotEmpty() }
        if (terms.isEmpty()) return@remember groups.baseIndices

        fun KubaiCatalogEntry.matches() = terms.all { it in name.lowercase() || it in propertyName.lowercase() }
        val matchedRoots = hashSetOf<String>()
        val matches = mutableListOf<Int>()
        for (idx in groups.baseIndices) {
            val entry = catalog.entries[idx]
            if (entry.matches()) {
                matchedRoots += entry.name
                matches += idx
            }
        }
        catalog.entries.forEachIndexed { idx, entry ->
            if (entry.baseName != null && entry.baseName !in matchedRoots && entry.matches()) matches += idx
        }
        matches.apply { sort() }
    }

    val gridState = rememberLazyGridState()
    LaunchedEffect(selectedStyle, query) { gridState.scrollToItem(0) }
    val tileBackground = MaterialTheme.colorScheme.surface

    Column(modifier = Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(
                    modifier = Modifier
                        .widthIn(max = ContentMaxWidth)
                        .fillMaxWidth()
                        .padding(horizontal = ContentHorizontalPadding, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        CompactSearchBar(
                            value = query,
                            onValueChange = { query = it },
                            placeholder = "Search icons...",
                            countText = filteredIndices.size.toString(),
                            modifier = Modifier.weight(1f).widthIn(min = 240.dp),
                        )

                        SegmentedChoiceRow(
                            options = KubaiIconStyle.entries,
                            selected = selectedStyle,
                            label = { "${it.label} ${groupsByStyle.getValue(it).baseIndices.size}" },
                            onSelect = {
                                selectedStyle = it
                                inspectingIndex = null
                            },
                        )
                    }

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        ColorDotRow(selected = selectedColor, onSelect = { if (it != null) selectedColor = it })

                        when (selectedStyle) {
                            KubaiIconStyle.LAYERED -> LayeredVariants.forEach { v ->
                                SampleChip(selected = layeredVariant == v, onClick = { layeredVariant = v }, label = v.label)
                            }
                            KubaiIconStyle.LINE -> LineVariants.forEach { v ->
                                SampleChip(selected = lineVariant == v, onClick = { lineVariant = v }, label = v.label)
                            }
                            KubaiIconStyle.DUOTONE -> Unit
                        }

                        Spacer(Modifier.weight(1f))
                        Text(
                            text = "Click to play · Long-press to inspect",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        HorizontalDivider()

        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            if (filteredIndices.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text("No icons matched your search", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = { query = "" }) { Text("Clear") }
                }
            } else {
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Adaptive(minSize = 108.dp),
                    contentPadding = PaddingValues(horizontal = ContentHorizontalPadding, vertical = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.widthIn(max = ContentMaxWidth).fillMaxSize(),
                ) {
                    items(filteredIndices, key = { "${selectedStyle.name}:$it" }) { index ->
                        val entry = catalog.entries[index]
                        val variantCount = if (entry.baseName == null) (groups.variantsByBase[entry.name]?.size ?: 1) - 1 else 0
                        IconGridTile(
                            catalog = catalog,
                            index = index,
                            entry = entry,
                            variantCount = variantCount,
                            accentColor = selectedColor.color,
                            variant = activeVariant,
                            lineBackground = tileBackground,
                            onInspect = { inspectingIndex = index },
                        )
                    }
                }
            }
        }
    }

    val currentIndex = inspectingIndex
    if (currentIndex != null && currentIndex < catalog.size) {
        val currentEntry = catalog.entries[currentIndex]
        val rootName = currentEntry.baseName ?: currentEntry.name
        IconInspectorDialog(
            catalog = catalog,
            index = currentIndex,
            groupIndices = groups.variantsByBase[rootName] ?: listOf(currentIndex),
            initialConfig = AppearanceConfig(
                color = selectedColor,
                layeredVariant = layeredVariant,
                lineVariant = lineVariant,
            ),
            initialDarkStage = darkTheme,
            onDismiss = { inspectingIndex = null },
        )
    }
}

@OptIn(KubaiFullCatalogApi::class, ExperimentalFoundationApi::class)
@Composable
private fun IconGridTile(
    catalog: KubaiIconCatalog,
    index: Int,
    entry: KubaiCatalogEntry,
    variantCount: Int,
    accentColor: Color,
    variant: KubaiVariant?,
    lineBackground: Color?,
    onInspect: () -> Unit,
) {
    val icon = remember(catalog.style, index) { catalog[index] }
    val playHandle = remember(catalog.style, index) { KubaiPlayHandle() }
    val interaction = remember(catalog.style, index) { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()

    OutlinedCard {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    interactionSource = interaction,
                    indication = null,
                    onClick = { playHandle.play() },
                    onLongClick = onInspect,
                ),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                KubaiIcon(
                    icon = icon,
                    playHandle = playHandle,
                    size = 34.dp,
                    color = accentColor,
                    variant = variant,
                    badgeColor = KubaiBadgeColor.Semantic,
                    background = lineBackground,
                )
                Text(
                    text = entry.name,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }

            if (variantCount > 0) {
                Text(
                    text = "+$variantCount",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.TopStart).padding(6.dp),
                )
            }

            if (hovered) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .size(24.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .clickable(onClick = onInspect),
                    contentAlignment = Alignment.Center,
                ) {
                    KubaiIcon(LineSliders, size = 13.dp, color = MaterialTheme.colorScheme.onSurfaceVariant, contentDescription = "Inspect")
                }
            }
        }
    }
}

@Suppress("DEPRECATION")
@OptIn(KubaiFullCatalogApi::class, ExperimentalLayoutApi::class)
@Composable
private fun IconInspectorDialog(
    catalog: KubaiIconCatalog,
    index: Int,
    groupIndices: List<Int>,
    initialConfig: AppearanceConfig,
    initialDarkStage: Boolean,
    onDismiss: () -> Unit,
) {
    var activeIndex by remember(catalog.style, index) { mutableIntStateOf(index) }
    val entry = catalog.entries[activeIndex]
    val icon = remember(catalog.style, activeIndex) { catalog[activeIndex] }
    val showBadge = entry.baseName != null || icon.tone != null
    val playHandle = remember(catalog.style, activeIndex) { KubaiPlayHandle() }
    val clipboard = LocalClipboardManager.current

    var mode by remember { mutableStateOf(InspectorMode.PLAY) }
    var darkStage by remember { mutableStateOf(initialDarkStage) }
    var config by remember { mutableStateOf(initialConfig) }
    var hoverHold by remember { mutableStateOf(false) }
    var activeState by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0.5f) }
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1500L)
            copied = false
        }
    }

    val stageInteraction = remember { MutableInteractionSource() }
    val stageHovered by stageInteraction.collectIsHoveredAsState()
    val effectiveHover = hoverHold || stageHovered
    val effectiveVariant = config.variantFor(catalog.style)
    val stageBg = if (darkStage) DarkCanvasColor else Color(0xFFF4F6FA)
    val explicitBg = if (catalog.style == KubaiIconStyle.LINE) stageBg else null
    val effectiveBadge = if (showBadge) config.badgeOption.toKubaiBadgeColor() else KubaiBadgeColor.Default
    val duotoneLight = if (catalog.style == KubaiIconStyle.DUOTONE) config.duotoneLight?.color else null

    val snippet = buildUsageSnippet(
        style = catalog.style,
        entry = entry,
        mode = mode,
        config = config,
        showBadge = showBadge,
        active = activeState && icon.tap,
        darkLineBackground = darkStage && catalog.style == KubaiIconStyle.LINE &&
            (config.lineVariant == KubaiVariant.LINE_DUO || config.lineVariant == KubaiVariant.SOLID_TINT),
    )

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth().widthIn(max = 500.dp).heightIn(max = 700.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(entry.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = "${catalog.style.label} · ${entry.propertyName}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        KubaiIcon(LineX, size = 18.dp, color = MaterialTheme.colorScheme.onSurfaceVariant, contentDescription = "Close")
                    }
                }

                // Preview stage
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = stageBg,
                    border = BorderStroke(
                        1.dp,
                        if (mode == InspectorMode.HOVER && effectiveHover) config.color.color.copy(alpha = 0.65f)
                        else MaterialTheme.colorScheme.outlineVariant,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(150.dp)
                        .clickable(interactionSource = stageInteraction, indication = null) {
                            when (mode) {
                                InspectorMode.PLAY -> playHandle.play()
                                InspectorMode.HOVER -> hoverHold = !hoverHold
                                InspectorMode.PROGRESS -> Unit
                            }
                        },
                ) {
                    Box(modifier = Modifier.fillMaxSize().padding(10.dp)) {
                        if (mode != InspectorMode.PROGRESS) {
                            Text(
                                text = if (mode == InspectorMode.HOVER) "hover = $effectiveHover" else "Tap to play",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (darkStage) Color(0xFF94A3B8) else Color(0xFF64748B),
                                modifier = Modifier.align(Alignment.TopStart).padding(4.dp),
                            )
                        }
                        TextButton(
                            onClick = { darkStage = !darkStage },
                            modifier = Modifier.align(Alignment.TopEnd),
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = if (darkStage) Color(0xFFE2E8F0) else Color(0xFF334155),
                            ),
                        ) {
                            Text(if (darkStage) "Dark" else "Light")
                        }
                        Box(modifier = Modifier.align(Alignment.Center)) {
                            when (mode) {
                                InspectorMode.PLAY -> KubaiIcon(
                                    icon = icon, playHandle = playHandle, size = 72.dp, color = config.color.color,
                                    variant = effectiveVariant, strokeWidth = config.strokeWidth, badgeColor = effectiveBadge,
                                    active = activeState, background = explicitBg, light = duotoneLight,
                                )
                                InspectorMode.HOVER -> KubaiIcon(
                                    icon = icon, size = 72.dp, color = config.color.color, variant = effectiveVariant,
                                    strokeWidth = config.strokeWidth, badgeColor = effectiveBadge, hover = effectiveHover,
                                    active = activeState, background = explicitBg, light = duotoneLight,
                                )
                                InspectorMode.PROGRESS -> KubaiIcon(
                                    icon = icon, progress = progress, size = 72.dp, color = config.color.color,
                                    variant = effectiveVariant, strokeWidth = config.strokeWidth, badgeColor = effectiveBadge,
                                    active = activeState, background = explicitBg, light = duotoneLight,
                                )
                            }
                        }
                    }
                }

                SegmentedChoiceRow(
                    options = InspectorMode.entries,
                    selected = mode,
                    label = { it.label },
                    onSelect = { mode = it },
                    modifier = Modifier.fillMaxWidth(),
                )

                when (mode) {
                    InspectorMode.PLAY -> Unit
                    InspectorMode.HOVER -> SwitchRow("Hover", hoverHold) { hoverHold = it }
                    InspectorMode.PROGRESS -> Column {
                        Text("Progress · ${(progress * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Slider(value = progress, onValueChange = { progress = it })
                    }
                }
                if (icon.tap) SwitchRow("Active", activeState) { activeState = it }

                if (groupIndices.size > 1) {
                    HorizontalDivider()
                    Text("Badges (${groupIndices.size})", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        groupIndices.forEach { variantIdx ->
                            val variantIcon = remember(catalog.style, variantIdx) { catalog[variantIdx] }
                            val isCurrent = variantIdx == activeIndex
                            Surface(
                                onClick = { activeIndex = variantIdx },
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(
                                    if (isCurrent) 1.25.dp else 1.dp,
                                    if (isCurrent) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.outlineVariant,
                                ),
                                modifier = Modifier.size(40.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    KubaiIcon(
                                        icon = variantIcon, size = 22.dp, color = config.color.color,
                                        variant = effectiveVariant, strokeWidth = config.strokeWidth,
                                        badgeColor = config.badgeOption.toKubaiBadgeColor(),
                                        background = MaterialTheme.colorScheme.surface, light = duotoneLight,
                                    )
                                }
                            }
                        }
                    }
                }

                HorizontalDivider()
                AppearanceControls(config = config, onChange = { config = it }, style = catalog.style, showBadge = showBadge)

                // Code snippet
                Box(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFF0F172A)).padding(12.dp),
                ) {
                    Text(
                        text = snippet,
                        fontSize = 11.5.sp,
                        lineHeight = 17.sp,
                        fontFamily = FontFamily.Monospace,
                        color = Color(0xFFE2E8F0),
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(end = 68.dp),
                    )
                    TextButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(snippet))
                            copied = true
                        },
                        modifier = Modifier.align(Alignment.TopEnd),
                    ) {
                        KubaiIcon(if (copied) LineCheck else LineCopy, size = 14.dp, color = if (copied) Color(0xFF34D399) else Color(0xFF94A3B8))
                        Spacer(Modifier.size(4.dp))
                        Text(if (copied) "Copied" else "Copy", color = if (copied) Color(0xFF34D399) else Color(0xFFE2E8F0), style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

private fun buildUsageSnippet(
    style: KubaiIconStyle,
    entry: KubaiCatalogEntry,
    mode: InspectorMode,
    config: AppearanceConfig,
    showBadge: Boolean,
    active: Boolean,
    darkLineBackground: Boolean,
): String {
    val variant = config.variantFor(style)
    val args = buildList {
        add("icon = ${entry.propertyName}")
        add(
            when (mode) {
                InspectorMode.PLAY -> "playHandle = playHandle"
                InspectorMode.HOVER -> "hover = isHovered"
                InspectorMode.PROGRESS -> "progress = progress"
            },
        )
        add("color = Color(${config.color.hex})")
        if (style == KubaiIconStyle.LAYERED && variant == KubaiVariant.SOFT) add("variant = KubaiVariant.SOFT")
        else if (style == KubaiIconStyle.LINE && variant != null && variant != KubaiVariant.OUTLINE) add("variant = KubaiVariant.${variant.name}")
        if (style == KubaiIconStyle.DUOTONE && config.duotoneLight != null) add("light = Color(${config.duotoneLight.hex})")
        if (style == KubaiIconStyle.LINE && config.strokeWidth != 2f) add("strokeWidth = ${config.strokeWidth}f")
        if (showBadge) {
            when (config.badgeOption) {
                BadgeColorOption.SEMANTIC -> add("badgeColor = KubaiBadgeColor.Semantic")
                BadgeColorOption.CUSTOM -> add("badgeColor = KubaiBadgeColor.Custom(Color(0xFF7C3AED))")
                BadgeColorOption.DEFAULT -> Unit
            }
        }
        if (active) add("active = true")
        if (darkLineBackground) add("background = Color(0xFF0F172A)")
    }
    return buildString {
        appendLine("import io.github.cuberwu.kubai.icons.KubaiIcon")
        appendLine("import io.github.cuberwu.kubai.icons.${style.name.lowercase()}.${entry.propertyName}")
        appendLine()
        appendLine("KubaiIcon(")
        args.forEach { appendLine("    $it,") }
        append(")")
    }
}
