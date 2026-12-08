package io.github.cuberwu.kubai.icons.sample

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.cuberwu.kubai.icons.*
import io.github.cuberwu.kubai.icons.duotone.Bell as DuotoneBell
import io.github.cuberwu.kubai.icons.duotone.BellPlus as DuotoneBellPlus
import io.github.cuberwu.kubai.icons.duotone.Clock as DuotoneClock
import io.github.cuberwu.kubai.icons.layered.Bookmark as LayeredBookmark
import io.github.cuberwu.kubai.icons.layered.Folder as LayeredFolder
import io.github.cuberwu.kubai.icons.layered.FolderPlus as LayeredFolderPlus
import io.github.cuberwu.kubai.icons.layered.Gauge as LayeredGauge
import io.github.cuberwu.kubai.icons.line.Download as LineDownload
import io.github.cuberwu.kubai.icons.line.FolderPlus as LineFolderPlus
import io.github.cuberwu.kubai.icons.line.Search as LineSearch
import io.github.cuberwu.kubai.icons.line.Wifi as LineWifi

@Composable
internal fun PlaygroundScreen() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .widthIn(max = ContentMaxWidth)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = ContentHorizontalPadding, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            InteractionModesSection()
            AppearanceStudioSection()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InteractionModesSection() {
    var selectedNav by remember { mutableIntStateOf(0) }
    var holdHover by remember { mutableStateOf(false) }
    var bookmarked by remember { mutableStateOf(false) }
    var scrubProgress by remember { mutableFloatStateOf(0.5f) }

    val navItems = remember {
        listOf(
            "Files" to LayeredFolder,
            "Alerts" to DuotoneBell,
            "Search" to LineSearch,
            "Saved" to LayeredBookmark,
        )
    }

    MaterialTheme(
        colorScheme = MaterialTheme.colorScheme.copy(
            primary = BrandBlue,
            onPrimary = Color.White,
        ),
    ) {
        SectionCard {
            Text("Interactions", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            HorizontalDivider()

            // 1. Controlled hover & active
            SectionSubtitle("Hover & Active", "Hover to trigger, tap to toggle")
            NavigationBar(
                containerColor = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp)),
            ) {
                val navColors = NavigationBarItemDefaults.colors(
                    indicatorColor = BrandBlue.copy(alpha = 0.10f),
                    selectedTextColor = BrandBlue,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                navItems.forEachIndexed { idx, (label, icon) ->
                    val interaction = remember { MutableInteractionSource() }
                    val pointerHovered by interaction.collectIsHoveredAsState()
                    val selected = selectedNav == idx
                    NavigationBarItem(
                        selected = selected,
                        onClick = {
                            selectedNav = idx
                            if (idx == 3) bookmarked = !bookmarked
                        },
                        interactionSource = interaction,
                        colors = navColors,
                        label = { Text(label) },
                        icon = {
                            KubaiIcon(
                                icon = icon,
                                size = 24.dp,
                                color = if (selected || pointerHovered) BrandBlue else MaterialTheme.colorScheme.onSurfaceVariant,
                                hover = holdHover || selected || pointerHovered,
                                active = idx == 3 && bookmarked,
                            )
                        },
                    )
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Hover", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = holdHover, onCheckedChange = { holdHover = it })
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Active", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = bookmarked, onCheckedChange = { bookmarked = it })
                }
            }

            HorizontalDivider()

            // 2. One-shot playHandle
            SectionSubtitle("One-shot · playHandle", "Tap to play once")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PlayButton("New Folder", LayeredFolderPlus, BrandBlue)
                PlayButton("Add Alert", DuotoneBellPlus, Color(0xFF6366F1))
                PlayButton("Scan Wi-Fi", LineWifi, Color(0xFF0EA5E9))
            }

            HorizontalDivider()

            // 3. Static progress
            SectionSubtitle("Progress · ${(scrubProgress * 100).toInt()}%", "Drag to scrub")
            Slider(value = scrubProgress, onValueChange = { scrubProgress = it })
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LabeledIcon("Gauge", sublabel = "Layered") {
                        KubaiIcon(LayeredGauge, progress = scrubProgress, size = 38.dp, color = BrandBlue)
                    }
                    LabeledIcon("Clock", sublabel = "Duotone") {
                        KubaiIcon(DuotoneClock, progress = scrubProgress, size = 38.dp, color = BrandBlue)
                    }
                    LabeledIcon("Download", sublabel = "Line") {
                        KubaiIcon(
                            icon = LineDownload,
                            progress = scrubProgress,
                            size = 38.dp,
                            color = BrandBlue,
                            variant = KubaiVariant.LINE_DUO,
                            background = MaterialTheme.colorScheme.surfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayButton(label: String, icon: KubaiIconData, accent: Color) {
    val playHandle = rememberKubaiPlayHandle()
    OutlinedButton(
        onClick = { playHandle.play() },
        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        KubaiIcon(icon = icon, playHandle = playHandle, size = 20.dp, color = accent, badgeColor = KubaiBadgeColor.Semantic)
        Spacer(Modifier.size(8.dp))
        Text(label)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppearanceStudioSection() {
    var config by remember { mutableStateOf(AppearanceConfig(lineVariant = KubaiVariant.LINE_DUO)) }

    SectionCard {
        Text("Appearance", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AppearancePreviewPanel(dark = false, config = config, modifier = Modifier.weight(1f).widthIn(min = 240.dp))
            AppearancePreviewPanel(dark = true, config = config, modifier = Modifier.weight(1f).widthIn(min = 240.dp))
        }

        HorizontalDivider()
        AppearanceControls(config = config, onChange = { config = it })
    }
}

@Composable
private fun AppearancePreviewPanel(dark: Boolean, config: AppearanceConfig, modifier: Modifier = Modifier) {
    val surfaceColor = if (dark) DarkCanvasColor else Color(0xFFF8FAFC)
    val labelColor = if (dark) Color(0xFFCBD5E1) else Color(0xFF475569)
    val badgeColor = config.badgeOption.toKubaiBadgeColor()

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = surfaceColor,
        border = BorderStroke(1.dp, if (dark) Color(0xFF1F2937) else Color(0xFFE5E7EB)),
        modifier = modifier,
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(if (dark) "Dark" else "Light", style = MaterialTheme.typography.labelMedium, color = labelColor)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LabeledIcon("Layered", labelColor) {
                    KubaiIcon(
                        icon = LayeredFolderPlus, size = 40.dp, color = config.color.color,
                        variant = config.layeredVariant, badgeColor = badgeColor,
                    )
                }
                LabeledIcon("Duotone", labelColor) {
                    KubaiIcon(
                        icon = DuotoneBellPlus, size = 40.dp, color = config.color.color,
                        light = config.duotoneLight?.color, badgeColor = badgeColor,
                    )
                }
                LabeledIcon("Line", labelColor) {
                    KubaiIcon(
                        icon = LineFolderPlus, size = 40.dp, color = config.color.color,
                        variant = config.lineVariant, strokeWidth = config.strokeWidth,
                        badgeColor = badgeColor, background = surfaceColor,
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionSubtitle(title: String, description: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun LabeledIcon(
    label: String,
    labelColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    sublabel: String? = null,
    icon: @Composable () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        icon()
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (sublabel != null) MaterialTheme.colorScheme.onSurface else labelColor,
        )
        if (sublabel != null) Text(sublabel, style = MaterialTheme.typography.labelSmall, color = labelColor)
    }
}
