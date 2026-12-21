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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The root key parts and the page grid shown on the OSNMA card, on a real log */
class OsnmaProgressViewTest {

    private val log = "/osnma/pixel11pro_gal_inav.txt"

    @Test
    fun rootKeyParts_matchProgress() {
        var sawUnknownTotal = false
        var sawKnownTotal = false
        var sawPartial = false
        NavLogReplay.replay(log, offsetBits = 0) { engine ->
            val status = engine.status()
            val blocks = status.krootBlocks ?: return@replay
            val progress = status.krootProgress!!
            val (fill, known) = blocks
            // Full parts are the ones the progress counts
            assertEquals(progress.first, fill.count { it >= 1f })
            assertTrue(fill.all { it in 0f..1f })
            if (known) {
                sawKnownTotal = true
                assertEquals(progress.second, fill.size)
            } else {
                sawUnknownTotal = true
                assertEquals(0, progress.second)
                assertTrue(fill.size >= OsnmaEstimator.EXPECTED_KROOT_PARTS)
            }
            if (fill.any { it > 0f && it < 1f }) sawPartial = true
        }
        assertTrue(sawUnknownTotal)
        assertTrue(sawKnownTotal)
        // Parts are collected byte by byte, so some are partly received at times
        assertTrue(sawPartial)
    }

    @Test
    fun pageGrid() {
        var views = 0
        var sawBeforeTracking = false
        NavLogReplay.replay(log, offsetBits = 0) { engine ->
            val status = engine.status()
            val view = status.pages
            if (status.gst == null) {
                assertNull(view)
                return@replay
            }
            view!!
            views++
            assertEquals(status.gst!!.subframe(), view.subframe)
            assertTrue(view.currentPage in 0 until SubframeLayout.PAGES)
            assertEquals(view.satellites.map { it.svn }.sorted(), view.satellites.map { it.svn })
            view.satellites.forEach { sat ->
                assertTrue(sat.trackedFrom in 0..SubframeLayout.PAGES)
                // Nothing received before tracking started
                for (page in 0 until minOf(sat.trackedFrom, SubframeLayout.PAGES)) {
                    assertFalse(sat.received(page))
                }
                if (sat.trackedFrom in 1 until SubframeLayout.PAGES) sawBeforeTracking = true
            }
        }
        assertTrue(views > 1000)
        // The log starts in the middle of a subframe
        assertTrue(sawBeforeTracking)
    }

    /**
     * Pixel 10 Pro XL: every authenticated satellite says whose tags authenticated it. With
     * Reed-Solomon WT 17-20 recovery, E34's missing CED words are recovered so E34 is authenticated
     * by E03's tags, and E32 is also authenticated by its own tags in addition to E03's.
     */
    @Test
    fun authenticatedBy() {
        val r = NavLogReplay.replay("/osnma/pixel10proxl_gal_inav.txt", offsetBits = 0)
        val authenticated = r.engine.status().authenticatedSatellites
        assertTrue(authenticated.isNotEmpty())
        authenticated.forEach {
            assertTrue("E${it.svn} has no sender", it.cedAuthenticatedBy.isNotEmpty())
            assertEquals(it.cedAuthenticatedBy.sorted(), it.cedAuthenticatedBy)
        }
        assertEquals(
            mapOf(
                3 to listOf(3), 25 to listOf(25), 30 to listOf(30), 32 to listOf(3, 32),
                34 to listOf(3), 36 to listOf(36)
            ),
            authenticated.associate { it.svn to it.cedAuthenticatedBy.toList() }
        )
    }

    /** Preserves the pre-optimization baseline cross-authentication map on Pixel 10 Pro XL */
    @Test
    fun authenticatedBy_baseline() {
        val r = NavLogReplay.replay(
            "/osnma/pixel10proxl_gal_inav.txt",
            offsetBits = 0,
            config = OsnmaConfig.BASELINE
        )
        val authenticated = r.engine.status().authenticatedSatellites
        assertEquals(
            mapOf(
                3 to listOf(3), 25 to listOf(25), 30 to listOf(30), 32 to listOf(3),
                36 to listOf(36)
            ),
            authenticated.associate { it.svn to it.cedAuthenticatedBy.toList() }
        )
    }

    /** A reserved number of DSM-KROOT blocks counts as unknown, and the parts stay in range */
    @Test
    fun reservedBlockCount_isUnknown() {
        val dsm = DsmAssembler()
        // Block 0, first byte: NB = 15 (reserved)
        dsm.write(0, 0, 0, 0xF0.toByte())
        assertEquals(0 to 0, dsm.progress(0))
        val (fill, known) = dsm.blockFill(0, 8)!!
        assertFalse(known)
        assertEquals(8, fill.size)
        // A valid count is used
        dsm.write(1, 0, 0, 0x20.toByte())
        assertEquals(0 to 8, dsm.progress(1))
    }

    /** Unusable pages are only kept for the subframes the page store keeps */
    @Test
    fun unusablePages_pruned() {
        val store = PageStore()
        val start = Gst(1420, 3600)
        store.markUnusable(5, start)
        assertTrue(store.view(start).satellites.any { it.svn == 5 })
        store.markUnusable(6, start.addSubframes(20))
        assertTrue(store.view(start).satellites.none { it.svn == 5 })
    }

    /** A page reported as unusable shows as such, unless the same page was also received */
    @Test
    fun unusablePages() {
        val root = Bits.fromHex(GalileoKeys.MERKLE_ROOT)
        val engine = OsnmaEngine(root, GalileoKeys.builtInKeys(root))
        val pages = TestVectors.configuration1().take(200)
        pages.forEach { engine.feedPage(it.svn, it.gst, it.page) }
        val now = pages.last().gst
        val page = SubframeLayout.pageOf(now)
        val svn = pages.last().svn
        // A satellite that sent nothing in the test data
        val silent = (1..36).first { s -> pages.none { it.svn == s } }
        engine.notePageUnusable(svn, now)
        engine.notePageUnusable(silent, now)
        engine.notePageUnusable(40, now)
        val view = engine.status().pages!!
        // Received and reported unusable: received wins
        val sat = view.satellites.first { it.svn == svn }
        assertTrue(sat.received(page))
        assertFalse(sat.unusable(page))
        // A satellite with only an unusable page is listed, tracked from that page
        val other = view.satellites.first { it.svn == silent }
        assertTrue(other.unusable(page))
        assertEquals(page, other.trackedFrom)
        // Out of range satellites are ignored
        assertTrue(view.satellites.none { it.svn == 40 })
    }
}
