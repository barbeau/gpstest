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

import com.android.gpstest.R
import com.android.gpstest.library.util.ColorTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MapStylesTest {

    private fun colors(style: String): List<String> =
        Regex("\"color\": \"(#[0-9a-f]{6})\"")
            .findAll(File("src/google/res/raw/$style.json").readText())
            .map { it.groupValues[1] }.toList()

    @Test
    fun eachThemeHasItsStyle() {
        for (ownSurface in listOf(false, true)) {
            assertNull(MapStyles.of(ColorTheme.LIGHT, ownSurface))
            assertEquals(R.raw.dark_theme, MapStyles.of(ColorTheme.DARK, ownSurface))
            assertEquals(R.raw.black_theme, MapStyles.of(ColorTheme.BLACK, ownSurface))
        }
        // The red filter of the night theme only reaches a map without a surface of its own
        assertEquals(R.raw.night_theme, MapStyles.of(ColorTheme.NIGHT, ownSurface = true))
        assertEquals(R.raw.black_theme, MapStyles.of(ColorTheme.NIGHT, ownSurface = false))
    }

    /** Any green or blue would spoil the eyes' adaptation to the dark */
    @Test
    fun nightIsOnlyRed() {
        assertTrue(colors("night_theme").all { it.endsWith("0000") })
        assertTrue(colors("night_theme").any { it > "#800000" })
    }

    @Test
    fun blackHasBlackLandAndTheSameParts() {
        // The first color is the one for everything without a rule of its own
        assertEquals("#000000", colors("black_theme").first())
        assertEquals("#000000", colors("night_theme").first())
        assertEquals(colors("dark_theme").size, colors("black_theme").size)
        assertEquals(colors("dark_theme").size, colors("night_theme").size)
    }
}
