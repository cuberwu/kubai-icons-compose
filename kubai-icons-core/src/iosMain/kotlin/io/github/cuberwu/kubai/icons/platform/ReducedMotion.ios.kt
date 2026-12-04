package io.github.cuberwu.kubai.icons.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.UIKit.UIAccessibilityIsReduceMotionEnabled
import platform.UIKit.UIAccessibilityReduceMotionStatusDidChangeNotification

@Composable
actual fun isSystemReducedMotionEnabled(): Boolean =
    produceState(UIAccessibilityIsReduceMotionEnabled()) {
        val center = NSNotificationCenter.defaultCenter
        val observer = center.addObserverForName(
            UIAccessibilityReduceMotionStatusDidChangeNotification,
            null,
            NSOperationQueue.mainQueue,
        ) { value = UIAccessibilityIsReduceMotionEnabled() }
        value = UIAccessibilityIsReduceMotionEnabled()
        awaitDispose { center.removeObserver(observer) }
    }.value
