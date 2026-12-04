package io.github.cuberwu.kubai.icons.sample

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.delay

fun main() = application {
    val autoCloseMs = (System.getProperty("kubai.sample.autoCloseMs")
        ?: System.getenv("KUBAI_SAMPLE_AUTO_CLOSE_MS"))?.toLongOrNull()
    Window(
        onCloseRequest = ::exitApplication,
        title = "Kubai Icons Compose Sample",
        state = rememberWindowState(width = 760.dp, height = 840.dp),
    ) {
        if (autoCloseMs != null && autoCloseMs > 0L) {
            LaunchedEffect(autoCloseMs) {
                delay(autoCloseMs)
                exitApplication()
            }
        }
        SampleApp()
    }
}
