package io.github.cuberwu.kubai.icons.parity

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.cuberwu.kubai.icons.DuotoneBody
import io.github.cuberwu.kubai.icons.KubaiBadgeColor
import io.github.cuberwu.kubai.icons.KubaiIcon
import io.github.cuberwu.kubai.icons.KubaiIconData
import io.github.cuberwu.kubai.icons.motion.DUOTONE_BACK_MS
import io.github.cuberwu.kubai.icons.motion.duotoneDurationMs
import io.github.cuberwu.kubai.icons.platform.LocalReducedMotionOverride
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import java.net.URLClassLoader
import kotlin.math.roundToLong
import kotlin.system.exitProcess

/**
 * Compose Desktop batch renderer for full 802-icon duotone motion parity verification (R10, R14, A9).
 *
 * Drives the real `KubaiIcon` composable inside `ImageComposeScene` across:
 *   - Timeline 1 (forward -> hold -> return):
 *       `fwd-25`, `fwd-50`, `fwd-75`, `hold-100`, `ret-25`, `ret-50`, `ret-75`, `ret-100`
 *   - Timeline 2 (mid-flight forward->return reversal at 50% of forward duration):
 *       `rev-0`, `rev-30`, `rev-60`, `rev-100`
 *
 * Also writes `durations.tsv` (`iconName \t kotlinDurationMs`) so the parity harness verifies
 * `duotoneDurationMs(body) == upstream duoDuration(def)` for every single duotone icon.
 *
 * Request format (UTF-8 TSV, one icon per line):
 *   iconName \t ktClassName \t getterName \t sizePx \t colorHex \t badgeColor
 */
object DuotoneMotionParity {
    private data class RequestRow(
        val iconName: String,
        val ktClassName: String,
        val getterName: String,
        val sizePx: Int,
        val color: Color,
        val badgeColor: KubaiBadgeColor,
    )

    @JvmStatic
    fun main(args: Array<String>) {
        val requestPath = System.getProperty("kubai.parity.request")
            ?: error("Missing -Dkubai.parity.request")
        val outDirPath = System.getProperty("kubai.parity.outDir")
            ?: error("Missing -Dkubai.parity.outDir")
        val iconClasspath = System.getProperty("kubai.parity.iconClasspath")
            ?: error("Missing -Dkubai.parity.iconClasspath")
        val durationsOutPath = System.getProperty("kubai.parity.durationsOut")

        val requestFile = File(requestPath)
        val outDir = File(outDirPath).apply { mkdirs() }
        val urls = iconClasspath
            .split(File.pathSeparator)
            .filter { it.isNotBlank() }
            .map { File(it).toURI().toURL() }
            .toTypedArray()

        val rows = requestFile.readLines(Charsets.UTF_8)
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .map { line ->
                val cols = line.split('\t')
                require(cols.size >= 6) { "Malformed duotone motion request line: $line" }
                RequestRow(
                    iconName = cols[0],
                    ktClassName = cols[1],
                    getterName = cols[2],
                    sizePx = cols[3].toInt(),
                    color = parseHexColor(cols[4]),
                    badgeColor = parseBadgeColor(cols[5]),
                )
            }

        if (rows.isEmpty()) {
            println("Rendered 0 duotone motion PNGs")
            return
        }

        val loader = URLClassLoader(urls, KubaiIconData::class.java.classLoader)
        val durationLines = ArrayList<String>(rows.size)
        var pngCount = 0

        try {
            val loadedIcons = rows.map { row ->
                val clazz = loader.loadClass(row.ktClassName)
                val getter = clazz.getMethod(row.getterName)
                val icon = getter.invoke(null) as KubaiIconData
                require(icon.body is DuotoneBody) { "Expected DuotoneBody for '${row.iconName}'" }
                row to icon
            }

            // Group by sizePx so we can reuse one ImageComposeScene per distinct render size.
            val bySize = loadedIcons.groupBy { it.first.sizePx }
            for ((sizePx, entries) in bySize) {
                val firstEntry = entries.first()
                val iconState = mutableStateOf(firstEntry.second)
                val colorState = mutableStateOf(firstEntry.first.color)
                val badgeColorState = mutableStateOf(firstEntry.first.badgeColor)
                val hoverState = mutableStateOf(false)
                val runKeyState = mutableStateOf(0)

                val scene = ImageComposeScene(
                    width = sizePx,
                    height = sizePx,
                    density = Density(1f),
                ) {
                    CompositionLocalProvider(LocalReducedMotionOverride provides false) {
                        key(runKeyState.value) {
                            KubaiIcon(
                                icon = iconState.value,
                                size = sizePx.dp,
                                color = colorState.value,
                                badgeColor = badgeColorState.value,
                                hover = hoverState.value,
                            )
                        }
                    }
                }

                try {
                    var clockBaseMs = 0.0
                    val backMs = DUOTONE_BACK_MS.toDouble()

                    fun renderMs(ms: Double) = scene.render(nanoTime = (ms * 1_000_000.0).roundToLong())

                    fun saveScenePng(iconName: String, sceneName: String, ms: Double) {
                        val image = renderMs(ms)
                        val data = image.encodeToData(EncodedImageFormat.PNG)
                            ?: error("Failed to encode PNG for '$iconName' ($sceneName)")
                        val outFile = File(outDir, "${iconName}__${sceneName}.png")
                        outFile.writeBytes(data.bytes)
                        pngCount++
                    }

                    for ((row, icon) in entries) {
                        val durMs = duotoneDurationMs(icon)
                        durationLines.add("${row.iconName}\t$durMs")
                        val dur = durMs.toDouble()

                        iconState.value = icon
                        colorState.value = row.color
                        badgeColorState.value = row.badgeColor

                        // --- Timeline 1: Forward -> Hold -> Return ---
                        hoverState.value = false
                        runKeyState.value++
                        clockBaseMs += 10_000.0
                        val t0 = clockBaseMs
                        renderMs(t0) // compose rest pose

                        hoverState.value = true
                        renderMs(t0) // recompose & launch forward effect
                        renderMs(t0) // anchor t0 on first frame

                        saveScenePng(row.iconName, "fwd-25", t0 + dur * 0.25)
                        saveScenePng(row.iconName, "fwd-50", t0 + dur * 0.50)
                        saveScenePng(row.iconName, "fwd-75", t0 + dur * 0.75)
                        saveScenePng(row.iconName, "hold-100", t0 + dur * 1.00)

                        val tRet0 = t0 + dur + 1000.0
                        hoverState.value = false
                        renderMs(tRet0) // recompose & launch return effect
                        renderMs(tRet0) // anchor return t0 on first frame

                        saveScenePng(row.iconName, "ret-25", tRet0 + backMs * 0.25)
                        saveScenePng(row.iconName, "ret-50", tRet0 + backMs * 0.50)
                        saveScenePng(row.iconName, "ret-75", tRet0 + backMs * 0.75)
                        saveScenePng(row.iconName, "ret-100", tRet0 + backMs * 1.00)

                        // --- Timeline 2: Mid-flight reversal (forward 50% -> return) ---
                        hoverState.value = false
                        runKeyState.value++
                        clockBaseMs += 10_000.0
                        val tRevStart = clockBaseMs
                        renderMs(tRevStart) // compose rest pose

                        hoverState.value = true
                        renderMs(tRevStart) // launch forward effect
                        renderMs(tRevStart) // anchor forward t0

                        val tInterrupt = tRevStart + dur * 0.50
                        renderMs(tInterrupt) // advance forward to exact 50% pose

                        hoverState.value = false
                        renderMs(tInterrupt) // recompose, cancel forward, launch return at exact tInterrupt
                        saveScenePng(row.iconName, "rev-0", tInterrupt) // anchor return t0 = tInterrupt (0% return)
                        saveScenePng(row.iconName, "rev-30", tInterrupt + backMs * 0.30)
                        saveScenePng(row.iconName, "rev-60", tInterrupt + backMs * 0.60)
                        saveScenePng(row.iconName, "rev-100", tInterrupt + backMs * 1.00)
                    }
                } finally {
                    scene.close()
                }
            }

            if (durationsOutPath != null) {
                val durFile = File(durationsOutPath)
                durFile.parentFile?.mkdirs()
                durFile.writeText(durationLines.joinToString("\n") + "\n", Charsets.UTF_8)
            }
        } catch (t: Throwable) {
            t.printStackTrace()
            exitProcess(1)
        } finally {
            loader.close()
        }

        println("Rendered $pngCount duotone motion parity PNGs (${rows.size} icons) to ${outDir.absolutePath}")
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

    private fun parseBadgeColor(raw: String): KubaiBadgeColor = when (val trimmed = raw.trim()) {
        "", "null", "default" -> KubaiBadgeColor.Default
        "semantic" -> KubaiBadgeColor.Semantic
        else -> KubaiBadgeColor.Custom(parseHexColor(trimmed))
    }
}
