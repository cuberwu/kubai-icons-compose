package io.github.cuberwu.kubai.icons.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.sun.jna.Platform
import com.sun.jna.ptr.IntByReference
import com.sun.jna.win32.StdCallLibrary
import java.awt.Toolkit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn

private interface User32 : StdCallLibrary {
    fun SystemParametersInfoW(action: Int, uiParam: Int, value: IntByReference, flags: Int): Int
}

private val user32 by lazy { Native.load("user32", User32::class.java) }
private const val SPI_GETCLIENTAREAANIMATION = 0x1042

private object MacMotionPreference {
    // Loading AppKit registers NSWorkspace with the Objective-C runtime.
    private val appKit = NativeLibrary.getInstance("AppKit")
    private val objc = NativeLibrary.getInstance("objc")
    private val message = objc.getFunction("objc_msgSend")
    private fun selector(name: String) = objc.getFunction("sel_registerName").invokePointer(arrayOf(name))
    private val workspaceClass = objc.getFunction("objc_getClass").invokePointer(arrayOf("NSWorkspace"))
    private val workspace = message.invokePointer(arrayOf(workspaceClass, selector("sharedWorkspace")))
    private val reduceMotion = selector("accessibilityDisplayShouldReduceMotion")

    fun read(): Boolean {
        val enabled = message.invoke(Byte::class.javaPrimitiveType, arrayOf(workspace, reduceMotion)) as Byte
        return enabled.toInt() != 0
    }
}

internal fun readDesktopReducedMotion(): Boolean = try {
    when {
        Platform.isWindows() -> {
            val animations = IntByReference()
            user32.SystemParametersInfoW(SPI_GETCLIENTAREAANIMATION, 0, animations, 0) != 0 && animations.value == 0
        }
        Platform.isMac() -> MacMotionPreference.read()
        Platform.isLinux() -> {
            val enabled = Toolkit.getDefaultToolkit().getDesktopProperty("gnome.Gtk/EnableAnimations")
            enabled == 0 || enabled == false
        }
        else -> false
    }
} catch (_: LinkageError) {
    false
}

// Share one preference reader across all icons and stop polling when the last icon leaves.
private val reducedMotion by lazy {
    flow {
        while (true) {
            emit(readDesktopReducedMotion())
            delay(1_000)
        }
    }.stateIn(CoroutineScope(Dispatchers.Default), SharingStarted.WhileSubscribed(), readDesktopReducedMotion())
}

@Composable
actual fun isSystemReducedMotionEnabled(): Boolean = reducedMotion.collectAsState().value
