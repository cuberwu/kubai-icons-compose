# Kubai Icons Compose

English | [简体中文](README.zh-CN.md)

[![Maven Central](https://img.shields.io/maven-central/v/io.github.cuberwu/kubai-icons-core?label=Maven%20Central)](https://central.sonatype.com/artifact/io.github.cuberwu/kubai-icons-core)
[![Kotlin Multiplatform](https://img.shields.io/badge/Kotlin-Multiplatform-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org/docs/multiplatform.html)
[![Platforms](https://img.shields.io/badge/Platforms-Android%20%7C%20Desktop%20%7C%20iOS-blue)](#platforms)
[![License: MIT](https://img.shields.io/badge/License-MIT-green.svg)](LICENSE)

**5,345 animated vector icons** ported from [`kubai-icons`](https://github.com/kubai087/kubai-icons) (`0.22.0`) for **Compose Multiplatform**, rendered natively on Compose `Canvas` across Android, Desktop JVM, and iOS.

> [!NOTE]
> **Unofficial Community Port** — This library is an independent community port of [`kubai-icons`](https://github.com/kubai087/kubai-icons) and is not affiliated with or endorsed by Kubai. Per upstream licensing, the **Kubai** and **Lumno** names and logos are not covered by the MIT License and remain the property of their respective owners.

---

## Features

- **5,345 icons across 3 styles** — **Layered** (3,105, including badged & slash variants), **Duotone** (802), and **Line** (1,438).
- **Compose Multiplatform native** — Shared `commonMain` rendering and motion engines for Android, Desktop JVM (macOS, Linux, Windows), and iOS.
- **Modular & tree-shakeable** — Depend only on the styles you need. Every icon is an independent top-level property in its own file so R8 and Kotlin/Native strip unused icons cleanly.
- **Three motion & interaction modes** — State-driven `hover`/`active`, one-shot `KubaiPlayHandle` playback for tap feedback, and zero-overhead static `progress` (`0f..1f`) for gestures and scrubbing.
- **Theme-aware color engine** — Inherits `LocalContentColor`, adapts Line tint blending automatically to light/dark themes (or explicit surface colors), supports custom Duotone light tones, and offers default, semantic, or custom corner badge colors.
- **Accessibility & reduced motion built in** — Respects OS reduced-motion preferences across Android, iOS, Windows, macOS, and Linux, with proper Compose semantics.

---

## Platforms

| Target | Minimum Requirement |
|---|---|
| **Android** | Android 6.0+ (API 23) |
| **Desktop JVM** | JVM 17+ (macOS, Linux, Windows) |
| **iOS** | `iosArm64`, `iosSimulatorArm64` |

For Android apps using this release, set `minSdk` to at least 23 and `compileSdk` to at least 37. The resolved Compose dependencies require Android Gradle Plugin (AGP) 9.1.0 or later. The library targets JVM 17.

---

## Installation

All modules are published to **Maven Central** under the same version (`0.22.0`). Add only the style packages you use — each style package exposes `kubai-icons-core` transitively via `api`.

| Artifact | Coordinates | Contents |
|---|---|---|
| Core runtime | `io.github.cuberwu:kubai-icons-core:0.22.0` | `KubaiIcon`, motion & color engines, `Canvas` renderers (included transitively by style packs) |
| Layered pack | `io.github.cuberwu:kubai-icons-layered:0.22.0` | 3,105 layered icons (`io.github.cuberwu.kubai.icons.layered`) |
| Duotone pack | `io.github.cuberwu:kubai-icons-duotone:0.22.0` | 802 duotone icons (`io.github.cuberwu.kubai.icons.duotone`) |
| Line pack | `io.github.cuberwu:kubai-icons-line:0.22.0` | 1,438 line icons (`io.github.cuberwu.kubai.icons.line`) |

### Gradle (Kotlin DSL)

```kotlin
// Compose Multiplatform (commonMain)
kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation("io.github.cuberwu:kubai-icons-core:0.22.0")
            // Add only the styles you need:
            implementation("io.github.cuberwu:kubai-icons-layered:0.22.0")
            implementation("io.github.cuberwu:kubai-icons-duotone:0.22.0")
            implementation("io.github.cuberwu:kubai-icons-line:0.22.0")
        }
    }
}
```

For Android-only projects, add the same coordinates inside `dependencies { ... }`.

### Version Catalog (`libs.versions.toml`)

```toml
[versions]
kubai-icons = "0.22.0"

[libraries]
kubai-icons-core = { module = "io.github.cuberwu:kubai-icons-core", version.ref = "kubai-icons" }
kubai-icons-layered = { module = "io.github.cuberwu:kubai-icons-layered", version.ref = "kubai-icons" }
kubai-icons-duotone = { module = "io.github.cuberwu:kubai-icons-duotone", version.ref = "kubai-icons" }
kubai-icons-line = { module = "io.github.cuberwu:kubai-icons-line", version.ref = "kubai-icons" }
```

---

## Quick Start

Import any icon directly from its style package and pass it to `KubaiIcon`:

```kotlin
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.cuberwu.kubai.icons.KubaiBadgeColor
import io.github.cuberwu.kubai.icons.KubaiIcon
import io.github.cuberwu.kubai.icons.layered.FolderPlus
import io.github.cuberwu.kubai.icons.rememberKubaiPlayHandle

@Composable
fun NewFolderButton(onClick: () -> Unit) {
    val playHandle = rememberKubaiPlayHandle()

    Button(
        onClick = {
            playHandle.play()
            onClick()
        },
    ) {
        KubaiIcon(
            icon = FolderPlus,
            playHandle = playHandle,
            size = 20.dp,
            color = Color.White,
            badgeColor = KubaiBadgeColor.Semantic,
        )
        Spacer(Modifier.width(8.dp))
        Text("New Folder")
    }
}
```

---

## Icon Styles & Customization

All three styles share the single `KubaiIcon(...)` composable (rendered directly on Compose `Canvas`, not interchangeable with Material's `Icon()`). Each icon is a top-level `val` property named in PascalCase matching upstream's kebab-case icon name (e.g., `folder-plus` → `FolderPlus`).

When mixing icons with the same name from different styles in one file, use standard Kotlin import aliases:

```kotlin
import io.github.cuberwu.kubai.icons.layered.FolderPlus as LayeredFolderPlus
import io.github.cuberwu.kubai.icons.line.FolderPlus as LineFolderPlus
```

### Layered

- **Package**: `io.github.cuberwu.kubai.icons.layered`
- **Variants**: `KubaiVariant.COLOR` (default), `KubaiVariant.SOFT` (lifted fills, deeper outlines, tinted marks)
- **Active toggle**: Icons with `icon.tap == true` (such as `Bookmark`) support an `active: Boolean` toggled state in addition to `hover`.

*(By design, SVG drop-shadow and glow filters are omitted for clean Compose vector rendering; all geometry, gradients, strokes, masks, and animations match upstream.)*

```kotlin
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.cuberwu.kubai.icons.KubaiBadgeColor
import io.github.cuberwu.kubai.icons.KubaiIcon
import io.github.cuberwu.kubai.icons.KubaiVariant
import io.github.cuberwu.kubai.icons.layered.Bookmark
import io.github.cuberwu.kubai.icons.layered.Folder
import io.github.cuberwu.kubai.icons.layered.FolderPlus

// Default: 24.dp, LocalContentColor.current, COLOR variant
KubaiIcon(icon = Folder)

// Soft variant with semantic badge color
KubaiIcon(
    icon = FolderPlus,
    size = 28.dp,
    color = Color(0xFF5393FF),
    variant = KubaiVariant.SOFT,
    badgeColor = KubaiBadgeColor.Semantic,
    contentDescription = "New folder",
)

// Toggleable icon supporting `active` state
KubaiIcon(
    icon = Bookmark,
    color = Color(0xFF5393FF),
    hover = isHovered,
    active = isBookmarked,
    contentDescription = "Bookmark",
)
```

### Duotone

- **Package**: `io.github.cuberwu.kubai.icons.duotone`
- **Light layer color (`light`)**: By default, the secondary light layer is derived by mixing 40% `color` with 60% white (preserving `color.alpha`). Pass `light = Color(...)` to customize the light layer color and alpha independently.
- **Badges**: The light layer of a corner badge follows `light`, while its accent layer is controlled by `badgeColor`.

```kotlin
import androidx.compose.ui.graphics.Color
import io.github.cuberwu.kubai.icons.KubaiBadgeColor
import io.github.cuberwu.kubai.icons.KubaiIcon
import io.github.cuberwu.kubai.icons.duotone.Bell
import io.github.cuberwu.kubai.icons.duotone.BellPlus

// Custom two-color pairing via `light`
KubaiIcon(
    icon = Bell,
    color = Color(0xFF5393FF),
    light = Color(0xFFFFD6A5),
    hover = isSelected,
)

// Custom badge color
KubaiIcon(
    icon = BellPlus,
    color = Color(0xFF5393FF),
    badgeColor = KubaiBadgeColor.Custom(Color(0xFF7C3AED)),
    contentDescription = "Add reminder",
)
```

### Line

- **Package**: `io.github.cuberwu.kubai.icons.line`
- **Variants**:
  - `KubaiVariant.OUTLINE` (default) — single-color strokes
  - `KubaiVariant.LINE_DUO` — secondary strokes blended at 42% `color` + 58% `background`
  - `KubaiVariant.FILL` — filled closed shapes with knocked-out details
  - `KubaiVariant.SOLID_TINT` — strokes over 20% `color` + 80% `background` tinted fills
- **Stroke width (`strokeWidth`)**: Any positive `Float > 0f` (default `2f`). Hand-tuned snapshots exist for `1.5f`, `2f`, and `2.5f`; other positive values scale smoothly.
- **Surface blending (`background`)**: Applies only to `LINE_DUO` and `SOLID_TINT` (ignored by other styles/variants). When `background == null`, blends toward `Color.White` in light mode and automatically switches to `Color.Black` in dark mode (`isSystemInDarkTheme()`). Pass your card or surface color explicitly when placing an icon on a dark or colored background.

```kotlin
import androidx.compose.ui.graphics.Color
import io.github.cuberwu.kubai.icons.KubaiBadgeColor
import io.github.cuberwu.kubai.icons.KubaiIcon
import io.github.cuberwu.kubai.icons.KubaiVariant
import io.github.cuberwu.kubai.icons.line.FolderPlus
import io.github.cuberwu.kubai.icons.line.Search

// Automatic light/dark surface blending
KubaiIcon(
    icon = Search,
    color = Color(0xFF5393FF),
    variant = KubaiVariant.LINE_DUO,
    strokeWidth = 2f,
    hover = isSearching,
)

// Explicit surface color for dark cards
KubaiIcon(
    icon = FolderPlus,
    color = Color(0xFF60A5FA),
    variant = KubaiVariant.SOLID_TINT,
    strokeWidth = 1.5f,
    background = Color(0xFF0F172A),
    badgeColor = KubaiBadgeColor.Semantic,
    contentDescription = "New folder",
)
```

### Corner Badges (`KubaiBadgeColor`)

| Value | Behavior |
|---|---|
| `KubaiBadgeColor.Default` | Monochrome disc (`#33363D`) on Layered; inherits `color` on Duotone and Line |
| `KubaiBadgeColor.Semantic` | Uses the badge's built-in semantic color (`icon.tone`), e.g. green for `-plus`, red for `-x` |
| `KubaiBadgeColor.Custom(color)` | Uses an explicit `Color` for the corner badge |

---

## Animation & Interaction Modes

> **Gesture ownership**: `KubaiIcon` intentionally registers **no** `clickable` or `pointerInput` modifiers. Your outer Compose component (button, navigation item, list row, switch, gesture container) owns all touch, click, hover, and focus handling.

`KubaiIcon` provides **three mutually exclusive overloads** — pick the one that fits your interaction model:

### 1. State-Driven (`hover` / `active`)

Best for navigation tabs, switches, desktop pointer hover, or any state where the icon should remain in its triggered pose while a condition is `true`.

```kotlin
var enabled by remember { mutableStateOf(false) }

ListItem(
    leadingContent = {
        KubaiIcon(
            icon = FolderPlus,
            color = Color(0xFF5393FF),
            hover = enabled,
        )
    },
    headlineContent = { Text("Sync folders") },
    trailingContent = {
        Switch(checked = enabled, onCheckedChange = { enabled = it })
    },
)
```

- **Layered & Duotone**: Transitions forward and holds in the triggered pose while `hover = true`, then transitions back when `hover = false`. Mid-flight reversals blend smoothly without snapping.
- **Line**: Rising edge (`false` → `true`) plays the effect and settles back to rest. Looping line icons (such as `Wifi`) continue cycling while `hover = true` and finish their current cycle cleanly when `hover` becomes `false`.

### 2. One-Shot Playback (`KubaiPlayHandle`)

Best for mobile tap feedback, action buttons, and confirmation triggers where a single click plays one full animation cycle and returns to rest.

```kotlin
val playHandle = rememberKubaiPlayHandle()

IconButton(onClick = { playHandle.play() }) {
    KubaiIcon(
        icon = Bell,
        playHandle = playHandle,
        color = MaterialTheme.colorScheme.primary,
        contentDescription = "Notifications",
    )
}
```

#### Playback Timing & Rapid-Tap Semantics

| Style | Single `play()` Cycle | Repeated `play()` While Running |
|---|---|---|
| **Layered** | Forward `460 ms` → Hold `240 ms` → Return `460 ms` | Ignored during forward/hold; smoothly restarts forward from current pose during return |
| **Duotone** | Forward `duotoneDurationMs` → Hold `240 ms` → Return `360 ms` | Ignored during forward/hold; smoothly restarts forward from current layer values during return |
| **Line** | Full effect duration (1 full cycle for looping icons) | Non-looping restarts from beginning; looping ignores repeated calls until cycle completes |

### 3. Static / Scrubbed Progress (`progress: Float`)

Best for pull-to-refresh indicators, sliders, scroll-linked transitions, onboarding carousels, and deterministic screenshots.

```kotlin
var pullProgress by remember { mutableFloatStateOf(0.5f) }

KubaiIcon(
    icon = Folder,
    progress = pullProgress, // 0f = rest, 1f = forward peak
    size = 32.dp,
    color = Color(0xFF5393FF),
)
```

- **Zero animation-loop overhead**: Never launches a `withFrameNanos` coroutine — directly evaluates the pose for the given `progress`.
- **Safe input handling**: Non-finite values (`NaN`, `Infinity`) are treated as `0f`; finite values are clamped to `0f..1f`.
- **Per-style evaluation**:
  - **Layered**: Samples the `(hover = false, active)` → `(hover = true, active)` forward track at `progress`.
  - **Duotone**: Evaluates the forward animation at `progress * duotoneDurationMs`.
  - **Line**: `0f` renders rest; `> 0f` evaluates at `progress * spanMs` (one cycle duration for looping icons).

---

## API Reference

### `KubaiIcon` Parameters

Three mutually exclusive overloads exist: controlled (`hover`), one-shot (`playHandle`), and static (`progress`).

| Parameter | Type | Default | Applies To | Description |
|---|---|---|---|---|
| `icon` | `KubaiIconData` | *required* | All | Top-level icon property from a style package |
| `modifier` | `Modifier` | `Modifier` | All | Standard Compose modifier |
| `size` | `Dp` | `24.dp` | All | Width and height of the icon |
| `color` | `Color` | `LocalContentColor.current` | All | Primary accent color |
| `light` | `Color?` | `null` | Duotone | Custom light-layer color (including alpha); `null` derives 40% `color` + 60% white |
| `variant` | `KubaiVariant?` | `null` | Layered, Line | Visual variant (`COLOR`/`SOFT` for Layered; `OUTLINE`/`LINE_DUO`/`FILL`/`SOLID_TINT` for Line) |
| `strokeWidth` | `Float` | `2f` | Line | Stroke width (`> 0f`); native snapshots at `1.5f`, `2f`, `2.5f` |
| `background` | `Color?` | `null` | Line (`LINE_DUO`, `SOLID_TINT`) | Surface mix target; `null` uses white in light theme and black in dark theme |
| `badgeColor` | `KubaiBadgeColor` | `KubaiBadgeColor.Default` | Badged icons | `Default`, `Semantic`, or `Custom(Color)` |
| `contentDescription` | `String?` | `null` | All | Accessibility label; hidden from screen readers when `null` |
| `hover` | `Boolean` | `false` | Overload 1 | Controlled hover/trigger state |
| `playHandle` | `KubaiPlayHandle` | — | Overload 2 | One-shot playback handle from `rememberKubaiPlayHandle()` |
| `progress` | `Float` | — | Overload 3 | Static normalized forward progress (`0f..1f`) |
| `active` | `Boolean` | `false` | Layered (`tap = true`) | Controlled toggled state for interactive icons such as `Bookmark` |

### `KubaiIconData` Metadata

Every generated icon exposes read-only metadata you can inspect at runtime:

- `icon.name: String` — exact upstream kebab-case name (e.g. `"folder-plus"`)
- `icon.style: KubaiIconStyle` — `LAYERED`, `DUOTONE`, or `LINE`
- `icon.viewBox: KubaiViewBox` — native SVG canvas bounds
- `icon.tap: Boolean` — `true` if the icon supports the `active` toggled state
- `icon.tone: Long?` — ARGB semantic badge color (when badged), e.g. `0xFF16A34AL`

---

## Accessibility & Reduced Motion

- **Screen readers**: Passing a non-null `contentDescription` sets `Role.Image` and the description in Compose semantics. Passing `null` (the default) hides decorative icons from accessibility services (`hideFromAccessibility()`).
- **Automatic OS reduced-motion detection**:
  - **Android**: Checks `Settings.Global.ANIMATOR_DURATION_SCALE == 0f`
  - **iOS**: Observes `UIAccessibilityIsReduceMotionEnabled()` and `UIAccessibilityReduceMotionStatusDidChangeNotification`
  - **Desktop**: Reads Windows `SPI_GETCLIENTAREAANIMATION`, macOS `NSWorkspace.accessibilityDisplayShouldReduceMotion`, and Linux `gnome.Gtk/EnableAnimations`
- **Behavior when reduced motion is active**:
  - `hover` / `active`: Layered and Duotone snap directly to their target pose without motion; Line icons remain at rest.
  - `playHandle.play()`: Does not start animation.
  - `progress`: Continues to render the exact requested pose (since progress is explicitly driven by the caller).
- **Manual override**: Use `LocalReducedMotionOverride` in previews, tests, or an in-app accessibility toggle:

```kotlin
import androidx.compose.runtime.CompositionLocalProvider
import io.github.cuberwu.kubai.icons.platform.LocalReducedMotionOverride

CompositionLocalProvider(LocalReducedMotionOverride provides true) {
    // All KubaiIcon instances inside this subtree respect reduced motion
}
```

---

## Tree-Shaking & Full Icon Catalogs

### Default: Optimal Bundle Size

Every icon is generated as an isolated top-level `val` property in its own file with no central registry referenced at startup. When you import icons directly (`import io.github.cuberwu.kubai.icons.line.Search`) and enable shrinking on Android (`isMinifyEnabled = true`) or build release binaries on Kotlin/Native, all unreferenced icons are completely removed.

### Opt-In: Runtime Catalogs for Icon Pickers & Browsers

If you are building an icon picker, design-system showcase, or dynamic lookup tool, each style pack also ships a lazy catalog object behind `@OptIn(KubaiFullCatalogApi::class)`:

- `io.github.cuberwu.kubai.icons.layered.KubaiLayeredCatalog`
- `io.github.cuberwu.kubai.icons.duotone.KubaiDuotoneCatalog`
- `io.github.cuberwu.kubai.icons.line.KubaiLineCatalog`

> [!WARNING]
> Referencing a `Kubai*Catalog` object keeps **every icon in that style** reachable, preventing R8 and Kotlin/Native from stripping unused icons. Avoid catalogs in regular app UI — import individual icon properties instead.

```kotlin
import io.github.cuberwu.kubai.icons.KubaiFullCatalogApi
import io.github.cuberwu.kubai.icons.line.KubaiLineCatalog

@OptIn(KubaiFullCatalogApi::class)
fun lookupLineIcon(name: String) = KubaiLineCatalog.findByName(name)

@OptIn(KubaiFullCatalogApi::class)
fun searchLineIcons(query: String) =
    KubaiLineCatalog.entries.filter { it.name.contains(query, ignoreCase = true) }
```

---

## Sample App

This repository includes a Compose Multiplatform sample app ([`sample/`](sample/)) for Desktop and Android featuring:

- **Icon Gallery** — Search and browse all 5,345 icons, tap to preview motion, and long-press to configure options and copy ready-to-paste Kotlin code.
- **Playground** — Interactive comparison of `hover`/`active`, `playHandle.play()`, `progress` scrubbing, variants, `strokeWidth`, `light`, `badgeColor`, and light/dark `background` blending.

Run or build the sample app locally:

```bash
# Desktop (macOS / Linux)
./gradlew :sample:run

# Desktop (Windows)
.\gradlew.bat :sample:run

# Android debug APK (macOS / Linux)
./gradlew :sample:assembleDebug          # outputs sample/build/outputs/apk/debug/sample-debug.apk
./gradlew :sample:installDebug           # install directly to a connected device or emulator

# Android debug APK (Windows)
.\gradlew.bat :sample:assembleDebug
.\gradlew.bat :sample:installDebug
```

*(The Android sample requires Android API 23+ and provides the `debug` build variant.)*

---

## Versioning & Compatibility

- All four artifacts (`kubai-icons-core`, `-layered`, `-duotone`, `-line`) always ship with the **same version number**, tracking upstream `kubai-icons` (currently `0.22.0`).
- Icon property names mirror upstream strictly without legacy compatibility aliases.
- **Compatible updates**: New icons and visual refinements to existing icons.
- **Breaking updates**: Upstream icon renames/removals or public API signature changes.

---

## License

- Library source code and generated icon definitions are licensed under the **MIT License** — see [LICENSE](LICENSE).
- Upstream icon assets originate from [`kubai-icons`](https://github.com/kubai087/kubai-icons) under its MIT icon license (`LICENSE-ICONS`).
- **Trademark Notice**: This project is an unofficial community port. Per upstream `LICENSING.md`, the **Kubai** and **Lumno** names and logos are not covered by the MIT License.
