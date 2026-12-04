# Kubai Icons Compose

> **声明 / Notice**：本库是上游 [`kubai-icons`](https://github.com/kubai087/kubai-icons) 的**非官方社区移植（Unofficial Community Port）**，与 Kubai 官方无隶属关系。上游许可说明明确指出 **Kubai** 与 **Lumno** 的名称和标志不在 MIT 或任何开源许可范围内。

将上游 `kubai-icons` 的图标与动画移植为 **Compose Multiplatform** 图标库，供 Android、iOS 和桌面项目按需引入运行时核心与三种风格（分层、双色、线条）的数据包。Android 发布版支持 R8/ProGuard 代码压缩。

- **总图标数（5,345）**：分层（`layered`）3,105 个（含角标与斜杠变体）、双色（`duotone`）802 个、线条（`line`）1,438 个。
- **构建目标**包括 Android、Desktop JVM（macOS、Linux、Windows）、iOS 真机（`iosArm64`）和 Apple Silicon 模拟器（`iosSimulatorArm64`）。这些目标共用 `commonMain` 中的图标数据、绘制与动画逻辑。
- **上游基线**：通过 git submodule 固定在 `upstream/kubai-icons` 提交 `a19bd8748ae0ffdfa7633a99740c85c3ace6e7d7`（`kubai-icons@0.21.0`，含 PR #185 线条 `gx`/`gy` 变形优先级修复及与官方 `packages/swift` 对齐的 `background` / `progress` 能力）。

---

## 1. 安装依赖与 Maven 发布

四个库模块统一使用相同版本（当前 `0.21.0`），按需引入核心模块与对应风格的数据包：

| 模块 | Maven 坐标 | 说明 |
|---|---|---|
| 运行时核心（必选） | `io.github.cuberwu:kubai-icons-core:0.21.0` | `KubaiIcon` 组件、数据类型、路径解析、颜色引擎、三种风格绘制与动画 |
| 分层数据包（按需） | `io.github.cuberwu:kubai-icons-layered:0.21.0` | 3,105 个分层图标顶层属性（自动生成，含角标与斜杠版本） |
| 双色数据包（按需） | `io.github.cuberwu:kubai-icons-duotone:0.21.0` | 802 个双色图标顶层属性（自动生成） |
| 线条数据包（按需） | `io.github.cuberwu:kubai-icons-line:0.21.0` | 1,438 个线条图标顶层属性（自动生成） |

### 发布到本地 Maven 仓库并引入

四个库模块均已内置完整 Maven Central POM 元数据（`name`、`description`、`url`、MIT `licenses`、`developers`、`scm`）、Sources JAR 与 Javadoc JAR，以及条件式 GPG 签名配置。本地未配置签名密钥时签名任务自动跳过，可直接发布到本机 `~/.m2/repository`：

```bash
# Windows
.\gradlew.bat publishToMavenLocal

# Linux / macOS
./gradlew publishToMavenLocal
```

在消费方项目的 `settings.gradle.kts` 中开启 `mavenLocal()`，并在模块 `build.gradle.kts` 中按需添加依赖：

```kotlin
// settings.gradle.kts
dependencyResolutionManagement {
    repositories {
        mavenLocal()
        google()
        mavenCentral()
    }
}

// build.gradle.kts (Compose Multiplatform commonMain 或 Android dependencies)
dependencies {
    implementation("io.github.cuberwu:kubai-icons-core:0.21.0")
    // 按需引入需要用到的风格数据包：
    implementation("io.github.cuberwu:kubai-icons-layered:0.21.0")
    implementation("io.github.cuberwu:kubai-icons-duotone:0.21.0")
    implementation("io.github.cuberwu:kubai-icons-line:0.21.0")
}
```

### 用 GitHub Actions 构建图标库

将代码推到 GitHub 仓库的默认分支，在 **Actions → Build platform libraries → Run workflow** 选择要构建的分支。Ubuntu 和 macOS 分别构建并测试桌面 JVM 库；macOS 还运行核心模块的 iOS 模拟器测试，并将四个模块的所有目标打成 Maven 仓库。

构建成功后，在该次运行的 **Artifacts** 下载 `kubai-icons-maven`。解压后，将包含 `io/` 的目录加入消费项目的 `dependencyResolutionManagement.repositories`，如 `maven { url = uri("/path/to/kubai-icons-maven") }`。然后在 `commonMain.dependencies` 中使用上表的依赖坐标。macOS 与 Linux 共用 Desktop JVM 产物，Gradle 会为 iOS 选择对应的 Kotlin/Native 产物。手动试构建无需 Maven Central 凭据。

### 通过 GitHub Actions 自动发布到 Maven Central

首次发布前，在 Central Portal 确认命名空间 `io.github.cuberwu` 已验证，生成 User Token，并将用于签名的 GPG 公钥上传到 Central 支持的公钥服务器。在 GitHub 仓库的 **Settings → Secrets and variables → Actions → New repository secret** 添加下列值。

| Repository secret | 值 |
|---|---|
| `MAVEN_CENTRAL_USERNAME` | Central Portal 生成的 token username |
| `MAVEN_CENTRAL_PASSWORD` | 同一个 token 的 password |
| `SIGNING_IN_MEMORY_KEY` | `gpg --armor --export-secret-keys <指纹>` 导出的完整私钥文本，保留首尾行和换行 |
| `SIGNING_IN_MEMORY_KEY_PASSWORD` | 该私钥的密码 |

提交并推送准备发布的代码，确认 `gradle.properties` 中的源码链接和 `kubaiIconsVersion`。以版本 `0.21.0` 为例，在该提交上执行：

```bash
git tag v0.21.0
git push origin v0.21.0
```

推送版本标签会触发 **Build platform libraries**。标签必须等于 `v` 加项目版本。Linux 和 macOS 构建测试成功后，工作流会将四个模块的签名产物一次提交给 Central Portal，并等待状态变为 `PUBLISHED`。正式发布成功后，消费方即可通过 `mavenCentral()` 使用上表的依赖坐标。若上传已成功而状态查询超时，可凭日志中的 deployment ID 在 Portal 查看进度，或在 Actions 选择 **Re-run failed jobs** 重查。手动 **Run workflow** 可继续用于试构建。

[Central Portal 命名空间](https://central.sonatype.com/publishing/namespaces) · [生成 User Token](https://central.sonatype.com/usertoken) · [GPG 公钥分发](https://central.sonatype.org/publish/requirements/gpg/#distributing-your-public-key) · [自动发布与状态说明](https://central.sonatype.org/publish/publish-portal-api/)

### 手动上传到远端 Staging 仓库

正式发布时可在同一台 macOS 构建机上提交四个模块的全部目标。提供签名密钥与仓库凭据后，Gradle 会为 `kotlinMultiplatform`、`desktop`、`androidRelease`、`iosArm64` 和 `iosSimulatorArm64` 的发布产物生成 `.asc` 签名：

- **内存 GPG 密钥（推荐用于 CI）**：通过 Gradle 属性 `-PsigningInMemoryKey`（可选 `-PsigningInMemoryKeyId`）、`-PsigningInMemoryKeyPassword`，或环境变量 `SIGNING_IN_MEMORY_KEY`、`SIGNING_IN_MEMORY_KEY_ID`、`SIGNING_IN_MEMORY_KEY_PASSWORD` 传入。
- **本地 Keyring 文件**：也可使用标准 Gradle 属性 `-Psigning.keyId`、`-Psigning.secretKeyRingFile`、`-Psigning.password`。
- **远端仓库地址与凭据**：默认配置 `mavenCentralStaging` 仓库（可通过 `-PkubaiPublishingUrl` 或 `KUBAI_PUBLISHING_URL` 覆盖），凭据通过 `-PmavenCentralUsername` / `-PmavenCentralPassword` 或环境变量 `MAVEN_CENTRAL_USERNAME` / `MAVEN_CENTRAL_PASSWORD`（亦兼容 `OSSRH_USERNAME` / `OSSRH_PASSWORD`）提供。

```bash
./gradlew publishAllPublicationsToMavenCentralStagingRepository
```

> **关于体积与压缩（Tree-Shaking）**：每个图标都是独立的顶层 `val` 属性（每个图标一个文件，不汇总进全量对象或字符串查找表）。在 Android 发布版开启 R8（`isMinifyEnabled = true`）后，未被 app 引用的图标会被完全裁剪掉。

---

## 2. 三种风格的写法

所有风格都通过统一的 `KubaiIcon(...)` 组件渲染（不与 Compose 自带的 `Icon()` 互换），按名字直接导入各风格包下的顶层属性。当三种风格有同名图标时，可以使用 Kotlin 的 `import ... as ...` 别名。

### 2.1 分层风格（Layered）

包名：`io.github.cuberwu.kubai.icons.layered`  
支持变体：`KubaiVariant.COLOR`（默认）、`KubaiVariant.SOFT`；部分带 `tap = true` 的图标（如 `Bookmark`）支持 `active` 状态。  
*(注：按设计决定，分层风格不绘制 SVG 阴影与高光滤镜，其余形状、渐变、描边、遮罩与动画均对齐上游。)*

```kotlin
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.cuberwu.kubai.icons.KubaiBadgeColor
import io.github.cuberwu.kubai.icons.KubaiIcon
import io.github.cuberwu.kubai.icons.KubaiVariant
import io.github.cuberwu.kubai.icons.layered.Bookmark
import io.github.cuberwu.kubai.icons.layered.Folder
import io.github.cuberwu.kubai.icons.layered.FolderPlus

// 默认 24.dp、跟随 LocalContentColor.current、COLOR 变体
KubaiIcon(icon = Folder)

// 指定主色、SOFT 变体与角标语义色
KubaiIcon(
    icon = FolderPlus,
    size = 24.dp,
    color = Color(0xFF5393FF),
    variant = KubaiVariant.SOFT,
    badgeColor = KubaiBadgeColor.Semantic,
    contentDescription = "新建文件夹",
)

// 支持 active 状态的图标（如 Bookmark）
KubaiIcon(
    icon = Bookmark,
    color = Color(0xFF5393FF),
    hover = isHovered,
    active = isBookmarked,
    contentDescription = "收藏",
)
```

### 2.2 双色风格（Duotone）

包名：`io.github.cuberwu.kubai.icons.duotone`  
默认以 40% 主色与 60% 白色混合出浅色调，保留主色透明度。传入 `light` 可以独立指定浅色图层的颜色和透明度。角标中的浅色图层也使用 `light`，主色图层由 `badgeColor` 控制。

```kotlin
import androidx.compose.ui.graphics.Color
import io.github.cuberwu.kubai.icons.KubaiBadgeColor
import io.github.cuberwu.kubai.icons.KubaiIcon
import io.github.cuberwu.kubai.icons.duotone.Bell
import io.github.cuberwu.kubai.icons.duotone.BellPlus

KubaiIcon(
    icon = Bell,
    color = Color(0xFF5393FF),
    light = Color(0xFFFFD6A5),
    hover = isSelected,
)

KubaiIcon(
    icon = BellPlus,
    color = Color(0xFF5393FF),
    badgeColor = KubaiBadgeColor.Custom(Color(0xFF7C3AED)),
    contentDescription = "新增提醒",
)
```

### 2.3 线条风格（Line）与 `background` 背景混色

包名：`io.github.cuberwu.kubai.icons.line`  
支持四种变体：`KubaiVariant.OUTLINE`（默认）、`KubaiVariant.LINE_DUO`、`KubaiVariant.FILL`、`KubaiVariant.SOLID_TINT`，以及任意大于 `0f` 的线宽 `strokeWidth`（内置精细快照：`1.5f`、`2f`、`2.5f`，其他正值按上游规则缩放）。

**`background: Color? = null` 混色规则（与上游官方 `packages/swift` 完全一致）**：
- 仅对线条风格的 `LINE_DUO`（42% 主色 + 58% 背景）与 `SOLID_TINT`（20% 主色 + 80% 背景）生效；
- `background == null`（默认不传）时，浅色模式向 `Color.White`（`#FFFFFF`）混合，系统深色模式（`isSystemInDarkTheme()`）下自动向 `Color.Black`（`#000000`）混合；
- 当图标放在深色卡片或彩色表面上时，可显式传入表面颜色 `background = Color(0xFF1E293B)`，使浅描边/填充自然融入背景；
- 对分层、双色以及线条 `OUTLINE` / `FILL` 不产生任何影响。

```kotlin
import androidx.compose.ui.graphics.Color
import io.github.cuberwu.kubai.icons.KubaiBadgeColor
import io.github.cuberwu.kubai.icons.KubaiIcon
import io.github.cuberwu.kubai.icons.KubaiVariant
import io.github.cuberwu.kubai.icons.line.FolderPlus
import io.github.cuberwu.kubai.icons.line.Search

// 自动跟随系统深浅色模式（浅色向白混色，深色向黑混色）
KubaiIcon(
    icon = Search,
    color = Color(0xFF5393FF),
    variant = KubaiVariant.LINE_DUO,
    strokeWidth = 2f,
    hover = isSearching,
)

// 显式指定深色卡片背景色，使 SOLID_TINT 的 20% 填充区与深色表面自然贴合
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

### 参数一览

`KubaiIcon` 提供三个互斥的公开重载（`hover`、`playHandle`、`progress` 三选一，不可同时传入）：

| 参数 | 类型 | 默认值 | 说明 |
|---|---|---|---|
| `icon` | `KubaiIconData` | 必填 | 数据包中的顶层图标属性 |
| `modifier` | `Modifier` | `Modifier` | 标准 Compose 修饰符 |
| `size` | `Dp` | `24.dp` | 图标宽高 |
| `color` | `Color` | `LocalContentColor.current` | 主色（不传时跟随周围内容颜色） |
| `light` | `Color?` | `null` | 双色风格的浅色图层颜色，默认由主色混合得出；适用于全部三个重载 |
| `variant` | `KubaiVariant?` | `null`（分层 `COLOR`，线条 `OUTLINE`） | 视觉变体 |
| `strokeWidth` | `Float` | `2f` | 线宽（仅线条风格生效，任意 `> 0f`） |
| `background` | `Color?` | `null` | 线条 `LINE_DUO`/`SOLID_TINT` 混色目标；`null` 时浅色取白、深色取黑 |
| `badgeColor` | `KubaiBadgeColor` | `KubaiBadgeColor.Default` | 角标颜色：`Default`（分层黑白、双色/线条随主色）、`Semantic`、`Custom(Color)` |
| `contentDescription` | `String?` | `null` | 无障碍名称；传 `null` 时对读屏隐藏 |
| `hover` | `Boolean` | `false` | 受控触发态（与 `playHandle`、`progress` 互斥重载） |
| `playHandle` | `KubaiPlayHandle` | — | 单次播放句柄（与 `hover`、`progress` 互斥重载） |
| `progress` | `Float` | — | 归一化静态进度 `0f..1f`（与 `hover`、`playHandle` 互斥重载） |
| `active` | `Boolean` | `false` | 已选中态（仅对上游 `tap = true` 图标生效，如 `Bookmark`） |

---

## 3. 三种动画与进度用法：`hover`、"播放一遍" 与静态 `progress`

**重要设计**：`KubaiIcon` 自身**不注册任何触摸或点击监听**（核心源码中不包含 `clickable` 或 `pointerInput`）。何时触发动画完全由外层 Compose 控件（导航栏项、按钮、开关、列表项、滑块或手势容器等）决定。

### 3.1 用法一：受控 `hover`（悬停 / 选中态保持）

适用于希望图标在某个布尔状态为 `true` 期间**停留在触发姿态**的场景（例如导航栏当前选中项、设置开关开启状态）：

```kotlin
var activeTab by remember { mutableStateOf(false) }

ListItem(
    leadingContent = {
        KubaiIcon(
            icon = FolderPlus,
            color = Color(0xFF5393FF),
            hover = activeTab, // true 时播放去程并停在触发姿态；false 时播放回程回到静止
        )
    },
    headlineContent = { Text("保持触发姿态") },
    trailingContent = {
        Switch(checked = activeTab, onCheckedChange = { activeTab = it })
    },
)
```

- **分层 / 双色**：`hover` 变为 `true` 播放去程并停留在触发姿态，变回 `false` 播放回程；动画途中改变方向会平滑衔接不跳变。
- **线条**：`hover` 由 `false` 变为 `true` 触发效果并自动回到静止；循环类线条图标（如 `Wifi`）在 `hover = true` 期间持续循环，变为 `false` 后播完当前一圈停在静止画面。

### 3.2 用法二："播放一遍"（One-Shot `KubaiPlayHandle`）

适用于移动端按钮点击反馈等"点一下完整播完一遍并回到静止"的场景。使用 `rememberKubaiPlayHandle()` 创建句柄，传给 `KubaiIcon(icon, playHandle = ...)`，并在外层按钮的 `onClick` 中调用 `playHandle.play()`：

```kotlin
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import io.github.cuberwu.kubai.icons.KubaiIcon
import io.github.cuberwu.kubai.icons.layered.FolderPlus
import io.github.cuberwu.kubai.icons.rememberKubaiPlayHandle

val playHandle = rememberKubaiPlayHandle()

Button(onClick = { playHandle.play() }) {
    KubaiIcon(
        icon = FolderPlus,
        playHandle = playHandle,
        color = Color.White,
    )
    Spacer(Modifier.width(8.dp))
    Text("新建文件夹")
}
```

**各风格"播放一遍"的时长与连续点击规则（与上游一致，无额外策略参数）**：

| 风格 | 单次播放时长 | 连续点击行为 |
|---|---|---|
| **分层（Layered）** | 去程 `460 ms` → 停留 `240 ms` → 回程 `460 ms` | 去程或停留阶段再次点击忽略（不推迟回程）；回程途中再次点击从当前画面平滑重走去程 |
| **双色（Duotone）** | 去程按图标自身 `duotoneDurationMs`（`ms` 或 `480 + (关键帧数 - 1) * 110`）→ 停留 `240 ms` → 回程 `360 ms` | 去程或停留阶段再次点击忽略；回程途中再次点击从当前数值平滑重走去程 |
| **线条（Line）** | 完整播放一遍（循环类图标播放完整一圈） | 普通线条播放途中再次点击从头重播；循环类线条播放期间再次点击忽略 |

### 3.3 用法三：静态进度定格（`progress: Float`）

与上游官方 `packages/swift` 的 `progress` 构造器一致，适用于下拉刷新跟手进度、滑块预览、引导页联动或静态截图：

```kotlin
var pullProgress by remember { mutableFloatStateOf(0.5f) }

KubaiIcon(
    icon = Folder,
    progress = pullProgress, // 0f = 静止，1f = 去程终点（非有限值按 0f，越界钳制在 0f..1f）
    size = 32.dp,
    color = Color(0xFF5393FF),
)
```

- **零帧时钟开销**：无论静止还是持续拖动改变 `progress`，都不注册 `withFrameNanos` 动画协程，直接按当前值计算静态姿态。
- **各风格求值规则**：
  - **分层**：在 `(hover = false, active)` 到 `(hover = true, active)` 去程录制轨道按 `k = progress` 采样（轨道已含上游缓动）。
  - **双色**：从静止向触发姿态按 `progress * duotoneDurationMs` 求值。
  - **线条**：`progress <= 0f` 为静止画面；`progress > 0f` 按 `progress * spanMs` 求值（循环效果 `spanMs` 为单圈时长）。
- **减少动态效果**：`progress` 为外层显式指定的静态采样，系统开启"减少动态效果"时仍按传入的 `progress` 绘制对应姿态；而 `hover` 与 `playHandle` 模式会自动遵循系统"减少动态效果 / 移除动画"设置（分层/双色直接跳到目标姿态，线条不播放）。

---

## 4. 示例 App（Desktop & Android）

示例工程位于 [`sample/`](sample/)，包含以下典型用法，同时覆盖受控 `hover` 停留、`playHandle.play()` 播放一遍、`progress` 滑块实时联动与线条深色背景混色：

1. **导航栏（NavigationBar）**：四个标签页分别使用分层 `Folder`、双色 `Bell`、线条 `Search`、分层 `Bookmark`（含 `hover` 与 `active` 状态切换）。
2. **按钮（Action Buttons）**：四个按钮点击触发 `playHandle.play()`，分别展示分层 `FolderPlus`、双色 `BellPlus`、线条 `Heart`、循环线条 `Wifi` 的单次完整播放。
3. **设置列表（Settings List）**：包含 `Switch` 开关控制 `hover` 停留与 `Bookmark` 的 `active` 状态，以及 `FilterChip` 实时切换分层变体、线条变体、线宽（`1.5` / `2` / `2.5`）和角标颜色（`Default` / `Semantic` / `Custom`）。
4. **静态进度与深色背景预览（Progress & Line Background）**：使用 `Slider` 实时驱动分层 `Folder`、分层 `Bookmark`（联动 `active`）、双色 `Bell` 与线条 `Folder` 的 `progress` 姿态；并在深色卡片表面对比展示线条 `LINE_DUO` / `SOLID_TINT` 显式传入深色 `background` 的混色效果。

在桌面上运行示例 App：

```bash
# Windows
.\gradlew.bat :sample:run

# Linux / macOS
./gradlew :sample:run
```

---

## 5. 版本策略与上游同步

- 四个库模块（`kubai-icons-core`、`-layered`、`-duotone`、`-line`）始终以**同一版本号**发布。
- 图标名严格与上游保持一致，**不保留旧名字的兼容别名**。
- **破坏性更新（Breaking / Major）**：上游**改名**或**删除**任何已有图标、或公开接口删除/修改已有参数与类型，均属于破坏性更新。
- **兼容更新（Minor / Patch）**：上游**新增图标**，或**图标名不变但画法微调（内容修改）**属于兼容更新。
- **条件式自动合并（5 条门禁）**：上游同步工作流（[`.github/workflows/sync-upstream.yml`](.github/workflows/sync-upstream.yml)，支持每周定时触发与手动 `workflow_dispatch` 触发）在以下五条门禁**全部通过**时才允许自动合并，任一不通过则留交人工审查并列出具体原因：
  1. **名字清单（`manifest`）**：三种风格清单无改名、无删除（允许新增与内容修改）。
  2. **保真核对（`parity`）**：全部风格静态与动画逐像素保真核对通过。
  3. **编译与测试（`build-and-tests`）**：同步任务在 Ubuntu 上构建并运行 Android 与桌面测试。iOS 模拟器测试由上述 macOS 工作流执行。
  4. **公开接口（`public-api`）**：公开 API 仅有新增，无删除或修改已有图标名、公开符号、参数或类型。
  5. **上游算法文件（`upstream-algorithms`）**：四个被移植的上游核心算法文件（`duotone.js`、`line.js`、`line-motion.js`、`color.js`）SHA-256 哈希无变化。

---

## 6. 许可与商标说明

- **本仓库代码与生成数据**：采用 **MIT License**（见 [`LICENSE`](LICENSE)）。
- **使用的上游资产（MIT）**：本仓库仅以 git submodule 方式引用 `upstream/kubai-icons` 中采用 MIT 许可（上游 `LICENSE-ICONS`）的目录：`icons/`、`icons-duotone/`、`icons-line/`、`badges/`、`packages/`。
- **严格排除的上游受限目录**：本仓库及所有工具链（`tools/converter`、`tools/parity`、`tools/sync`）**不导入、不运行、不复制**上游保留所有权利的 `tools/`、`tests/`、`site/`、`docs/`（`LICENSE-SITE`）以及 Skill 许可目录 `src/`、`scripts/`、`styles/`（`LICENSE`），并由自动化脚本 `tools/checks/src/check-a3-upstream-license.mjs` 持续门禁检查。
- **商标与非官方声明**：本库为**非官方的社区移植**。根据上游 `LICENSING.md`，**Kubai** 和 **Lumno** 的名称与标志不受 MIT 许可覆盖，归其各自权利人所有。

---

## 7. 开发与本地验证命令

```bash
# 初始化上游子模块
git submodule update --init

# 安装保真核对工具依赖
npm --prefix tools/parity ci

# 全量构建、单元测试、Desktop 示例渲染测试并发布到本地 Maven
.\gradlew.bat build publishToMavenLocal :kubai-icons-core:desktopTest :kubai-icons-core:testDebugUnitTest :sample:desktopTest --console=plain

# 从上游重新生成三个数据包、清单与分层录制报告
node tools/converter/src/cli.mjs

# 运行全部结构与清单检查（A2, A3, A5, A6, A16, A17, A20, A24）
node tools/checks/src/run-all.mjs

# 验证生成结果逐字节确定性（A4）
node tools/checks/src/check-a4-determinism.mjs --check-git-diff

# 验证发布版最小 APK 的 R8 压缩裁剪（A7）
node tools/checks/src/check-a7-tree-shaking.mjs

# 本地模拟上游变化验证五条同步门禁（A23）
node tools/sync/src/verify-a23-gates.mjs

# 验证保真核对故障检出与差异图生成（A22）
node tools/parity/src/verify-a22-fault.mjs

# 运行全部风格逐像素保真核对（A8–A15, A18, A26）
node tools/parity/src/cli.mjs --style duotone
node tools/parity/src/cli.mjs --style duotone-motion
node tools/parity/src/cli.mjs --style line
node tools/parity/src/cli.mjs --style component
node tools/parity/src/cli.mjs --style layered
```
