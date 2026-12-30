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
 * What's verified is kept for each version of a satellite's data. Tags for the previous version
 * still arrive after the change to a new one, and used to undo what was verified of it.
 */
class OsnmaDataVersionsTest {

    /** Verified satellites, summed up over all pages of a recording */
    private fun verifiedSum(resource: String): Int {
        var sum = 0
        val result = NavLogReplay.replay(resource, onPage = {
            sum += it.status().authenticatedSatellites.size
        })
        assertEquals(0, result.engine.status().statistics.tagsFailed)
        return sum
    }

    @Test
    fun tagsForThePreviousVersionUndoNothing() {
        // 5,886 with only one version per satellite
        val pixel10 = verifiedSum("/osnma/pixel10proxl_gal_inav.txt")
        assertTrue("$pixel10", pixel10 >= 6_767)
    }
}
