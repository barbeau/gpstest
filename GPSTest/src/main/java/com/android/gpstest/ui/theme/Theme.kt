/*
 * Copyright (C) 2021 Sean J. Barbeau (sjbarbeau@gmail.com)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.android.gpstest.ui.theme

import androidx.compose.material.LocalElevationOverlay
import androidx.compose.material.MaterialTheme
import androidx.compose.material.darkColors
import androidx.compose.material.lightColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import com.android.gpstest.library.util.ColorTheme
import com.android.gpstest.util.ThemeUtils

// TODO - For more theme colors and dark mode see:
// * https://material.io/design/color/the-color-system.html#tools-for-picking-colors
// * https://material.io/resources/color/#!/?view.left=0&view.right=1&primary.color=3f50b5&primary.text.color=ffffff
// * https://material.io/blog/android-material-theme-color
// * https://material.io/blog/android-dark-theme-tutorial
// * https://material.io/blog/material-theme-builder
// Issue #277

private val Purple500 = Color(0xFF3F51B5)
private val Purple700 = Color(0xFF303F9F)

private val lightColors = lightColors(
    primary = Purple500,
    primaryVariant = Purple700
)

private val darkColors = darkColors(
    primary = Purple500,
    primaryVariant = Purple700
)

/** Pure black, for OLED screens; the primary color is lighter, to be readable on it */
private val blackColors = darkColors(
    primary = Color(0xFF9FA8DA),
    primaryVariant = Purple700,
    background = Color.Black,
    surface = Color.Black
)

/**
 * Read once per screen, not with every recomposition: another choice in Settings creates the
 * activity again. The configuration says whether the phone's own dark theme is on.
 */
@Composable
private fun rememberColorTheme(): ColorTheme =
    remember(LocalConfiguration.current) { ThemeUtils.current() }

/** The theme chosen in Settings. The red of the night theme comes from NightFilter */
@Composable
fun AppTheme(
    theme: ColorTheme = rememberColorTheme(),
    content: @Composable () -> Unit,
) {
    val colors = when {
        theme.isBlack -> blackColors
        theme.isDark -> darkColors
        else -> lightColors
    }
    // In a dark theme, Material draws raised surfaces lighter. Black stays black
    val overlay = if (theme.isBlack) null else LocalElevationOverlay.current
    MaterialTheme(colors = colors) {
        CompositionLocalProvider(LocalElevationOverlay provides overlay, content = content)
    }
}
