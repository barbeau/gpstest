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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorThemeTest {

    @Test
    fun fixedThemes_ignoreThePhone() {
        for (systemDark in listOf(false, true)) {
            assertEquals(ColorTheme.LIGHT, ColorTheme.of("light", systemDark))
            assertEquals(ColorTheme.DARK, ColorTheme.of("dark", systemDark))
            assertEquals(ColorTheme.BLACK, ColorTheme.of("black", systemDark))
            assertEquals(ColorTheme.NIGHT, ColorTheme.of("night", systemDark))
            // Not set yet, or a value of another version
            assertEquals(ColorTheme.LIGHT, ColorTheme.of(null, systemDark))
            assertEquals(ColorTheme.LIGHT, ColorTheme.of("other", systemDark))
        }
    }

    @Test
    fun followPhone() {
        assertEquals(ColorTheme.LIGHT, ColorTheme.of("system_dark", false))
        assertEquals(ColorTheme.DARK, ColorTheme.of("system_dark", true))
        assertEquals(ColorTheme.LIGHT, ColorTheme.of("system_black", false))
        assertEquals(ColorTheme.BLACK, ColorTheme.of("system_black", true))
    }

    @Test
    fun darkAndBlack() {
        assertFalse(ColorTheme.LIGHT.isDark)
        assertTrue(ColorTheme.DARK.isDark && !ColorTheme.DARK.isBlack)
        assertTrue(ColorTheme.BLACK.isDark && ColorTheme.BLACK.isBlack)
        assertTrue(ColorTheme.NIGHT.isDark && ColorTheme.NIGHT.isBlack)
    }
}
