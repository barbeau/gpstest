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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToInt

class MapTintTest {

    // Colors of the OpenStreetMap street map
    private val land = listOf(0xF2, 0xEF, 0xE9)
    private val water = listOf(0xAA, 0xD3, 0xDF)
    private val park = listOf(0xC8, 0xFA, 0xCC)
    private val text = listOf(0x33, 0x33, 0x33)

    /** What the matrix makes of a color, as ColorMatrix does it */
    private fun tint(theme: ColorTheme, rgb: List<Int>): List<Int> {
        val m = MapTint.matrix(theme)!!
        return (0..2).map { row ->
            val sum = (0..2).sumOf { (m[row * 5 + it] * rgb[it]).toDouble() } + m[row * 5 + 4]
            sum.roundToInt().coerceIn(0, 255)
        }
    }

    @Test
    fun lightMapStaysAsItIs() = assertNull(MapTint.matrix(ColorTheme.LIGHT))

    @Test
    fun landIsDarkGrayOrBlack() {
        assertTrue(tint(ColorTheme.DARK, land).all { it in 20..45 })
        assertTrue(tint(ColorTheme.BLACK, land).all { it <= 5 })
        assertEquals(tint(ColorTheme.BLACK, land), tint(ColorTheme.NIGHT, land))
    }

    @Test
    fun textIsLight() {
        for (theme in listOf(ColorTheme.DARK, ColorTheme.BLACK)) {
            assertTrue(tint(theme, text).all { it > 170 })
        }
    }

    @Test
    fun waterStaysBlueAndParksGreen() {
        for (theme in listOf(ColorTheme.DARK, ColorTheme.BLACK)) {
            val (waterRed, _, waterBlue) = tint(theme, water)
            assertTrue(waterBlue > waterRed)
            val (parkRed, parkGreen, parkBlue) = tint(theme, park)
            assertTrue(parkGreen > parkRed && parkGreen > parkBlue)
        }
    }
}
