package com.example.projectcapstone

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density

private const val REFERENCE_WIDTH_DP = 411f
private const val MIN_SCALE = 0.75f
private const val MAX_SCALE = 1.5f

/**
 * Scales every dp/sp in the content relative to the device's smallest screen width,
 * so layouts designed for a ~411dp phone keep the same proportions on other devices.
 */
@Composable
fun ResponsiveScale(content: @Composable () -> Unit) {
    val configuration = LocalConfiguration.current
    val base = LocalDensity.current
    val scale = (configuration.smallestScreenWidthDp / REFERENCE_WIDTH_DP)
        .coerceIn(MIN_SCALE, MAX_SCALE)
    val scaled = remember(base.density, base.fontScale, scale) {
        Density(density = base.density * scale, fontScale = base.fontScale)
    }
    CompositionLocalProvider(LocalDensity provides scaled) { content() }
}
