/*
 * Copyright (C) 2026 The GPSTest contributors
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
package com.android.gpstest.library.util

/** The colors the app is drawn in, as chosen in Settings (see [of]) */
enum class ColorTheme {
    LIGHT,

    /** Light text on dark gray */
    DARK,

    /** Light text on pure black, which switches the pixels of an OLED screen off */
    BLACK,

    /** [BLACK] with everything in shades of red, which keeps the eyes adapted to the dark */
    NIGHT;

    val isDark: Boolean get() = this != LIGHT

    /** Whether backgrounds and cards are pure black */
    val isBlack: Boolean get() = this == BLACK || this == NIGHT

    companion object {
        // The values of the setting, also in the array "theme_values"
        const val VALUE_LIGHT = "light"
        const val VALUE_DARK = "dark"
        const val VALUE_BLACK = "black"
        const val VALUE_NIGHT = "night"
        const val VALUE_SYSTEM_DARK = "system_dark"
        const val VALUE_SYSTEM_BLACK = "system_black"

        /**
         * The theme for the [value] of the setting. Two of them follow the phone: light, or dark or
         * black while the phone's own dark theme is on ([systemDark]).
         */
        fun of(value: String?, systemDark: Boolean): ColorTheme = when (value) {
            VALUE_DARK -> DARK
            VALUE_BLACK -> BLACK
            VALUE_NIGHT -> NIGHT
            VALUE_SYSTEM_DARK -> if (systemDark) DARK else LIGHT
            VALUE_SYSTEM_BLACK -> if (systemDark) BLACK else LIGHT
            else -> LIGHT
        }
    }
}
