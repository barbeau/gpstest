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
package com.android.gpstest.library.osnma

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tags are also checked against orbit data received before their cut-off point (COP). A match
 * verifies the satellite; a mismatch only means it sends newer data by now, so it's no failure.
 */
class OsnmaOlderDataTest {

    @Test
    fun pixel10ProXl_olderDataVerifiesMoreSatellites() {
        val r = NavLogReplay.replay("/osnma/pixel10proxl_gal_inav.txt")
        val stats = r.engine.status().statistics
        assertTrue("tags with older data ${stats.tagsOkOlderData}", stats.tagsOkOlderData > 0)
        // A mismatch with older data isn't counted as a failed tag
        assertEquals(0, stats.tagsFailed)
        val ever = HashSet<Int>()
        NavLogReplay.replay("/osnma/pixel10proxl_gal_inav.txt", onPage = { e ->
            ever += e.status().authenticatedSatellites.map { it.svn }
        })
        // E07 is only verified with older data
        assertTrue("verified $ever", 7 in ever)
    }
}
