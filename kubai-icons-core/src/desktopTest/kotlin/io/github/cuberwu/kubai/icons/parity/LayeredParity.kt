package io.github.cuberwu.kubai.icons.parity

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.cuberwu.kubai.icons.KubaiBadgeColor
import io.github.cuberwu.kubai.icons.KubaiIcon
import io.github.cuberwu.kubai.icons.KubaiIconData
import io.github.cuberwu.kubai.icons.KubaiVariant
import io.github.cuberwu.kubai.icons.LayeredBody
import io.github.cuberwu.kubai.icons.motion.LAYERED_DURATION_MS
import io.github.cuberwu.kubai.icons.platform.LocalReducedMotionOverride
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import java.io.BufferedOutputStream
import java.io.DataOutputStream
import java.io.File
import java.net.Socket
import java.net.URLClassLoader
import kotlin.math.roundToLong
import kotlin.system.exitProcess

/**
 * High-throughput Compose Desktop offscreen parity renderer for layered icons (R7, R9, R14, A12, A14, A15).
 *
 * Drives the real [KubaiIcon] composable inside [ImageComposeScene] with a deterministic virtual
 * frame clock and streams straight unpremultiplied RGBA_8888 frames directly over a local loopback
 * TCP socket (`-Dkubai.parity.port=...`) to the Node parity verifier — eliminating disk I/O and
 * PNG encode/decode overhead across hundreds of thousands of frames.
 *
 * Modes (`-Dkubai.parity.mode=...`):
 * - `static`: renders arbitrary `(icon, size, color, variant, badgeColor, hover, active)` scenes (A12).
 * - `motion129`: renders uninterrupted forward (0->1) and return (1->0) across requested steps in 0..128 (A14).
 * - `interrupt`: renders 6 mid-flight interruption timelines (fwd at 1/4, 1/2, 3/4 -> ret and
 *   ret at 1/4, 1/2, 3/4 -> fwd) plus tap `active` interruptions, capturing pre-reversal, reversal,
 *   8 trajectory progress points, and static target landing pose (A15).
 */
object LayeredParity {
    private const val MOTION_STEPS = 128

    @JvmStatic
    fun main(args: Array<String>) {
        val mode = System.getProperty("kubai.parity.mode") ?: error("Missing -Dkubai.parity.mode")
        val requestPath = System.getProperty("kubai.parity.request") ?: error("Missing -Dkubai.parity.request")
        val iconClasspath = System.getProperty("kubai.parity.iconClasspath") ?: error("Missing -Dkubai.parity.iconClasspath")
        val port = System.getProperty("kubai.parity.port")?.toInt() ?: error("Missing -Dkubai.parity.port")

        val urls = iconClasspath
            .split(File.pathSeparator)
            .filter { it.isNotBlank() }
            .map { File(it).toURI().toURL() }
            .toTypedArray()

        val lines = File(requestPath).readLines(Charsets.UTF_8)
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }

        val loader = URLClassLoader(urls, KubaiIconData::class.java.classLoader)
        try {
            Socket("127.0.0.1", port).use { socket ->
                socket.tcpNoDelay = true
                val out = DataOutputStream(BufferedOutputStream(socket.getOutputStream(), 1 shl 20))
                val rendered = when (mode) {
                    "static" -> runStaticMode(lines, loader, out)
                    "motion129" -> runMotion129Mode(lines, loader, out)
                    "interrupt" -> runInterruptMode(lines, loader, out)
                    else -> error("Unknown kubai.parity.mode: '$mode'")
                }
                // End-of-stream sentinel
                out.writeInt(-1)
                out.flush()
                println("LayeredParity[$mode]: streamed $rendered RGBA frames")
            }
        } catch (t: Throwable) {
            t.printStackTrace()
            exitProcess(1)
        } finally {
            loader.close()
        }
    }

    private fun loadIcon(loader: URLClassLoader, ktClassName: String, getterName: String): KubaiIconData {
        val clazz = loader.loadClass(ktClassName)
        val getter = clazz.getMethod(getterName)
        val icon = getter.invoke(null) as KubaiIconData
        require(icon.body is LayeredBody) { "Expected LayeredBody for '${icon.name}'" }
        return icon
    }

    private class ReusableFrameReader(private val sizePx: Int) : AutoCloseable {
        private val info = ImageInfo(sizePx, sizePx, ColorType.RGBA_8888, ColorAlphaType.PREMUL)
        private val bitmap = Bitmap().apply { allocPixels(info) }

        fun readAndClose(image: Image): ByteArray = try {
            check(image.readPixels(bitmap)) { "Failed to read Skia Image into RGBA_8888 PREMUL Bitmap" }
            bitmap.readPixels(info, sizePx * 4, 0, 0)
                ?: error("Failed to read RGBA_8888 PREMUL pixels from Skia Bitmap")
        } finally {
            image.close()
        }

        override fun close() {
            bitmap.close()
        }
    }

    private fun writeFrame(out: DataOutputStream, sceneIndex: Int, rgba: ByteArray) {
        out.writeInt(sceneIndex)
        out.writeInt(rgba.size)
        out.write(rgba)
    }

    /**
     * Request TSV per line:
     *   sceneIdx \t ktClass \t getter \t sizePx \t colorHex \t variant \t badgeColor \t hover \t active
     */
    private fun runStaticMode(
        lines: List<String>,
        loader: URLClassLoader,
        out: DataOutputStream,
    ): Int {
        if (lines.isEmpty()) return 0

        data class StaticRow(
            val sceneIdx: Int,
            val ktClass: String,
            val getter: String,
            val sizePx: Int,
            val color: Color,
            val variant: KubaiVariant?,
            val badgeColor: KubaiBadgeColor,
            val hover: Boolean,
            val active: Boolean,
        )

        val rows = lines.map { line ->
            val c = line.split('\t')
            require(c.size >= 9) { "Malformed static request line: $line" }
            StaticRow(
                sceneIdx = c[0].toInt(),
                ktClass = c[1],
                getter = c[2],
                sizePx = c[3].toInt(),
                color = parseHexColor(c[4]),
                variant = parseVariant(c[5]),
                badgeColor = parseBadgeColor(c[6]),
                hover = c[7].toBooleanStrict(),
                active = c[8].toBooleanStrict(),
            )
        }

        val iconCache = HashMap<String, KubaiIconData>(4096)
        var count = 0
        for ((sizePx, group) in rows.groupBy { it.sizePx }) {
            val firstIcon = iconCache.getOrPut(group[0].ktClass) { loadIcon(loader, group[0].ktClass, group[0].getter) }
            val iconState = mutableStateOf(firstIcon)
            val colorState = mutableStateOf(group[0].color)
            val variantState = mutableStateOf(group[0].variant)
            val badgeState = mutableStateOf(group[0].badgeColor)
            val hoverState = mutableStateOf(group[0].hover)
            val activeState = mutableStateOf(group[0].active)
            val runKeyState = mutableStateOf(0)

            val scene = ImageComposeScene(width = sizePx, height = sizePx, density = Density(1f)) {
                CompositionLocalProvider(LocalReducedMotionOverride provides false) {
                    key(runKeyState.value) {
                        KubaiIcon(
                            icon = iconState.value,
                            size = sizePx.dp,
                            color = colorState.value,
                            variant = variantState.value,
                            badgeColor = badgeState.value,
                            hover = hoverState.value,
                            active = activeState.value,
                        )
                    }
                }
            }
            val reader = ReusableFrameReader(sizePx)
            try {
                for (row in group) {
                    val icon = iconCache.getOrPut(row.ktClass) { loadIcon(loader, row.ktClass, row.getter) }
                    iconState.value = icon
                    colorState.value = row.color
                    variantState.value = row.variant
                    badgeState.value = row.badgeColor
                    hoverState.value = row.hover
                    activeState.value = row.active
                    runKeyState.value++
                    val image = scene.render(nanoTime = 0L)
                    writeFrame(out, row.sceneIdx, reader.readAndClose(image))
                    count++
                }
            } finally {
                reader.close()
                scene.close()
            }
        }
        return count
    }

    /**
     * Request TSV per line (one icon per line):
     *   baseSceneIdx \t ktClass \t getter \t sizePx \t colorHex \t variant \t badgeColor \t fwdStepsCsv \t backStepsCsv
     *
     * `fwdStepsCsv` and `backStepsCsv` list exact integer steps in `0..128` to capture for that icon.
     * Frame index written to stream = `baseSceneIdx + (track * 129 + step)` where `track = 0` (forward), `1` (back).
     */
    private fun runMotion129Mode(
        lines: List<String>,
        loader: URLClassLoader,
        out: DataOutputStream,
    ): Int {
        if (lines.isEmpty()) return 0

        data class MotionRow(
            val baseSceneIdx: Int,
            val ktClass: String,
            val getter: String,
            val sizePx: Int,
            val color: Color,
            val variant: KubaiVariant?,
            val badgeColor: KubaiBadgeColor,
            val fwdSteps: IntArray,
            val backSteps: IntArray,
        )

        fun parseSteps(csv: String): IntArray {
            if (csv.isBlank() || csv == "-") return IntArray(0)
            if (csv == "ALL") return IntArray(MOTION_STEPS + 1) { it }
            return csv.split(',').map { it.trim().toInt() }.toIntArray()
        }

        val rows = lines.map { line ->
            val c = line.split('\t')
            require(c.size >= 9) { "Malformed motion129 request line: $line" }
            MotionRow(
                baseSceneIdx = c[0].toInt(),
                ktClass = c[1],
                getter = c[2],
                sizePx = c[3].toInt(),
                color = parseHexColor(c[4]),
                variant = parseVariant(c[5]),
                badgeColor = parseBadgeColor(c[6]),
                fwdSteps = parseSteps(c[7]),
                backSteps = parseSteps(c[8]),
            )
        }

        var count = 0
        val dur = LAYERED_DURATION_MS.toDouble()

        for ((sizePx, group) in rows.groupBy { it.sizePx }) {
            val firstIcon = loadIcon(loader, group[0].ktClass, group[0].getter)
            val iconState = mutableStateOf(firstIcon)
            val colorState = mutableStateOf(group[0].color)
            val variantState = mutableStateOf(group[0].variant)
            val badgeState = mutableStateOf(group[0].badgeColor)
            val hoverState = mutableStateOf(false)
            val runKeyState = mutableStateOf(0)

            val scene = ImageComposeScene(width = sizePx, height = sizePx, density = Density(1f)) {
                CompositionLocalProvider(LocalReducedMotionOverride provides false) {
                    key(runKeyState.value) {
                        KubaiIcon(
                            icon = iconState.value,
                            size = sizePx.dp,
                            color = colorState.value,
                            variant = variantState.value,
                            badgeColor = badgeState.value,
                            hover = hoverState.value,
                            active = false,
                        )
                    }
                }
            }

            val reader = ReusableFrameReader(sizePx)
            try {
                var clockBaseMs = 0.0
                fun renderMs(ms: Double): Image = scene.render(nanoTime = (ms * 1_000_000.0).roundToLong())
                fun tickMs(ms: Double) { renderMs(ms).close() }

                for (row in group) {
                    val icon = loadIcon(loader, row.ktClass, row.getter)
                    iconState.value = icon
                    colorState.value = row.color
                    variantState.value = row.variant
                    badgeState.value = row.badgeColor

                    // Fresh rest composition
                    hoverState.value = false
                    runKeyState.value++
                    clockBaseMs += 10_000.0
                    val t0 = clockBaseMs
                    tickMs(t0) // compose rest

                    // Forward track (0 -> 1)
                    hoverState.value = true
                    tickMs(t0) // launch forward LaunchedEffect
                    val imgFwd0 = renderMs(t0) // anchor t0 (k = 0)
                    var fwdIdx = 0
                    if (row.fwdSteps.isNotEmpty() && row.fwdSteps[0] == 0) {
                        writeFrame(out, row.baseSceneIdx + 0, reader.readAndClose(imgFwd0))
                        count++
                        fwdIdx = 1
                    } else {
                        imgFwd0.close()
                    }
                    while (fwdIdx < row.fwdSteps.size) {
                        val step = row.fwdSteps[fwdIdx++]
                        val img = renderMs(t0 + (step.toDouble() / MOTION_STEPS) * dur)
                        writeFrame(out, row.baseSceneIdx + step, reader.readAndClose(img))
                        count++
                    }
                    // Ensure forward completes to settled hovered pose before starting return
                    if (row.fwdSteps.isEmpty() || row.fwdSteps.last() < MOTION_STEPS) {
                        tickMs(t0 + dur)
                    }

                    // Return track (1 -> 0)
                    if (row.backSteps.isNotEmpty()) {
                        val tRet0 = t0 + dur + 1000.0
                        hoverState.value = false
                        tickMs(tRet0) // launch return LaunchedEffect
                        val imgBack0 = renderMs(tRet0) // anchor tRet0 (k = 0)
                        var backIdx = 0
                        if (row.backSteps[0] == 0) {
                            writeFrame(out, row.baseSceneIdx + (MOTION_STEPS + 1) + 0, reader.readAndClose(imgBack0))
                            count++
                            backIdx = 1
                        } else {
                            imgBack0.close()
                        }
                        while (backIdx < row.backSteps.size) {
                            val step = row.backSteps[backIdx++]
                            val img = renderMs(tRet0 + (step.toDouble() / MOTION_STEPS) * dur)
                            writeFrame(out, row.baseSceneIdx + (MOTION_STEPS + 1) + step, reader.readAndClose(img))
                            count++
                        }
                    }
                }
            } finally {
                reader.close()
                scene.close()
            }
        }
        return count
    }

    /**
     * Request TSV per line (one interruption scenario per line):
     *   baseSceneIdx \t ktClass \t getter \t sizePx \t colorHex \t variant \t badgeColor \t
     *   initHover \t initActive \t midHover \t midActive \t interruptFraction \t endHover \t endActive
     *
     * Emits 11 consecutive scene indices per scenario starting at `baseSceneIdx`:
     *   +0: pre-reversal frame at exact `t_interrupt` (before flipping target)
     *   +1: reversal frame at exact `t_interrupt` (`k_new = 0`, immediately after flipping target)
     *   +2..+9: interrupted trajectory at `k_new = 1/8, 2/8, 3/8, 4/8, 5/8, 6/8, 7/8, 8/8`
     *   +10: freshly composed static target pose `(endHover, endActive)` for exact landing comparison
     */
    private fun runInterruptMode(
        lines: List<String>,
        loader: URLClassLoader,
        out: DataOutputStream,
    ): Int {
        if (lines.isEmpty()) return 0

        data class InterruptRow(
            val baseSceneIdx: Int,
            val ktClass: String,
            val getter: String,
            val sizePx: Int,
            val color: Color,
            val variant: KubaiVariant?,
            val badgeColor: KubaiBadgeColor,
            val initHover: Boolean,
            val initActive: Boolean,
            val midHover: Boolean,
            val midActive: Boolean,
            val fraction: Double,
            val endHover: Boolean,
            val endActive: Boolean,
        )

        val rows = lines.map { line ->
            val c = line.split('\t')
            require(c.size >= 14) { "Malformed interrupt request line: $line" }
            InterruptRow(
                baseSceneIdx = c[0].toInt(),
                ktClass = c[1],
                getter = c[2],
                sizePx = c[3].toInt(),
                color = parseHexColor(c[4]),
                variant = parseVariant(c[5]),
                badgeColor = parseBadgeColor(c[6]),
                initHover = c[7].toBooleanStrict(),
                initActive = c[8].toBooleanStrict(),
                midHover = c[9].toBooleanStrict(),
                midActive = c[10].toBooleanStrict(),
                fraction = c[11].toDouble(),
                endHover = c[12].toBooleanStrict(),
                endActive = c[13].toBooleanStrict(),
            )
        }

        val iconCache = HashMap<String, KubaiIconData>()
        var count = 0
        val dur = LAYERED_DURATION_MS.toDouble()

        for ((sizePx, group) in rows.groupBy { it.sizePx }) {
            val firstIcon = iconCache.getOrPut(group[0].ktClass) { loadIcon(loader, group[0].ktClass, group[0].getter) }
            val iconState = mutableStateOf(firstIcon)
            val colorState = mutableStateOf(group[0].color)
            val variantState = mutableStateOf(group[0].variant)
            val badgeState = mutableStateOf(group[0].badgeColor)
            val hoverState = mutableStateOf(false)
            val activeState = mutableStateOf(false)
            val runKeyState = mutableStateOf(0)

            val scene = ImageComposeScene(width = sizePx, height = sizePx, density = Density(1f)) {
                CompositionLocalProvider(LocalReducedMotionOverride provides false) {
                    key(runKeyState.value) {
                        KubaiIcon(
                            icon = iconState.value,
                            size = sizePx.dp,
                            color = colorState.value,
                            variant = variantState.value,
                            badgeColor = badgeState.value,
                            hover = hoverState.value,
                            active = activeState.value,
                        )
                    }
                }
            }

            val reader = ReusableFrameReader(sizePx)
            try {
                var clockBaseMs = 0.0
                fun renderMs(ms: Double): Image = scene.render(nanoTime = (ms * 1_000_000.0).roundToLong())
                fun tickMs(ms: Double) { renderMs(ms).close() }

                for (row in group) {
                    val icon = iconCache.getOrPut(row.ktClass) { loadIcon(loader, row.ktClass, row.getter) }
                    iconState.value = icon
                    colorState.value = row.color
                    variantState.value = row.variant
                    badgeState.value = row.badgeColor

                    // 1. Fresh composition at initial settled pose (initHover, initActive)
                    hoverState.value = row.initHover
                    activeState.value = row.initActive
                    runKeyState.value++
                    clockBaseMs += 10_000.0
                    val t0 = clockBaseMs
                    tickMs(t0) // compose initial pose

                    // 2. Start first transition toward (midHover, midActive)
                    hoverState.value = row.midHover
                    activeState.value = row.midActive
                    tickMs(t0) // launch LaunchedEffect
                    tickMs(t0) // anchor t0

                    // 3. Advance to exact interruption instant `tInt = t0 + dur * fraction`
                    val tInt = t0 + dur * row.fraction
                    val preRevImg = renderMs(tInt)
                    writeFrame(out, row.baseSceneIdx + 0, reader.readAndClose(preRevImg))
                    count++

                    // 4. Flip direction to (endHover, endActive) at exact `tInt`
                    hoverState.value = row.endHover
                    activeState.value = row.endActive
                    tickMs(tInt) // cancel prior LaunchedEffect & launch new one
                    val rev0Img = renderMs(tInt) // anchor new track at tInt (k_new = 0)
                    writeFrame(out, row.baseSceneIdx + 1, reader.readAndClose(rev0Img))
                    count++

                    // 5. Sample new trajectory at k_new = 1/8 .. 8/8 (1.0)
                    for (j in 1..8) {
                        val img = renderMs(tInt + dur * (j.toDouble() / 8.0))
                        writeFrame(out, row.baseSceneIdx + 1 + j, reader.readAndClose(img))
                        count++
                    }

                    // 6. Fresh static composition at target pose (endHover, endActive)
                    hoverState.value = row.endHover
                    activeState.value = row.endActive
                    runKeyState.value++
                    clockBaseMs += 10_000.0
                    val staticTargetImg = renderMs(clockBaseMs)
                    writeFrame(out, row.baseSceneIdx + 10, reader.readAndClose(staticTargetImg))
                    count++
                }
            } finally {
                reader.close()
                scene.close()
            }
        }
        return count
    }

    private fun parseHexColor(hex: String): Color {
        val clean = hex.trim().removePrefix("#")
        val argb = when (clean.length) {
            6 -> 0xFF000000L or clean.toLong(16)
            8 -> clean.toLong(16)
            else -> throw IllegalArgumentException("Invalid color hex: '$hex'")
        }
        return Color(argb)
    }

    private fun parseVariant(raw: String): KubaiVariant? = when (raw.trim().lowercase()) {
        "", "null", "default" -> null
        "color" -> KubaiVariant.COLOR
        "soft" -> KubaiVariant.SOFT
        else -> throw IllegalArgumentException("Unknown layered variant: '$raw'")
    }

    private fun parseBadgeColor(raw: String): KubaiBadgeColor = when (val trimmed = raw.trim()) {
        "", "null", "default" -> KubaiBadgeColor.Default
        "semantic" -> KubaiBadgeColor.Semantic
        else -> KubaiBadgeColor.Custom(parseHexColor(trimmed))
    }
}
