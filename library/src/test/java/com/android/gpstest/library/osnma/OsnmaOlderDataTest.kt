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

    /** E07's orbit data is changed, so none of the tags for it can match */
    @Test
    fun mismatchWithOlderDataIsNoFailure() {
        val log = "/osnma/pixel10proxl_gal_inav.txt"
        val original = NavLogReplay.replay(log).engine.status()
        val changed = NavLogReplay.replay(log, change = { svn, page ->
            if (svn == 7 && page.wordType == 1) withChangedBit(page) else page
        }).engine.status()
        fun e07(status: OsnmaStatus) = status.satellites.single { it.svn == 7 }

        val matched = e07(original).tagsOk
        assertTrue(matched > 0)
        assertEquals(0, e07(changed).tagsOk)
        // Each tag that matched before is a mismatch with older data now, and nothing else
        assertEquals(
            original.statistics.tagsOlderDataNotMatching + matched,
            changed.statistics.tagsOlderDataNotMatching
        )
        assertEquals(0, changed.statistics.tagsFailed)
        assertEquals(0, e07(changed).tagsFailed)
        // Nothing is verified for E07, and nothing changes for the others
        assertEquals(0, e07(changed).cedAuthBits)
        assertEquals(
            original.satellites.filter { it.svn != 7 }, changed.satellites.filter { it.svn != 7 }
        )
    }

    /** Changes a bit of the orbit data in the word, with a CRC that fits */
    private fun withChangedBit(page: InavPage): InavPage {
        val bits = page.toByteArray()
        // The word starts at bit 2 of the page
        Bits.set(bits, 2 + 50, 1 - Bits.get(bits, 2 + 50))
        val crc = Crc24q.compute(bits, 0, InavPage.CRC_OFFSET)
        Bits.write(bits, InavPage.CRC_OFFSET, 24, crc.toLong())
        return InavPage.fromAndroid(bits)!!.also { check(it.crcOk) }
    }
}
