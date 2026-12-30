/*
 * Copyright (C) 2026 Sean J. Barbeau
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

import com.android.gpstest.library.util.ColorTheme

/**
 * Turns the light street map of OpenStreetMap into a dark one, as there are no dark tiles for it:
 * light becomes dark and dark becomes light, but the hue stays, so water is still blue and parks are
 * still green. Not for the satellite map, where inverted colors look like a photo negative.
 */
object MapTint {

    /**
     * Rotates the hue by 180 degrees and keeps the brightness (the usual matrix, as in SVG and CSS
     * filters). Inverting a color turns its hue around too, so both together keep the hue. The rows
     * are what red, green and blue get from red, green and blue.
     */
    private val HUE_180 = arrayOf(
        floatArrayOf(-0.574f, 1.430f, 0.144f),
        floatArrayOf(0.426f, 0.430f, 0.144f),
        floatArrayOf(0.426f, 1.430f, -0.856f)
    )

    /**
     * The values for an android.graphics.ColorMatrix (4 rows of 5), or null for the light map.
     * - Dark: a little less contrast, so the land gets the gray of the app's cards
     * - Black and night: a little darker, so the land gets black, as the rest of the app
     */
    fun matrix(theme: ColorTheme): FloatArray? = when (theme) {
        ColorTheme.LIGHT -> null
        ColorTheme.DARK -> darkMap(contrast = 0.85f, brightness = 18f)
        ColorTheme.BLACK, ColorTheme.NIGHT -> darkMap(contrast = 1f, brightness = -22f)
    }

    private fun darkMap(contrast: Float, brightness: Float) = FloatArray(20).also { matrix ->
        HUE_180.forEachIndexed { row, values ->
            // Inverted: 255 minus the value. Each row of HUE_180 adds up to 1, so 255 stays 255
            values.forEachIndexed { column, value -> matrix[row * 5 + column] = -value * contrast }
            matrix[row * 5 + 4] = 255 * contrast + brightness
        }
        matrix[18] = 1f // The transparency stays
    }
}
