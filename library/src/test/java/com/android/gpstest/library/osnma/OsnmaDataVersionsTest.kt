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

    /**
     * Timing data (ADKD 4) and orbit data use the same records. What's shown belongs to the data
     * that the satellite sends now, not to the last tag.
     */
    @Test
    fun lateTagForThePreviousTimingDataHidesNothing() {
        val previous = ByteArray(18) { 1 }
        val current = ByteArray(18) { 2 }
        val timing = AuthRecords()
        timing.add(previous, 40, Gst(1400, 0), by = 5)
        // The new data is received, but no tag for it yet
        assertEquals(40, timing.toShow(current)?.bits)
        assertEquals(Gst(1400, 0), timing.toShow(current)?.lastGst)

        timing.add(current, 40, Gst(1400, 30), by = 5)
        timing.add(current, 40, Gst(1400, 60), by = 5)
        timing.add(previous, 40, Gst(1400, 90), by = 11)
        assertEquals("the last tag was for the previous data", 80, timing.latest?.bits)
        assertEquals(setOf(5, 11), timing.latest?.by)
        val shown = timing.toShow(current)
        assertEquals(Gst(1400, 60), shown?.lastGst)
        assertEquals(setOf(5), shown?.by)
        // Nothing complete received at the moment: the one verified last
        assertEquals(timing.latest, timing.toShow(null))
    }

    /**
     * The same in the engine's status. A tag for earlier timing data isn't in any recording, so it's
     * added to the records by hand.
     */
    @Test
    fun statusShowsTheTimingDataSentNow() {
        val engine = NavLogReplay.replay("/osnma/pixel10proxl_gal_inav.txt").engine
        val before = engine.status().satellites.first { it.timingAuthBits >= 40 }

        val satellites = OsnmaEngine::class.java.getDeclaredField("satellites")
            .apply { isAccessible = true }.get(engine) as Map<*, *>
        val tracking = satellites[before.svn]!!
        val timing = tracking.javaClass.getDeclaredField("timing")
            .apply { isAccessible = true }.get(tracking) as AuthRecords
        timing.add(ByteArray(18) { 1 }, before.timingAuthBits + 40, engine.status().gst!!, by = 11)
        assertEquals(before.timingAuthBits + 40, timing.latest?.bits)

        val after = engine.status().satellites.first { it.svn == before.svn }
        assertEquals(before.timingAuthBits, after.timingAuthBits)
        assertEquals(before.timingAuthGst, after.timingAuthGst)
    }
}
