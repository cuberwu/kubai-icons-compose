package io.github.cuberwu.kubai.icons.sample

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.cuberwu.kubai.icons.KubaiBadgeColor
import io.github.cuberwu.kubai.icons.KubaiIcon
import io.github.cuberwu.kubai.icons.KubaiVariant
import io.github.cuberwu.kubai.icons.duotone.Bell as DuotoneBell
import io.github.cuberwu.kubai.icons.duotone.BellPlus as DuotoneBellPlus
import io.github.cuberwu.kubai.icons.layered.Bookmark as LayeredBookmark
import io.github.cuberwu.kubai.icons.layered.Folder as LayeredFolder
import io.github.cuberwu.kubai.icons.layered.FolderPlus as LayeredFolderPlus
import io.github.cuberwu.kubai.icons.line.Folder as LineFolder
import io.github.cuberwu.kubai.icons.line.FolderPlus as LineFolderPlus
import io.github.cuberwu.kubai.icons.line.Heart as LineHeart
import io.github.cuberwu.kubai.icons.line.Search as LineSearch
import io.github.cuberwu.kubai.icons.line.Wifi as LineWifi
import io.github.cuberwu.kubai.icons.rememberKubaiPlayHandle

private enum class BadgeColorOption(val label: String) {
    DEFAULT("Default"),
    SEMANTIC("Semantic"),
    CUSTOM("Custom"),
}

/**
 * Sample Compose Multiplatform application showcasing all three Kubai icon styles
 * (layered, duotone, line) across the three core R16 scenarios:
 * 1. Navigation bar (controlled `hover` / selection & `active` state)
 * 2. Action buttons (one-shot `KubaiPlayHandle.play()` on click)
 * 3. Settings list (controlled `hover` hold, `active` toggle, `variant`, `strokeWidth`, `badgeColor`)
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SampleApp() {
    MaterialTheme {
        var selectedTab by remember { mutableIntStateOf(0) }
        var bookmarked by remember { mutableStateOf(false) }
        var holdHover by remember { mutableStateOf(false) }
        var layeredVariant by remember { mutableStateOf(KubaiVariant.COLOR) }
        var lineVariant by remember { mutableStateOf(KubaiVariant.OUTLINE) }
        var lineStrokeWidth by remember { mutableFloatStateOf(2f) }
        var badgeOption by remember { mutableStateOf(BadgeColorOption.DEFAULT) }
        var scrubProgress by remember { mutableFloatStateOf(0.5f) }

        val badgeColor: KubaiBadgeColor = when (badgeOption) {
            BadgeColorOption.DEFAULT -> KubaiBadgeColor.Default
            BadgeColorOption.SEMANTIC -> KubaiBadgeColor.Semantic
            BadgeColorOption.CUSTOM -> KubaiBadgeColor.Custom(Color(0xFF7C3AED))
        }
        val accent = Color(0xFF5393FF)

        val layeredPlay = rememberKubaiPlayHandle()
        val duotonePlay = rememberKubaiPlayHandle()
        val lineHeartPlay = rememberKubaiPlayHandle()
        val lineWifiPlay = rememberKubaiPlayHandle()

        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("Kubai Icons Compose Sample") },
                )
            },
            bottomBar = {
                NavigationBar {
                    NavigationBarItem(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        icon = {
                            KubaiIcon(
                                icon = LayeredFolder,
                                color = accent,
                                variant = layeredVariant,
                                hover = selectedTab == 0,
                            )
                        },
                        label = { Text("Files") },
                    )
                    NavigationBarItem(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        icon = {
                            KubaiIcon(
                                icon = DuotoneBell,
                                color = accent,
                                hover = selectedTab == 1,
                            )
                        },
                        label = { Text("Alerts") },
                    )
                    NavigationBarItem(
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 },
                        icon = {
                            KubaiIcon(
                                icon = LineSearch,
                                color = accent,
                                variant = lineVariant,
                                strokeWidth = lineStrokeWidth,
                                hover = selectedTab == 2,
                            )
                        },
                        label = { Text("Search") },
                    )
                    NavigationBarItem(
                        selected = selectedTab == 3,
                        onClick = {
                            selectedTab = 3
                            bookmarked = !bookmarked
                        },
                        icon = {
                            KubaiIcon(
                                icon = LayeredBookmark,
                                color = accent,
                                variant = layeredVariant,
                                hover = selectedTab == 3,
                                active = bookmarked,
                            )
                        },
                        label = { Text("Saved") },
                    )
                }
            },
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Section 1: Buttons with one-shot KubaiPlayHandle.play()
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    ),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text("Action Buttons (One-Shot Play)", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Tap any button to trigger playHandle.play() without touch listeners inside KubaiIcon.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Button(onClick = { layeredPlay.play() }) {
                                KubaiIcon(
                                    icon = LayeredFolderPlus,
                                    playHandle = layeredPlay,
                                    color = Color.White,
                                    variant = layeredVariant,
                                    badgeColor = badgeColor,
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("New Folder (Layered)")
                            }
                            Button(onClick = { duotonePlay.play() }) {
                                KubaiIcon(
                                    icon = DuotoneBellPlus,
                                    playHandle = duotonePlay,
                                    color = Color.White,
                                    badgeColor = badgeColor,
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Add Alert (Duotone)")
                            }
                            OutlinedButton(onClick = { lineHeartPlay.play() }) {
                                KubaiIcon(
                                    icon = LineHeart,
                                    playHandle = lineHeartPlay,
                                    color = accent,
                                    variant = lineVariant,
                                    strokeWidth = lineStrokeWidth,
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Like (Line)")
                            }
                            OutlinedButton(onClick = { lineWifiPlay.play() }) {
                                KubaiIcon(
                                    icon = LineWifi,
                                    playHandle = lineWifiPlay,
                                    color = accent,
                                    variant = lineVariant,
                                    strokeWidth = lineStrokeWidth,
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Scan Wi-Fi (Loop 1x)")
                            }
                        }
                    }
                }

                // Section 2: Settings List with hover hold, active toggle, variant, strokeWidth, badgeColor
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    ),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "Settings List (Hover Hold & Appearance)",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(16.dp),
                        )
                        HorizontalDivider()

                        ListItem(
                            leadingContent = {
                                KubaiIcon(
                                    icon = LayeredFolderPlus,
                                    size = 24.dp,
                                    color = accent,
                                    variant = layeredVariant,
                                    badgeColor = badgeColor,
                                    hover = holdHover,
                                    contentDescription = "Layered folder with plus badge",
                                )
                            },
                            headlineContent = { Text("Hold Triggered Pose (hover = true)") },
                            supportingContent = { Text("Holds layered and duotone icons in their triggered pose.") },
                            trailingContent = {
                                Switch(checked = holdHover, onCheckedChange = { holdHover = it })
                            },
                        )
                        HorizontalDivider()

                        ListItem(
                            leadingContent = {
                                KubaiIcon(
                                    icon = DuotoneBellPlus,
                                    size = 24.dp,
                                    color = accent,
                                    badgeColor = badgeColor,
                                    hover = holdHover,
                                    contentDescription = "Duotone bell with plus badge",
                                )
                            },
                            headlineContent = { Text("Duotone Notification Preview") },
                            supportingContent = { Text("Follows hover hold switch and badgeColor selection.") },
                        )
                        HorizontalDivider()

                        ListItem(
                            leadingContent = {
                                KubaiIcon(
                                    icon = LineFolderPlus,
                                    size = 24.dp,
                                    color = accent,
                                    variant = lineVariant,
                                    strokeWidth = lineStrokeWidth,
                                    badgeColor = badgeColor,
                                    hover = holdHover,
                                    contentDescription = "Line folder with plus badge",
                                )
                            },
                            headlineContent = { Text("Line Icon Preview") },
                            supportingContent = { Text("Uses selected line variant, strokeWidth, and badgeColor.") },
                        )
                        HorizontalDivider()

                        ListItem(
                            leadingContent = {
                                KubaiIcon(
                                    icon = LayeredBookmark,
                                    size = 24.dp,
                                    color = accent,
                                    variant = layeredVariant,
                                    hover = holdHover,
                                    active = bookmarked,
                                    contentDescription = "Bookmark saved toggle",
                                )
                            },
                            headlineContent = { Text("Bookmark Active State (tap = true)") },
                            supportingContent = { Text("Combines active and hover across all four poses.") },
                            trailingContent = {
                                Switch(checked = bookmarked, onCheckedChange = { bookmarked = it })
                            },
                        )
                        HorizontalDivider()

                        Column(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Layered Variant:", style = MaterialTheme.typography.labelLarge)
                                listOf(KubaiVariant.COLOR to "Color", KubaiVariant.SOFT to "Soft").forEach { (v, label) ->
                                    FilterChip(
                                        selected = layeredVariant == v,
                                        onClick = { layeredVariant = v },
                                        label = { Text(label) },
                                    )
                                }
                            }

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    "Line Variant:",
                                    style = MaterialTheme.typography.labelLarge,
                                    modifier = Modifier.align(Alignment.CenterVertically),
                                )
                                listOf(
                                    KubaiVariant.OUTLINE to "Outline",
                                    KubaiVariant.LINE_DUO to "Line Duo",
                                    KubaiVariant.FILL to "Fill",
                                    KubaiVariant.SOLID_TINT to "Solid Tint",
                                ).forEach { (v, label) ->
                                    FilterChip(
                                        selected = lineVariant == v,
                                        onClick = { lineVariant = v },
                                        label = { Text(label) },
                                    )
                                }
                            }

                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Stroke Width:", style = MaterialTheme.typography.labelLarge)
                                listOf(1.5f, 2f, 2.5f).forEach { w ->
                                    FilterChip(
                                        selected = lineStrokeWidth == w,
                                        onClick = { lineStrokeWidth = w },
                                        label = { Text(w.toString()) },
                                    )
                                }
                            }

                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Badge Color:", style = MaterialTheme.typography.labelLarge)
                                BadgeColorOption.entries.forEach { opt ->
                                    FilterChip(
                                        selected = badgeOption == opt,
                                        onClick = { badgeOption = opt },
                                        label = { Text(opt.label) },
                                    )
                                }
                            }
                        }
                    }
                }
                // Section 3: Static Progress Scrubbing & Dark Background Line Mixing (R18, R19)
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    ),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            "Static Progress Scrubbing & Line Background",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            "Drag the slider to freeze all three styles at normalized progress (${(scrubProgress * 100).toInt()}%) with zero animation frame clock.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Slider(
                            value = scrubProgress,
                            onValueChange = { scrubProgress = it },
                            valueRange = 0f..1f,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(20.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                KubaiIcon(
                                    icon = LayeredFolder,
                                    progress = scrubProgress,
                                    size = 32.dp,
                                    color = accent,
                                    variant = layeredVariant,
                                )
                                Text("Layered", style = MaterialTheme.typography.labelSmall)
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                KubaiIcon(
                                    icon = LayeredBookmark,
                                    progress = scrubProgress,
                                    size = 32.dp,
                                    color = accent,
                                    variant = layeredVariant,
                                    active = bookmarked,
                                )
                                Text("Bookmark", style = MaterialTheme.typography.labelSmall)
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                KubaiIcon(
                                    icon = DuotoneBell,
                                    progress = scrubProgress,
                                    size = 32.dp,
                                    color = accent,
                                )
                                Text("Duotone", style = MaterialTheme.typography.labelSmall)
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                KubaiIcon(
                                    icon = LineFolder,
                                    progress = scrubProgress,
                                    size = 32.dp,
                                    color = accent,
                                    variant = KubaiVariant.LINE_DUO,
                                    strokeWidth = lineStrokeWidth,
                                )
                                Text("Line Folder", style = MaterialTheme.typography.labelSmall)
                            }
                        }

                        HorizontalDivider()

                        Text(
                            "Line Dark Surface Mixing (background = Color(0xFF0F172A))",
                            style = MaterialTheme.typography.labelLarge,
                        )
                        val darkSurface = Color(0xFF0F172A)
                        Surface(
                            color = darkSurface,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                horizontalArrangement = Arrangement.spacedBy(24.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    KubaiIcon(
                                        icon = LineFolder,
                                        progress = scrubProgress,
                                        size = 32.dp,
                                        color = Color(0xFF60A5FA),
                                        variant = KubaiVariant.LINE_DUO,
                                        strokeWidth = lineStrokeWidth,
                                        background = darkSurface,
                                    )
                                    Text("Line Duo", color = Color(0xFFE2E8F0), style = MaterialTheme.typography.labelSmall)
                                }
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    KubaiIcon(
                                        icon = LineFolderPlus,
                                        progress = scrubProgress,
                                        size = 32.dp,
                                        color = Color(0xFF60A5FA),
                                        variant = KubaiVariant.SOLID_TINT,
                                        strokeWidth = lineStrokeWidth,
                                        background = darkSurface,
                                        badgeColor = badgeColor,
                                    )
                                    Text("Solid Tint", color = Color(0xFFE2E8F0), style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}
