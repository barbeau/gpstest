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

import com.android.gpstest.library.data.OsnmaRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Regression test with Galileo I/NAV messages recorded with GPSTest on a POCO M4 Pro 5G
 * (Xiaomi 21091116AG, MediaTek Dimensity 810 / MT6833). The HAL deterministically corrupts
 * bytes 3, 7, 11, 13, 15, and 28, losing 14 bits while preserving CRC-24Q; all 449 pages are
 * recovered via GF(2) CRC-24Q. See OSNMA.md and https://github.com/barbeau/gpstest/issues/910.
 */
class PocoM4Pro5gLogTest {

    private val log = "/osnma/pocom4pro5g_gal_inav.txt"

    @Test
    fun mediaTekLayout_detectedAndAllPagesPassCrc() {
        val (detector, crcFailures) = NavLogReplay.crcFailures(log)
        assertEquals(InavLayout.REPACKED_CRC_RECOVERED, detector.layout)
        assertTrue(detector.usingSubmessageWordType)
        assertNull(detector.offsetBits)
        assertEquals(0, crcFailures)
    }

    @Test
    fun recoveredPages_matchSubMessageIdsMonotonicGstAndLoggedUtcReference() {
        val messages = NavLogReplay.messages(log)
        val detector = InavLayoutDetector()
        var wn: Int? = null
        val stampedGsts = ArrayList<Gst>()
        messages.forEach { m ->
            val page = detector.read(m.data, m.submessageId)!!
            assertTrue(page.isNominal)
            assertTrue(page.crcOk)
            assertEquals(m.submessageId, page.wordType)
            val gst = page.gstFromWord(wn)
            if (gst != null) {
                if (page.wordType != 6) wn = gst.wn
                assertEquals(1426, gst.wn)
                stampedGsts.add(gst)
            }
        }
        assertEquals(449, messages.size)
        assertEquals(InavLayout.REPACKED_CRC_RECOVERED, detector.layout)
        assertTrue("stamped ${stampedGsts.size}", stampedGsts.size >= 150)
        assertEquals(385045, stampedGsts.minOf { it.tow })
        assertEquals(386007, stampedGsts.maxOf { it.tow })

        // Cross-check against the final OSNMA CSV record in the original issue #910 log
        // (OSNMA,1798110760302,... -> pre-fix buggy TOW 492469, +106,493 s off): the nearest
        // recovered GST timestamp matches the device's UTC clock within full OSNMA time sync.
        val finalLoggedUtcMillis = 1798110760302L
        val referenceGstSeconds = OsnmaRepository.deviceGstSeconds(finalLoggedUtcMillis) - 2
        val nearestStamped = stampedGsts.minByOrNull { abs(it.totalSeconds - referenceGstSeconds) }!!
        val clockOffsetSeconds = referenceGstSeconds - nearestStamped.totalSeconds
        assertTrue("clock offset $clockOffsetSeconds s", abs(clockOffsetSeconds) <= 5L)
        assertEquals(TimeSync.FULL, TimeSync.forOffset(clockOffsetSeconds))
    }

    @Test
    fun replay_noFalseResultsAndSubframeNumbersUsed() {
        val r = NavLogReplay.replay(log)
        val status = r.engine.status()
        val stats = r.engine.statistics
        assertEquals(InavLayout.REPACKED_CRC_RECOVERED, r.layout.layout)
        assertTrue(r.layout.usingSubmessageWordType)
        assertTrue(r.tracker.usingSubframeNumbers)
        assertEquals(0, r.tracker.outliersRejected)
        assertEquals(449, r.messages)
        assertTrue("used ${r.used} of ${r.messages}", r.used > r.messages * 9 / 10)
        assertTrue(
            "corrections ${r.tracker.corrections} of ${r.stamped}",
            r.tracker.corrections * 20 < r.stamped
        )
        assertEquals(0, r.assembler.repaired)
        assertEquals(0, r.assembler.repeated)
        assertEquals(0L, stats.crcErrors)
        assertEquals(NmaStatus.OPERATIONAL, status.nmaHeader?.nmaStatus)
        assertEquals(1, status.nmaHeader?.chainId)
        assertEquals(Cpks.NOMINAL, status.nmaHeader?.cpks)
        assertEquals(2, status.publicKey?.pkid)
        assertEquals(53L, stats.osnmaPages)
        // DSM-KROOT header (8 blocks) and partial block bytes are collected from E05's 53 pages
        assertEquals(8, status.krootProgress?.second)
        assertTrue(r.engine.exportDsm().isNotEmpty())
        // Nothing may fail on real data
        assertEquals(0, stats.krootFailed)
        assertEquals(0, stats.pkrFailed)
        assertEquals(0, stats.teslaKeysFailed)
        assertEquals(0, stats.mackFailed)
        assertEquals(0, stats.tagsFailed)
    }

    @Test
    fun replay_builtInKroot_verifiesTeslaKeysWithoutFailures() {
        val r = NavLogReplay.replay(log, GalileoKeys.builtInKroots())
        val status = r.engine.status()
        val stats = r.engine.statistics
        assertEquals(InavLayout.REPACKED_CRC_RECOVERED, r.layout.layout)
        assertEquals(0L, stats.crcErrors)
        assertEquals(NmaStatus.OPERATIONAL, status.nmaHeader?.nmaStatus)
        assertEquals(1, status.chainInForce)
        assertTrue("TESLA keys ${stats.teslaKeysVerified}", stats.teslaKeysVerified >= 1)
        assertEquals(0, stats.krootFailed)
        assertEquals(0, stats.pkrFailed)
        assertEquals(0, stats.teslaKeysFailed)
        assertEquals(0, stats.mackFailed)
        assertEquals(0, stats.tagsFailed)
    }
}
