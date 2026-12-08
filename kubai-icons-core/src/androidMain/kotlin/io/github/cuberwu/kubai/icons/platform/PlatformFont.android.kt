package io.github.cuberwu.kubai.icons.platform

import androidx.compose.ui.text.font.FontFamily

actual fun platformUiSansFontFamily(): FontFamily = FontFamily.SansSerif

internal actual fun platformTextOutline(
    text: String,
    fontWeight: Int,
): PlatformTextOutline? = null
