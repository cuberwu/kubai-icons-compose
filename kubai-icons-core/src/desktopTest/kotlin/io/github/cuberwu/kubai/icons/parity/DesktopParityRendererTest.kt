package io.github.cuberwu.kubai.icons.parity

import androidx.compose.ui.graphics.Color
import io.github.cuberwu.kubai.icons.DuotoneBody
import io.github.cuberwu.kubai.icons.DuotoneLayer
import io.github.cuberwu.kubai.icons.DuotoneTone
import io.github.cuberwu.kubai.icons.KubaiIconData
import io.github.cuberwu.kubai.icons.KubaiIconStyle
import io.github.cuberwu.kubai.icons.KubaiViewBox
import kotlin.test.Test
import kotlin.test.assertTrue

class DesktopParityRendererTest {
    @Test
    fun rendersSyntheticDuotoneIconToValidPng() {
        val synthetic = KubaiIconData(
            name = "synthetic-test",
            style = KubaiIconStyle.DUOTONE,
            viewBox = KubaiViewBox.DUOTONE,
            body = DuotoneBody(
                key = "circle",
                layers = listOf(
                    DuotoneLayer(
                        n = "0",
                        d = "M2 8A6 6 0 1 1 14 8A6 6 0 1 1 2 8Z",
                        tone = DuotoneTone.LIGHT,
                        part = "#0",
                    ),
                    DuotoneLayer(
                        n = "1",
                        d = "M6 8H10",
                        sw = 1.5f,
                        part = "#1",
                    ),
                ),
            ),
        )
        val png = DesktopParityRenderer.renderIconToPng(
            icon = synthetic,
            sizePx = 96,
            color = Color(0xFF5393FF),
        )
        assertTrue(png.size > 100, "Expected non-empty PNG, got ${png.size} bytes")
        // Verify PNG magic signature: 89 50 4E 47 0D 0A 1A 0A
        assertTrue(
            png[0] == 0x89.toByte() && png[1] == 0x50.toByte() && png[2] == 0x4E.toByte() && png[3] == 0x47.toByte(),
            "Output does not start with PNG signature",
        )
    }
}
