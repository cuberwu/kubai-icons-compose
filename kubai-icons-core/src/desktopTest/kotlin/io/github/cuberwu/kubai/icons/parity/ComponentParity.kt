package io.github.cuberwu.kubai.icons.parity

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.LocalSystemTheme
import androidx.compose.ui.SystemTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.cuberwu.kubai.icons.KubaiBadgeColor
import io.github.cuberwu.kubai.icons.KubaiIcon
import io.github.cuberwu.kubai.icons.KubaiIconData
import io.github.cuberwu.kubai.icons.KubaiVariant
import io.github.cuberwu.kubai.icons.motion.LAYERED_DURATION_MS
import io.github.cuberwu.kubai.icons.platform.LocalReducedMotionOverride
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import java.net.URLClassLoader
import kotlin.math.roundToLong
import kotlin.system.exitProcess

/**
 * Compose Desktop offscreen parity renderer for Component acceptance suites (A18 & A26):
 * - `static`: renders any icon across layered / duotone / line with arbitrary
 *   `(size, color, variant, strokeWidth, badgeColor, hover, active)`.
 * - `tapTransition`: drives a live [KubaiIcon] for a `tap = true` icon (e.g. `bookmark`)
 *   through an arbitrary `(fromHover, fromActive) -> (toHover, toActive)` transition
 *   and captures frames at `k = 0/steps .. steps/steps` using a deterministic virtual clock.
 */
object ComponentParity {
    @JvmStatic
    fun main(args: Array<String>) {
        val requestPath = System.getProperty("kubai.parity.request")
            ?: error("Missing -Dkubai.parity.request")
        val outDirPath = System.getProperty("kubai.parity.outDir")
            ?: error("Missing -Dkubai.parity.outDir")
        val iconClasspath = System.getProperty("kubai.parity.iconClasspath")
            ?: error("Missing -Dkubai.parity.iconClasspath")

        val outDir = File(outDirPath).apply { mkdirs() }
        val urls = iconClasspath
            .split(File.pathSeparator)
            .filter { it.isNotBlank() }
            .map { File(it).toURI().toURL() }
            .toTypedArray()

        val lines = File(requestPath).readLines(Charsets.UTF_8)
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }

        val loader = URLClassLoader(urls, KubaiIconData::class.java.classLoader)
        val iconCache = HashMap<String, KubaiIconData>()
        var rendered = 0

        fun loadIcon(ktClass: String, getter: String): KubaiIconData =
            iconCache.getOrPut("$ktClass#$getter") {
                val clazz = loader.loadClass(ktClass)
                clazz.getMethod(getter).invoke(null) as KubaiIconData
            }

        try {
            for (line in lines) {
                val c = line.split('\t')
                when (c[0]) {
                    "static" -> {
                        // static \t outFile \t ktClass \t getter \t size \t color \t variant \t strokeWidth \t badgeColor \t hover \t active [\t background \t theme]
                        require(c.size >= 11) { "Malformed static line: $line" }
                        val outFile = c[1]
                        val icon = loadIcon(c[2], c[3])
                        val sizePx = c[4].toInt()
                        val color = parseHexColor(c[5])
                        val variant = parseVariant(c[6])
                        val strokeWidth = c[7].toFloatOrNull() ?: 2f
                        val badgeColor = parseBadgeColor(c[8])
                        val hover = c[9].toBooleanStrict()
                        val active = c[10].toBooleanStrict()
                        val background = c.getOrNull(11)?.takeIf { it.isNotBlank() && it != "null" }?.let { parseHexColor(it) }
                        val darkTheme = c.getOrNull(12)?.equals("dark", ignoreCase = true) == true

                        val png = DesktopParityRenderer.renderIconToPng(
                            icon = icon,
                            sizePx = sizePx,
                            color = color,
                            variant = variant,
                            strokeWidth = strokeWidth,
                            badgeColor = badgeColor,
                            hover = hover,
                            active = active,
                            background = background,
                            darkTheme = darkTheme,
                        )
                        val target = File(outDir, outFile)
                        target.parentFile?.mkdirs()
                        target.writeBytes(png)
                        rendered++
                    }

                    "progress" -> {
                        // progress \t outFile \t ktClass \t getter \t size \t color \t variant \t strokeWidth \t badgeColor \t progress \t active [\t background \t theme]
                        require(c.size >= 11) { "Malformed progress line: $line" }
                        val outFile = c[1]
                        val icon = loadIcon(c[2], c[3])
                        val sizePx = c[4].toInt()
                        val color = parseHexColor(c[5])
                        val variant = parseVariant(c[6])
                        val strokeWidth = c[7].toFloatOrNull() ?: 2f
                        val badgeColor = parseBadgeColor(c[8])
                        val progressVal = c[9].toFloat()
                        val active = c[10].toBooleanStrict()
                        val background = c.getOrNull(11)?.takeIf { it.isNotBlank() && it != "null" }?.let { parseHexColor(it) }
                        val darkTheme = c.getOrNull(12)?.equals("dark", ignoreCase = true) == true

                        val png = renderProgressToPng(
                            icon = icon,
                            sizePx = sizePx,
                            color = color,
                            variant = variant,
                            strokeWidth = strokeWidth,
                            background = background,
                            badgeColor = badgeColor,
                            progress = progressVal,
                            active = active,
                            darkTheme = darkTheme,
                        )
                        val target = File(outDir, outFile)
                        target.parentFile?.mkdirs()
                        target.writeBytes(png)
                        rendered++
                    }

                    "transition" -> {
                        // transition \t outPrefix \t ktClass \t getter \t size \t color \t variant \t badgeColor \t fromHover \t fromActive \t toHover \t toActive \t steps
                        require(c.size >= 13) { "Malformed transition line: $line" }
                        val outPrefix = c[1]
                        val icon = loadIcon(c[2], c[3])
                        val sizePx = c[4].toInt()
                        val color = parseHexColor(c[5])
                        val variant = parseVariant(c[6])
                        val badgeColor = parseBadgeColor(c[7])
                        val fromHover = c[8].toBooleanStrict()
                        val fromActive = c[9].toBooleanStrict()
                        val toHover = c[10].toBooleanStrict()
                        val toActive = c[11].toBooleanStrict()
                        val steps = c[12].toInt()

                        val hoverState = mutableStateOf(fromHover)
                        val activeState = mutableStateOf(fromActive)
                        val runKey = mutableStateOf(0)

                        val scene = ImageComposeScene(width = sizePx, height = sizePx, density = Density(1f)) {
                            CompositionLocalProvider(LocalReducedMotionOverride provides false) {
                                key(runKey.value) {
                                    KubaiIcon(
                                        icon = icon,
                                        size = sizePx.dp,
                                        color = color,
                                        variant = variant,
                                        badgeColor = badgeColor,
                                        hover = hoverState.value,
                                        active = activeState.value,
                                    )
                                }
                            }
                        }
                        try {
                            fun renderPng(ms: Double): ByteArray {
                                val img = scene.render(nanoTime = (ms * 1_000_000.0).roundToLong())
                                return try {
                                    (img.encodeToData(EncodedImageFormat.PNG) ?: error("PNG encode failed")).bytes
                                } finally {
                                    img.close()
                                }
                            }

                            val t0 = 1000.0
                            renderPng(t0) // compose initial settled pose (fromHover, fromActive)

                            hoverState.value = toHover
                            activeState.value = toActive
                            renderPng(t0) // launch transition LaunchedEffect
                            val dur = LAYERED_DURATION_MS.toDouble()
                            for (s in 0..steps) {
                                val ms = t0 + (s.toDouble() / steps.toDouble()) * dur
                                val png = renderPng(ms)
                                val target = File(outDir, "${outPrefix}__k${s}.png")
                                target.parentFile?.mkdirs()
                                target.writeBytes(png)
                                rendered++
                            }
                        } finally {
                            scene.close()
                        }
                    }

                    else -> error("Unknown ComponentParity directive '${c[0]}'")
                }
            }
        } catch (t: Throwable) {
            t.printStackTrace()
            exitProcess(1)
        } finally {
            loader.close()
        }

        println("ComponentParity: rendered $rendered PNGs to ${outDir.absolutePath}")
    }

    @OptIn(InternalComposeUiApi::class)
    private fun renderProgressToPng(
        icon: KubaiIconData,
        sizePx: Int,
        color: Color,
        variant: KubaiVariant?,
        strokeWidth: Float,
        background: Color?,
        badgeColor: KubaiBadgeColor,
        progress: Float,
        active: Boolean,
        darkTheme: Boolean,
    ): ByteArray {
        val scene = ImageComposeScene(
            width = sizePx,
            height = sizePx,
            density = Density(1f),
        ) {
            CompositionLocalProvider(
                LocalSystemTheme provides if (darkTheme) SystemTheme.Dark else SystemTheme.Light,
                LocalReducedMotionOverride provides true,
            ) {
                KubaiIcon(
                    icon = icon,
                    progress = progress,
                    size = sizePx.dp,
                    color = color,
                    variant = variant,
                    strokeWidth = strokeWidth,
                    background = background,
                    badgeColor = badgeColor,
                    active = active,
                )
            }
        }
        return try {
            val image = scene.render(nanoTime = 0L)
            try {
                (image.encodeToData(EncodedImageFormat.PNG)
                    ?: error("Failed to encode Skia Image to PNG for icon '${icon.name}'")).bytes
            } finally {
                image.close()
            }
        } finally {
            scene.close()
        }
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
        "outline" -> KubaiVariant.OUTLINE
        "line-duo", "line_duo" -> KubaiVariant.LINE_DUO
        "fill" -> KubaiVariant.FILL
        "solid-tint", "solid_tint" -> KubaiVariant.SOLID_TINT
        else -> throw IllegalArgumentException("Unknown variant: '$raw'")
    }

    private fun parseBadgeColor(raw: String): KubaiBadgeColor = when (val trimmed = raw.trim()) {
        "", "null", "default" -> KubaiBadgeColor.Default
        "semantic" -> KubaiBadgeColor.Semantic
        else -> KubaiBadgeColor.Custom(parseHexColor(trimmed))
    }
}
