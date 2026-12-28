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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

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
        assertNull(detector.offsetBits)
        assertEquals(0, crcFailures)
    }

    @Test
    fun recoveredPages_matchSubMessageIdsAndMonotonicGst() {
        val lines = NavLogReplay::class.java.getResourceAsStream(log)!!
            .bufferedReader()
            .use { it.readText() }
            .lines()
            .filter { it.startsWith("Nav,") }
        val detector = InavLayoutDetector()
        var wn: Int? = null
        var stampedCount = 0
        var minTow = Int.MAX_VALUE
        var maxTow = Int.MIN_VALUE
        lines.forEach { line ->
            val f = line.split(',')
            val expectedWordType = f[5].toInt()
            val data = ByteArray(f.size - 6) { f[6 + it].toInt().toByte() }
            val page = detector.read(data)!!
            assertTrue(page.isNominal)
            assertTrue(page.crcOk)
            assertEquals(expectedWordType, page.wordType)
            val gst = page.gstFromWord(wn)
            if (gst != null) {
                if (page.wordType != 6) wn = gst.wn
                assertEquals(1426, gst.wn)
                stampedCount++
                if (gst.tow < minTow) minTow = gst.tow
                if (gst.tow > maxTow) maxTow = gst.tow
            }
        }
        assertEquals(449, lines.size)
        assertEquals(InavLayout.REPACKED_CRC_RECOVERED, detector.layout)
        assertTrue("stamped $stampedCount", stampedCount >= 120)
        assertTrue("TOW range $minTow..$maxTow", minTow >= 385000 && maxTow <= 386100)
    }

    @Test
    fun replay_noFalseResults() {
        val r = NavLogReplay.replay(log, InavLayout.REPACKED_CRC_RECOVERED)
        val status = r.engine.status()
        val stats = r.engine.statistics
        assertEquals(InavLayout.REPACKED_CRC_RECOVERED, r.layout.layout)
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
        val r = NavLogReplay.replay(
            log,
            InavLayout.REPACKED_CRC_RECOVERED,
            GalileoKeys.builtInKroots()
        )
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
