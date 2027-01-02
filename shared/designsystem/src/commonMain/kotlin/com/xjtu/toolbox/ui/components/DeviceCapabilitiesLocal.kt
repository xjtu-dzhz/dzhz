package com.xjtu.toolbox.ui.components

import androidx.compose.runtime.staticCompositionLocalOf
import com.xjtu.toolbox.platform.DeviceCapabilities

/**
 * Provides runtime [DeviceCapabilities] from each platform shell root.
 *
 * Defaults to [DeviceCapabilities.Default] so isolated tests and previews without a shell root
 * still compose safely.
 */
val LocalDeviceCapabilities = staticCompositionLocalOf { DeviceCapabilities.Default }
