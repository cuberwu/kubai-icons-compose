package io.github.cuberwu.kubai.icons.parity

import androidx.compose.runtime.CompositionLocalProvider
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
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import java.net.URLClassLoader
import kotlin.system.exitProcess

/**
 * Generic Compose Desktop offscreen PNG renderer for parity checks (A8, A22, R14).
 *
 * Dynamically loads generated top-level icon properties from a supplied classpath
 * so `kubai-icons-core` remains completely independent of concrete icon names and
 * data packages stay free of any aggregating collection or lookup map.
 *
 * Request format (UTF-8 TSV, one scene per line):
 *   outFileName \t ktClassName \t getterName \t sizePx \t colorHex \t variant \t strokeWidth \t badgeColor \t hover \t active
 */
object DesktopParityRenderer {
    @JvmStatic
    fun main(args: Array<String>) {
        val requestPath = System.getProperty("kubai.parity.request")
            ?: error("Missing -Dkubai.parity.request")
        val outDirPath = System.getProperty("kubai.parity.outDir")
            ?: error("Missing -Dkubai.parity.outDir")
        val iconClasspath = System.getProperty("kubai.parity.iconClasspath")
            ?: error("Missing -Dkubai.parity.iconClasspath")

        val requestFile = File(requestPath)
        val outDir = File(outDirPath).apply { mkdirs() }
        val urls = iconClasspath
            .split(File.pathSeparator)
            .filter { it.isNotBlank() }
            .map { File(it).toURI().toURL() }
            .toTypedArray()

        val loader = URLClassLoader(urls, KubaiIconData::class.java.classLoader)
        val lines = requestFile.readLines(Charsets.UTF_8)
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }

        var count = 0
        try {
            for (line in lines) {
                val cols = line.split('\t')
                require(cols.size >= 10) { "Malformed parity request line: $line" }
                val outFileName = cols[0]
                val ktClassName = cols[1]
                val getterName = cols[2]
                val sizePx = cols[3].toInt()
                val color = parseHexColor(cols[4])
                val variant = parseVariant(cols[5])
                val strokeWidth = cols[6].toFloatOrNull() ?: 2f
                val badgeColor = parseBadgeColor(cols[7])
                val hover = cols[8].toBooleanStrictOrNull() ?: false
                val active = cols[9].toBooleanStrictOrNull() ?: false

                val clazz = loader.loadClass(ktClassName)
                val getter = clazz.getMethod(getterName)
                val icon = getter.invoke(null) as KubaiIconData

                val pngBytes = renderIconToPng(
                    icon = icon,
                    sizePx = sizePx,
                    color = color,
                    variant = variant,
                    strokeWidth = strokeWidth,
                    badgeColor = badgeColor,
                    hover = hover,
                    active = active,
                )
                val outFile = File(outDir, outFileName)
                outFile.parentFile?.mkdirs()
                outFile.writeBytes(pngBytes)
                count++
            }
        } catch (t: Throwable) {
            t.printStackTrace()
            exitProcess(1)
        } finally {
            loader.close()
        }
        println("Rendered $count parity PNGs to ${outDir.absolutePath}")
    }

    @OptIn(InternalComposeUiApi::class)
    fun renderIconToPng(
        icon: KubaiIconData,
        sizePx: Int = 96,
        color: Color = Color(0xFF5393FF),
        variant: KubaiVariant? = null,
        strokeWidth: Float = 2f,
        badgeColor: KubaiBadgeColor = KubaiBadgeColor.Default,
        hover: Boolean = false,
        active: Boolean = false,
        background: Color? = null,
        darkTheme: Boolean = false,
    ): ByteArray {
        val scene = ImageComposeScene(
            width = sizePx,
            height = sizePx,
            density = Density(1f),
        ) {
            CompositionLocalProvider(
                LocalSystemTheme provides if (darkTheme) SystemTheme.Dark else SystemTheme.Light,
            ) {
                KubaiIcon(
                    icon = icon,
                    size = sizePx.dp,
                    color = color,
                    variant = variant,
                    strokeWidth = strokeWidth,
                    background = background,
                    badgeColor = badgeColor,
                    hover = hover,
                    active = active,
                )
            }
        }
        return try {
            val image = scene.render(nanoTime = 0L)
            val data = image.encodeToData(EncodedImageFormat.PNG)
                ?: error("Failed to encode Skia Image to PNG for icon '${icon.name}'")
            data.bytes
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
