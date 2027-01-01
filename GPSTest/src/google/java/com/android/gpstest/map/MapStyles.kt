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
package com.android.gpstest.map

import androidx.annotation.RawRes
import com.android.gpstest.R
import com.android.gpstest.library.util.ColorTheme

/**
 * The style of Google Maps for each theme. A map draws on a surface of its own, which the red filter
 * of the night theme (NightFilter) doesn't cover, so night has a style in shades of red.
 *
 * The styles only apply to the street map, not to the satellite map.
 */
object MapStyles {

    /** The JSON style, or null for the light map, which has none */
    @RawRes
    fun of(theme: ColorTheme): Int? = when (theme) {
        ColorTheme.LIGHT -> null
        ColorTheme.DARK -> R.raw.dark_theme
        ColorTheme.BLACK -> R.raw.black_theme
        ColorTheme.NIGHT -> R.raw.night_theme
    }
}
