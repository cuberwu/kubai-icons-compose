package io.github.cuberwu.kubai.icons.sample

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import org.jetbrains.skia.EncodedImageFormat
import kotlin.test.Test
import kotlin.test.assertTrue

class SampleAppDesktopTest {
    @Test
    fun sampleAppRendersCleanlyOnDesktop() {
        val scene = ImageComposeScene(width = 760, height = 840, density = Density(1f)) {
            SampleApp()
        }
        try {
            val image = scene.render(nanoTime = 0L)
            try {
                val png = image.encodeToData(EncodedImageFormat.PNG)?.bytes
                assertTrue(png != null && png.size > 1000, "Expected non-empty rendered PNG of SampleApp")
            } finally {
                image.close()
            }
        } finally {
            scene.close()
        }
    }
}
