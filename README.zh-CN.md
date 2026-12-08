# Kubai Icons Compose

[English](README.md) | 简体中文

[![Maven Central](https://img.shields.io/maven-central/v/io.github.cuberwu/kubai-icons-core?label=Maven%20Central)](https://central.sonatype.com/artifact/io.github.cuberwu/kubai-icons-core)
[![Kotlin Multiplatform](https://img.shields.io/badge/Kotlin-Multiplatform-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org/docs/multiplatform.html)
[![Platforms](https://img.shields.io/badge/Platforms-Android%20%7C%20Desktop%20%7C%20iOS-blue)](#支持平台)
[![License: MIT](https://img.shields.io/badge/License-MIT-green.svg)](LICENSE)

面向 **Compose Multiplatform** 的动态矢量图标库，完整移植自 [`kubai-icons`](https://github.com/kubai087/kubai-icons)（`0.22.0`），内置 **5,345 个动态矢量图标**，基于 Compose `Canvas` 原生渲染，支持 Android、Desktop JVM 与 iOS。

> [!NOTE]
> **非官方社区移植声明** — 本库是上游 [`kubai-icons`](https://github.com/kubai087/kubai-icons) 的非官方社区移植版本，与 Kubai 官方无隶属或背书关系。根据上游许可说明，**Kubai** 与 **Lumno** 的名称和标志不在 MIT 许可范围内，归其各自权利人所有。

---

## 特性亮点

- **三种风格，共 5,345 个图标** — **分层（Layered）** 3,105 个（含角标与斜杠变体）、**双色（Duotone）** 802 个、**线条（Line）** 1,438 个。
- **Compose Multiplatform 原生支持** — `commonMain` 共享全部图标数据、矢量渲染与动画引擎，跨 Android、Desktop JVM（macOS / Linux / Windows）与 iOS 行为一致。
- **按需引入与极致裁剪（Tree-Shaking）** — 按风格分包；每个图标都是独立文件中的顶层 `val` 属性，Android 开启 R8 压缩或 Kotlin/Native 编译发布版时，未使用的图标会被完全裁剪。
- **三种交互与动画驱动模式** — 状态受控的 `hover`/`active`、点击单次播放的 `KubaiPlayHandle`，以及零协程开销的静态进度采样 `progress`（`0f..1f`）。
- **主题感知着色引擎** — 默认继承 `LocalContentColor`，线条变体自动适配浅色/深色主题混色（也可显式指定表面背景色），双色支持独立指定浅色层颜色与透明度，角标支持默认、语义色与自定义颜色。
- **无障碍与系统"减少动态效果"** — 完整支持 Compose 语义标注，自动读取 Android、iOS、Windows、macOS 与 Linux 的系统减少动态效果设置，并支持通过 `CompositionLocal` 覆盖。

---

## 支持平台

| 目标平台 | 最低要求 |
|---|---|
| **Android** | Android 6.0 及以上（API 23 起） |
| **Desktop JVM** | JVM 17+（macOS、Linux、Windows） |
| **iOS** | `iosArm64`、`iosSimulatorArm64` |

Android 应用接入此版本时，`minSdk` 至少设为 23，`compileSdk` 至少设为 37。当前解析的 Compose 依赖要求 Android Gradle Plugin（AGP）9.1.0 或更高版本。库的 JVM 编译目标为 17。

---

## 安装

四个模块统一以相同版本号（当前 `0.22.0`）发布至 **Maven Central**。按需引入所需风格的数据包即可——每个风格数据包均通过 `api` 传递暴露 `kubai-icons-core`。

| 模块 | Maven 坐标 | 说明 |
|---|---|---|
| 核心运行时 | `io.github.cuberwu:kubai-icons-core:0.22.0` | `KubaiIcon` 组件、着色与动画引擎、`Canvas` 渲染器（风格包已传递依赖） |
| 分层风格包 | `io.github.cuberwu:kubai-icons-layered:0.22.0` | 3,105 个分层图标（`io.github.cuberwu.kubai.icons.layered`） |
| 双色风格包 | `io.github.cuberwu:kubai-icons-duotone:0.22.0` | 802 个双色图标（`io.github.cuberwu.kubai.icons.duotone`） |
| 线条风格包 | `io.github.cuberwu:kubai-icons-line:0.22.0` | 1,438 个线条图标（`io.github.cuberwu.kubai.icons.line`） |

### Gradle（Kotlin DSL）

```kotlin
// Compose Multiplatform (commonMain)
kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation("io.github.cuberwu:kubai-icons-core:0.22.0")
            // 按需引入使用到的风格数据包：
            implementation("io.github.cuberwu:kubai-icons-layered:0.22.0")
            implementation("io.github.cuberwu:kubai-icons-duotone:0.22.0")
            implementation("io.github.cuberwu:kubai-icons-line:0.22.0")
        }
    }
}
```

纯 Android 项目直接将上述坐标加入模块的 `dependencies { ... }` 即可。

### Version Catalog（`libs.versions.toml`）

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

## 快速上手

直接从对应风格包导入图标并传给 `KubaiIcon`：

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
        Text("新建文件夹")
    }
}
```

---

## 三种风格与外观配置

所有风格均使用统一的 `KubaiIcon(...)` 组件渲染（直接绘制在 Compose `Canvas` 上，不与 Material 的 `Icon()` 互换）。每个图标都是风格包下的顶层 `val` 属性，采用 PascalCase 命名，对应上游的 kebab-case 名称（例如 `folder-plus` → `FolderPlus`）。

当同一文件中需要同时使用不同风格的同名图标时，可使用 Kotlin 别名导入：

```kotlin
import io.github.cuberwu.kubai.icons.layered.FolderPlus as LayeredFolderPlus
import io.github.cuberwu.kubai.icons.line.FolderPlus as LineFolderPlus
```

### 分层风格（Layered）

- **包名**：`io.github.cuberwu.kubai.icons.layered`
- **视觉变体**：`KubaiVariant.COLOR`（默认）、`KubaiVariant.SOFT`（更轻盈的填充色、加深描边与标记色调）
- **选中态（`active`）**：带有 `icon.tap == true` 的图标（如 `Bookmark`）除了 `hover` 外，还支持受控的 `active: Boolean` 状态。

*（按设计取舍，分层风格不绘制 SVG 阴影与高光滤镜，其余几何图形、渐变、描边、遮罩与动画均对齐上游。）*

```kotlin
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.cuberwu.kubai.icons.KubaiBadgeColor
import io.github.cuberwu.kubai.icons.KubaiIcon
import io.github.cuberwu.kubai.icons.KubaiVariant
import io.github.cuberwu.kubai.icons.layered.Bookmark
import io.github.cuberwu.kubai.icons.layered.Folder
import io.github.cuberwu.kubai.icons.layered.FolderPlus

// 默认：24.dp、跟随 LocalContentColor.current、COLOR 变体
KubaiIcon(icon = Folder)

// SOFT 变体与角标语义色
KubaiIcon(
    icon = FolderPlus,
    size = 28.dp,
    color = Color(0xFF5393FF),
    variant = KubaiVariant.SOFT,
    badgeColor = KubaiBadgeColor.Semantic,
    contentDescription = "新建文件夹",
)

// 支持 active 切换态的图标（如 Bookmark）
KubaiIcon(
    icon = Bookmark,
    color = Color(0xFF5393FF),
    hover = isHovered,
    active = isBookmarked,
    contentDescription = "收藏",
)
```

### 双色风格（Duotone）

- **包名**：`io.github.cuberwu.kubai.icons.duotone`
- **浅色图层（`light`）**：默认以 40% `color` 与 60% 白色混合生成浅色调（保留 `color.alpha`）。传入 `light = Color(...)` 可独立指定浅色图层的颜色与透明度。
- **角标配色**：角标中的浅色图层跟随 `light`，主色图层由 `badgeColor` 控制。

```kotlin
import androidx.compose.ui.graphics.Color
import io.github.cuberwu.kubai.icons.KubaiBadgeColor
import io.github.cuberwu.kubai.icons.KubaiIcon
import io.github.cuberwu.kubai.icons.duotone.Bell
import io.github.cuberwu.kubai.icons.duotone.BellPlus

// 通过 light 自定义双色搭配
KubaiIcon(
    icon = Bell,
    color = Color(0xFF5393FF),
    light = Color(0xFFFFD6A5),
    hover = isSelected,
)

// 自定义角标颜色
KubaiIcon(
    icon = BellPlus,
    color = Color(0xFF5393FF),
    badgeColor = KubaiBadgeColor.Custom(Color(0xFF7C3AED)),
    contentDescription = "新增提醒",
)
```

### 线条风格（Line）

- **包名**：`io.github.cuberwu.kubai.icons.line`
- **视觉变体**：
  - `KubaiVariant.OUTLINE`（默认）— 单色线条
  - `KubaiVariant.LINE_DUO` — 浅色次级线条（42% `color` + 58% `background`）叠加主色线条
  - `KubaiVariant.FILL` — 实心填充闭合区域并镂空内部细节
  - `KubaiVariant.SOLID_TINT` — 主色描边叠加浅色填充（20% `color` + 80% `background`）
- **线宽（`strokeWidth`）**：支持任意正值 `Float > 0f`（默认 `2f`）。内置 `1.5f`、`2f`、`2.5f` 三档精细快照，其余正值平滑缩放。
- **表面混色（`background`）**：仅对 `LINE_DUO` 与 `SOLID_TINT` 生效（其他风格/变体忽略）。为 `null` 时，浅色模式向 `Color.White` 混色，深色模式（`isSystemInDarkTheme()`）自动向 `Color.Black` 混色；当图标位于深色卡片或彩色容器上时，可直接传入背景表面颜色使过渡更自然。

```kotlin
import androidx.compose.ui.graphics.Color
import io.github.cuberwu.kubai.icons.KubaiBadgeColor
import io.github.cuberwu.kubai.icons.KubaiIcon
import io.github.cuberwu.kubai.icons.KubaiVariant
import io.github.cuberwu.kubai.icons.line.FolderPlus
import io.github.cuberwu.kubai.icons.line.Search

// 自动跟随系统深浅色模式混色
KubaiIcon(
    icon = Search,
    color = Color(0xFF5393FF),
    variant = KubaiVariant.LINE_DUO,
    strokeWidth = 2f,
    hover = isSearching,
)

// 显式指定深色卡片背景色，让 SOLID_TINT 填充自然融入表面
KubaiIcon(
    icon = FolderPlus,
    color = Color(0xFF60A5FA),
    variant = KubaiVariant.SOLID_TINT,
    strokeWidth = 1.5f,
    background = Color(0xFF0F172A),
    badgeColor = KubaiBadgeColor.Semantic,
    contentDescription = "新建文件夹",
)
```

### 角标颜色（`KubaiBadgeColor`）

| 取值 | 表现 |
|---|---|
| `KubaiBadgeColor.Default` | 分层风格使用默认深灰底盘（`#33363D`）；双色与线条风格跟随主色 `color` |
| `KubaiBadgeColor.Semantic` | 使用角标自带语义色（`icon.tone`），例如 `-plus` 为绿色、`-x` 为红色 |
| `KubaiBadgeColor.Custom(color)` | 为角标指定自定义 `Color` |

---

## 三种动画与交互模式

> **手势归属原则**：`KubaiIcon` 自身**不注册任何** `clickable` 或 `pointerInput` 修饰符。点击、悬停、焦点与热区完全由外层 Compose 控件（按钮、导航项、列表行、开关、手势容器等）管理。

`KubaiIcon` 提供**三个互斥重载**，按交互场景三选一：

### 1. 状态受控（`hover` / `active`）

适用于导航栏选中项、开关、桌面指针悬停等希望在布尔条件为 `true` 时**保持触发姿态**的场景。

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
    headlineContent = { Text("自动同步文件夹") },
    trailingContent = {
        Switch(checked = enabled, onCheckedChange = { enabled = it })
    },
)
```

- **分层 / 双色**：`hover = true` 播放去程并停留在触发姿态，`hover = false` 播放回程；中途改变方向会平滑衔接不跳变。
- **线条**：`hover` 从 `false` 变为 `true` 触发动画并回到静止；循环类线条图标（如 `Wifi`）在 `hover = true` 期间持续循环，变回 `false` 后自然播完当前一圈停在静止画面。

### 2. 单次播放（`KubaiPlayHandle`）

适用于按钮点击反馈、操作确认等"点一下完整播放一遍后自动回到静止"的场景。

```kotlin
val playHandle = rememberKubaiPlayHandle()

IconButton(onClick = { playHandle.play() }) {
    KubaiIcon(
        icon = Bell,
        playHandle = playHandle,
        color = MaterialTheme.colorScheme.primary,
        contentDescription = "通知",
    )
}
```

#### 单次播放节奏与连续点击规则

| 风格 | 单次 `play()` 时长 | 播放期间再次调用 `play()` |
|---|---|---|
| **分层（Layered）** | 去程 `460 ms` → 停留 `240 ms` → 回程 `460 ms` | 去程或停留阶段忽略；回程阶段从当前画面平滑重走去程 |
| **双色（Duotone）** | 去程 `duotoneDurationMs` → 停留 `240 ms` → 回程 `360 ms` | 去程或停留阶段忽略；回程阶段从当前图层数值平滑重走去程 |
| **线条（Line）** | 完整播完一遍（循环类图标播完一整圈） | 普通线条从头重播；循环类线条播完当前一圈前忽略 |

### 3. 静态进度定格 / 跟手拖拽（`progress: Float`）

适用于下拉刷新跟手进度、滑块预览、滚动联动、引导页过渡或确定性截图。

```kotlin
var pullProgress by remember { mutableFloatStateOf(0.5f) }

KubaiIcon(
    icon = Folder,
    progress = pullProgress, // 0f = 静止，1f = 去程终点
    size = 32.dp,
    color = Color(0xFF5393FF),
)
```

- **零帧时钟开销**：不注册 `withFrameNanos` 动画协程，直接按传入的 `progress` 计算静态姿态。
- **安全边界处理**：非有限值（`NaN`、`Infinity`）按 `0f` 处理，其余数值自动钳制在 `0f..1f`。
- **各风格求值规则**：
  - **分层**：在 `(hover = false, active)` → `(hover = true, active)` 去程轨道上按 `progress` 采样。
  - **双色**：按 `progress * duotoneDurationMs` 计算去程姿态。
  - **线条**：`0f` 绘制静止态；`> 0f` 按 `progress * spanMs` 求值（循环图标 `spanMs` 为单圈时长）。

---

## API 参考

### `KubaiIcon` 参数表

`KubaiIcon` 提供三个互斥重载：状态受控（`hover`）、单次播放（`playHandle`）与静态进度（`progress`）。

| 参数 | 类型 | 默认值 | 适用范围 | 说明 |
|---|---|---|---|---|
| `icon` | `KubaiIconData` | *必填* | 全部 | 风格包中的顶层图标属性 |
| `modifier` | `Modifier` | `Modifier` | 全部 | 标准 Compose 修饰符 |
| `size` | `Dp` | `24.dp` | 全部 | 图标宽高 |
| `color` | `Color` | `LocalContentColor.current` | 全部 | 主色 |
| `light` | `Color?` | `null` | 双色 | 浅色图层颜色（含透明度）；`null` 时取 40% `color` + 60% 白色 |
| `variant` | `KubaiVariant?` | `null` | 分层、线条 | 视觉变体（分层 `COLOR`/`SOFT`；线条 `OUTLINE`/`LINE_DUO`/`FILL`/`SOLID_TINT`） |
| `strokeWidth` | `Float` | `2f` | 线条 | 线宽（`> 0f`），内置 `1.5f` / `2f` / `2.5f` 精细快照 |
| `background` | `Color?` | `null` | 线条（`LINE_DUO`、`SOLID_TINT`） | 表面混色目标；`null` 时浅色取白、深色取黑 |
| `badgeColor` | `KubaiBadgeColor` | `KubaiBadgeColor.Default` | 带角标图标 | `Default`、`Semantic` 或 `Custom(Color)` |
| `contentDescription` | `String?` | `null` | 全部 | 无障碍描述；为 `null` 时对读屏器隐藏 |
| `hover` | `Boolean` | `false` | 重载 1 | 受控悬停 / 触发状态 |
| `playHandle` | `KubaiPlayHandle` | — | 重载 2 | 由 `rememberKubaiPlayHandle()` 创建的单次播放句柄 |
| `progress` | `Float` | — | 重载 3 | 静态归一化去程进度（`0f..1f`） |
| `active` | `Boolean` | `false` | 分层（`tap = true`） | 受控选中态（如 `Bookmark`） |

### `KubaiIconData` 元数据

每个生成的图标属性均暴露只读元数据，方便在运行时读取：

- `icon.name: String` — 与上游一致的 kebab-case 名称（如 `"folder-plus"`）
- `icon.style: KubaiIconStyle` — `LAYERED`、`DUOTONE` 或 `LINE`
- `icon.viewBox: KubaiViewBox` — 原始 SVG 画布区域
- `icon.tap: Boolean` — 是否支持 `active` 选中态切换
- `icon.tone: Long?` — 角标语义色 ARGB 值（如 `0xFF16A34AL`），无角标时为 `null`

---

## 无障碍与减少动态效果

- **屏幕阅读器**：传入非空 `contentDescription` 时自动附加 `Role.Image` 与语义描述；默认为 `null` 时将装饰性图标从无障碍树中隐藏（`hideFromAccessibility()`）。
- **自动检测系统"减少动态效果"偏好**：
  - **Android**：读取 `Settings.Global.ANIMATOR_DURATION_SCALE == 0f`
  - **iOS**：监听 `UIAccessibilityIsReduceMotionEnabled()` 与 `UIAccessibilityReduceMotionStatusDidChangeNotification`
  - **Desktop**：读取 Windows `SPI_GETCLIENTAREAANIMATION`、macOS `NSWorkspace.accessibilityDisplayShouldReduceMotion` 与 Linux `gnome.Gtk/EnableAnimations`
- **开启减少动态效果时的表现**：
  - `hover` / `active`：分层与双色直接切换至目标姿态不播过渡动画，线条保持静止。
  - `playHandle.play()`：不启动动画。
  - `progress`：仍严格按调用方传入的进度渲染对应静态姿态。
- **手动覆盖**：在 Preview、测试或应用内"减少动效"开关中，可通过 `LocalReducedMotionOverride` 覆盖系统设置：

```kotlin
import androidx.compose.runtime.CompositionLocalProvider
import io.github.cuberwu.kubai.icons.platform.LocalReducedMotionOverride

CompositionLocalProvider(LocalReducedMotionOverride provides true) {
    // 该子树内的所有 KubaiIcon 均启用减少动态效果
}
```

---

## Tree-Shaking 与全量图标索引

### 默认用法：最小化包体积

每个图标均生成为独立文件中的顶层 `val` 属性，默认不汇总进全局注册表。常规业务中直接按需导入单个图标属性（如 `import io.github.cuberwu.kubai.icons.line.Search`），在 Android 开启 R8（`isMinifyEnabled = true`）或编译 Kotlin/Native 发布产物时，所有未使用的图标都会被完全裁剪。

### 按需启用：运行时全量索引（图标选择器 / 浏览器）

如果正在开发图标选择器、设计系统预览器或按名称动态查找图标的工具，各风格包均提供延迟加载的全量索引对象，需显式开启 `@OptIn(KubaiFullCatalogApi::class)`：

- `io.github.cuberwu.kubai.icons.layered.KubaiLayeredCatalog`
- `io.github.cuberwu.kubai.icons.duotone.KubaiDuotoneCatalog`
- `io.github.cuberwu.kubai.icons.line.KubaiLineCatalog`

> [!WARNING]
> 引用任一 `Kubai*Catalog` 对象会使该风格下的**全部图标**保持可达，从而阻止 R8 与 Kotlin/Native 裁剪未使用的图标。普通业务界面请直接导入单个图标属性。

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

## 示例应用

仓库内附带跨 Desktop 与 Android 的示例工程（[`sample/`](sample/)），包含两个主要页面：

- **图标库（Gallery）** — 浏览与搜索全部 5,345 个图标，点击原地播放动画，长按打开配置弹窗并一键复制调用代码。
- **配置演示（Playground）** — 实时体验 `hover`/`active`、`playHandle.play()`、`progress` 滑块、各视觉变体、`strokeWidth`、`light`、`badgeColor` 以及浅色/深色 `background` 混色对比。

在本地运行或构建示例应用：

```bash
# Desktop（macOS / Linux）
./gradlew :sample:run

# Desktop（Windows）
.\gradlew.bat :sample:run

# Android Debug APK（macOS / Linux）
./gradlew :sample:assembleDebug          # 输出至 sample/build/outputs/apk/debug/sample-debug.apk
./gradlew :sample:installDebug           # 直接安装到已连接的设备或模拟器

# Android Debug APK（Windows）
.\gradlew.bat :sample:assembleDebug
.\gradlew.bat :sample:installDebug
```

*（Android 示例应用需要 Android API 23+，仅提供 `debug` 构建变体。）*

---

## 版本策略与兼容性

- 四个库模块（`kubai-icons-core`、`-layered`、`-duotone`、`-line`）始终以**同一版本号**发布，版本号跟随上游 `kubai-icons`（当前 `0.22.0`）。
- 图标属性名严格对齐上游，不保留已更名图标的历史别名。
- **兼容更新**：上游新增图标、或同名图标的视觉与细节优化。
- **破坏性更新**：上游图标更名/删除，或公开 API 签名变更。

---

## 开源许可

- 本库源码与生成图标数据采用 **MIT License**，详见 [LICENSE](LICENSE)。
- 上游图标资产来自 [`kubai-icons`](https://github.com/kubai087/kubai-icons) 中采用 MIT 许可的目录（上游 `LICENSE-ICONS`）。
- **商标声明**：本库为非官方社区移植。根据上游 `LICENSING.md`，**Kubai** 与 **Lumno** 的名称和标志不受 MIT 许可覆盖。
