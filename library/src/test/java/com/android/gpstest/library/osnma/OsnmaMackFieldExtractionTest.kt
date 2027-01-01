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
 * Tests `mackFieldExtraction`: decoupling MACSEQ verification (MACK bits 40..51 on page 1 for
 * 40-bit tags) from page 0 (Tag0 bits 0..31).
 */
class OsnmaMackFieldExtractionTest {

    private fun buildNominalPage(hkrootByte: Byte, mackWord: ByteArray): InavPage {
        val bits = ByteArray(InavPage.SIZE_BYTES)
        // Even part: E/O=0, pageType=0, WT=1; Odd part: E/O=1, pageType=0
        Bits.set(bits, 0, 0)
        Bits.set(bits, 1, 0)
        Bits.write(bits, 2, 6, 1L)
        Bits.set(bits, 114, 1)
        Bits.set(bits, 115, 0)
        Bits.write(bits, 132, 8, (hkrootByte.toInt() and 0xFF).toLong())
        Bits.copy(mackWord, 0, bits, 140, 32)
        val crc = Crc24q.compute(bits, 0, 196)
        Bits.write(bits, 196, 24, crc.toLong())
        return InavPage.fromAndroid(bits)!!
    }

    private fun withCorruptedMacseq(page: InavPage): InavPage {
        val bits = page.toByteArray()
        // Page 1 MACK bits 32..63 start at OSNMA_OFFSET + 8 = 132 + 8 = 140.
        // For 40-bit tags, MACSEQ sits at MACK bits 40..51 -> page bit offset 140 + 8 = 148.
        val bit = 148
        Bits.set(bits, bit, 1 - Bits.get(bits, bit))
        val crc = Crc24q.compute(bits, 0, 196)
        Bits.write(bits, 196, 24, crc.toLong())
        val tampered = InavPage.fromAndroid(bits)!!
        assertTrue(tampered.crcOk)
        return tampered
    }

    /**
     * On live Galileo data (MACLT 34, which has FLX tags in slots 1 and 3), dropping page 0 on
     * one OSNMA satellite prevents MACSEQ verification in BASELINE, skipping its FLX tags. With
     * `mackFieldExtraction` enabled, MACSEQ still verifies from page 1 and those FLX tags
     * authenticate with zero failures.
     */
    @Test
    fun dropPage0_macseqVerifiesAndFlexTagsAuthenticateVsBaseline() {
        val log = "/osnma/pixel11pro_gal_inav.txt"
        val kroots = GalileoKeys.builtInKroots()
        val targetSvn = 34 // Transmits OSNMA in Pixel 11 Pro log (MACLT 34)
        val fieldExtractionOnly = OsnmaConfig.BASELINE.copy(mackFieldExtraction = true)

        val keepNonPage0OnTarget: (Int, Gst, InavPage) -> Boolean = { svn, gst, page ->
            !(svn == targetSvn && !page.osnmaEmpty && SubframeLayout.pageOf(gst) == 0)
        }

        val withExtraction = NavLogReplay.replay(
            log, 0, kroots, fieldExtractionOnly, pageFilter = keepNonPage0OnTarget
        ).engine
        val baseline = NavLogReplay.replay(
            log, 0, kroots, OsnmaConfig.BASELINE, pageFilter = keepNonPage0OnTarget
        ).engine

        val sExt = withExtraction.statistics
        val sBase = baseline.statistics
        assertEquals(0, sExt.tagsFailed)
        assertEquals(0, sExt.mackFailed)
        assertEquals(0, sBase.tagsFailed)
        assertEquals(0, sBase.mackFailed)
        assertTrue(
            "Expected mackFieldExtraction to authenticate strictly more tags than BASELINE when " +
                "page 0 is dropped (extracted=${sExt.tagsOk}, BASELINE=${sBase.tagsOk})",
            sExt.tagsOk > sBase.tagsOk
        )
    }

    /**
     * Dropping the page carrying a FLX Tag-Info field (page 3 for Tag 1 in MACLT 34: MACK bits
     * 96..111) prevents MACSEQ verification even with `mackFieldExtraction` enabled, so other FLX
     * tags (e.g. Tag 3 on even subframes) are skipped cleanly with zero failures.
     */
    @Test
    fun dropFlexTagInfoPage_macseqUnverifiedAndNoFailures() {
        val log = "/osnma/pixel11pro_gal_inav.txt"
        val kroots = GalileoKeys.builtInKroots()
        val targetSvn = 34
        val fieldExtractionOnly = OsnmaConfig.BASELINE.copy(mackFieldExtraction = true)

        // Drop page 0 AND page 3 (Tag 1 Tag-Info) on targetSvn
        val keepNonPage0And3: (Int, Gst, InavPage) -> Boolean = { svn, gst, page ->
            !(svn == targetSvn && !page.osnmaEmpty && SubframeLayout.pageOf(gst) in setOf(0, 3))
        }

        val withExtraction = NavLogReplay.replay(
            log, 0, kroots, fieldExtractionOnly, pageFilter = keepNonPage0And3
        ).engine
        val baseline = NavLogReplay.replay(
            log, 0, kroots, OsnmaConfig.BASELINE, pageFilter = keepNonPage0And3
        ).engine

        val sExt = withExtraction.statistics
        val sBase = baseline.statistics
        assertEquals(0, sExt.tagsFailed)
        assertEquals(0, sExt.mackFailed)
        assertEquals(0, sBase.tagsFailed)
        assertEquals(0, sBase.mackFailed)
        // Without Tag 1's Tag-Info page, MACSEQ cannot verify, so mackFieldExtraction produces the
        // exact same tags as BASELINE (no FLX tags verified without MACSEQ)
        assertEquals(sBase.tagsOk, sExt.tagsOk)
    }

    /**
     * Checks MACSEQ bit spans across all OSNMA tag sizes (TS = 20, 24, 28, 32, 40) when page 0 is
     * dropped:
     * - TS = 20 (bits 20..31), TS = 24 (bits 24..35), TS = 28 (bits 28..39) overlap page 0, so
     *   MACSEQ MUST NOT be verified when page 0 is missing.
     * - TS = 32 (bits 32..43) and TS = 40 (bits 40..51) lie entirely on page 1, so MACSEQ IS
     *   verified without page 0 (authenticating FLX tags and catching corrupted MACSEQ).
     */
    @Test
    fun macseqBitSpan_allTagSizes_onlyTs32And40VerifyWithoutPage0() {
        val sf0 = Gst(1400, 0)
        val sf1 = Gst(1400, 30) // msg = (30 / 30) % 2 = 1; MACLT 34 has FLX at index 1 only
        val sf2 = Gst(1400, 60)
        val nmaHeaderOperational = ((NmaStatus.OPERATIONAL.ordinal shl 6) or (1 shl 4) or
            (Cpks.NOMINAL.ordinal shl 1)).toByte()

        for (ts in listOf(20, 24, 28, 32, 40)) {
            val expectsMacseqWithoutPage0 = ts >= 32
            val chain = TeslaChain(
                chainId = 1,
                hashFunction = HashFunction.SHA_256,
                macFunction = MacFunction.HMAC_SHA_256,
                keySizeBytes = 16,
                tagSizeBits = ts,
                macLookupTable = 34,
                alpha = 0x112233445566L
            )
            val k2 = TeslaKey(Bits.fromHex("0123456789ABCDEF1020304050607080"), chain, sf2)
            val k1 = k2.previous()
            val k0 = k1.previous()

            val step = ts + 16
            // Build MACK for sf1 (prna = 5) with a valid FLX dummy tag at index 1 (COP = 0)
            val mack = ByteArray(SubframeLayout.MACK_BYTES)
            val tag1Offset = step
            val tag1InfoOffset = tag1Offset + ts
            // Tag1 Tag-Info: PRND = 5, ADKD = 0 (INAV_CED), COP = 0 (dummy tag)
            Bits.write(mack, tag1InfoOffset, 8, 5L)
            Bits.write(mack, tag1InfoOffset + 8, 4, 0L)
            Bits.write(mack, tag1InfoOffset + 12, 4, 0L)

            // Compute valid MACSEQ over FLX Tag-Info (index 1) with k2
            val macseqInput = BitWriter(64)
                .put(5L, 8)
                .put(sf1.wn.toLong(), 12)
                .put(sf1.tow.toLong(), 20)
                .putBits(mack, tag1InfoOffset, 16)
                .toByteArray()
            val validMacseq = Bits.read(OsnmaCrypto.hmacSha256(k2.data, macseqInput), 0, 12)
            Bits.write(mack, ts, 12, validMacseq)

            // Compute valid dummy Tag1 MAC with k2 (ctr = 2, prnd = 5, prna = 5, all-zero 549-bit nav)
            val tagInput = BitWriter(96)
                .put(5L, 8)
                .put(5L, 8)
                .put(sf1.wn.toLong(), 12)
                .put(sf1.tow.toLong(), 20)
                .put(2L, 8)
                .put(NmaStatus.OPERATIONAL.ordinal.toLong(), 2)
                .putZeros(NavDataStore.CED_BITS)
                .toByteArray()
            val computedTag1 = OsnmaCrypto.hmacSha256(k2.data, tagInput)
            Bits.copy(computedTag1, 0, mack, tag1Offset, ts)

            // Build MACK for sf2 carrying k2
            val mackSf2 = ByteArray(SubframeLayout.MACK_BYTES)
            Bits.copy(k2.data, 0, mackSf2, chain.keyOffsetBits, chain.keySizeBits)

            fun runScenario(corruptMacseq: Boolean): OsnmaEngine {
                val sf1Mack = mack.copyOf()
                if (corruptMacseq) {
                    // Flip bit 11 (MSB of MACSEQ) or LSB of MACSEQ at ts + 11 (always inside MACSEQ)
                    val flipBit = ts + 11
                    Bits.set(sf1Mack, flipBit, 1 - Bits.get(sf1Mack, flipBit))
                }
                val engine = OsnmaEngine(
                    merkleRoot = null,
                    storedKey = k0.toStored(),
                    config = OsnmaConfig.BASELINE.copy(mackFieldExtraction = true)
                )
                // Satellite 6 provides page 0 so the subframe's NMA header is known
                engine.feedPage(6, sf1.addSeconds(1), buildNominalPage(nmaHeaderOperational, ByteArray(4)))
                // Satellite 5 drops page 0 and delivers pages 1..4 (covering MACSEQ and FLX Tag 1)
                for (p in 1..4) {
                    val mackSlice = sf1Mack.copyOfRange(p * 4, p * 4 + 4)
                    engine.feedPage(5, sf1.addSeconds(1 + 2 * p), buildNominalPage(0x01, mackSlice))
                }
                // Deliver sf2 pages carrying k2 to trigger tag verification on sf1
                for (p in 0 until SubframeLayout.PAGES) {
                    val hdr = if (p == 0) nmaHeaderOperational else 0x01
                    val mackSlice = mackSf2.copyOfRange(p * 4, p * 4 + 4)
                    engine.feedPage(5, sf2.addSeconds(1 + 2 * p), buildNominalPage(hdr, mackSlice))
                }
                engine.flushSubframe()
                return engine
            }

            val validEngine = runScenario(corruptMacseq = false)
            assertEquals("TS=$ts key verified", 1, validEngine.statistics.teslaKeysVerified)
            assertEquals("TS=$ts no MACK failure on valid MACSEQ", 0, validEngine.statistics.mackFailed)
            assertEquals(
                "TS=$ts dummy FLX tag verified without page 0",
                if (expectsMacseqWithoutPage0) 1 else 0,
                validEngine.statistics.dummyTagsOk
            )

            val corruptEngine = runScenario(corruptMacseq = true)
            assertEquals(
                "TS=$ts corrupted MACSEQ detection without page 0",
                if (expectsMacseqWithoutPage0) 1 else 0,
                corruptEngine.statistics.mackFailed
            )
            assertEquals(0, corruptEngine.statistics.dummyTagsOk)
        }
    }

    /**
     * On GSC Configuration 1 (MACLT 33), dropping page 0 on one satellite keeps zero failures for
     * intact data, while a corrupted MACSEQ bit on page 1 is caught immediately under
     * `mackFieldExtraction` (and skipped under BASELINE).
     */
    @Test
    fun gscConfig1_dropPage0_verifiesMacseqFromPage1AndRejectsCorruptedMacseq() {
        val pages = TestVectors.configuration1()
        val targetSvn = pages.first { !it.page.osnmaEmpty }.svn
        // Pick a subframe well after KROOT verification so keys are active
        val targetSubframe = pages.first { it.gst.tow >= 277201 + 300 }.gst.subframe()
        val fieldExtractionOnly = OsnmaConfig.BASELINE.copy(mackFieldExtraction = true)

        // 1) Intact page 1 with page 0 dropped -> 0 failures
        val intact = OsnmaEngine(
            Bits.fromHex(TestVectors.MERKLE_ROOT_1),
            listOf(TestVectors.publicKey1()),
            config = fieldExtractionOnly
        )
        for (p in pages) {
            if (p.svn == targetSvn && p.gst.subframe() == targetSubframe &&
                SubframeLayout.pageOf(p.gst) == 0
            ) {
                continue
            }
            intact.feedPage(p.svn, p.gst, p.page)
        }
        assertEquals(0, intact.statistics.mackFailed)
        assertEquals(0, intact.statistics.tagsFailed)
        assertTrue(intact.statistics.tagsOk > 1000)

        // 2) Page 0 dropped AND MACSEQ bit flipped on page 1 -> caught with mackFieldExtraction,
        //    skipped under BASELINE
        val corrupt = OsnmaEngine(
            Bits.fromHex(TestVectors.MERKLE_ROOT_1),
            listOf(TestVectors.publicKey1()),
            config = fieldExtractionOnly
        )
        val corruptBase = OsnmaEngine(
            Bits.fromHex(TestVectors.MERKLE_ROOT_1),
            listOf(TestVectors.publicKey1()),
            config = OsnmaConfig.BASELINE
        )
        for (p in pages) {
            if (p.svn == targetSvn && p.gst.subframe() == targetSubframe &&
                SubframeLayout.pageOf(p.gst) == 0
            ) {
                continue
            }
            val pageToFeed = if (p.svn == targetSvn && p.gst.subframe() == targetSubframe &&
                SubframeLayout.pageOf(p.gst) == 1
            ) {
                withCorruptedMacseq(p.page)
            } else {
                p.page
            }
            corrupt.feedPage(p.svn, p.gst, pageToFeed)
            corruptBase.feedPage(p.svn, p.gst, pageToFeed)
        }
        assertTrue(
            "Expected mackFieldExtraction to catch corrupted MACSEQ on page 1",
            corrupt.statistics.mackFailed >= 1
        )
        assertEquals("Expected BASELINE to skip MACSEQ without page 0", 0, corruptBase.statistics.mackFailed)
    }

    /**
     * When page 0 is missing (`tag0Received == false`) and MACSEQ fails on a partial MACK,
     * flexible tags must be skipped and `mackFailed` incremented, while eligible fixed tags in
     * the same subframe still verify (preserving `master` behavior). When page 0 IS present
     * (`tag0Received == true`), a corrupted MACSEQ still rejects the whole MACK.
     */
    @Test
    fun dropPage0_corruptedMacseq_skipsFlexTagsButStillVerifiesFixedTags() {
        val sf0 = Gst(1400, 0)
        val sf1 = Gst(1400, 30) // msg = 1; MACLT 34: index 1 = FLX, index 2 = F00E (fixed cross-auth CED)
        val sf2 = Gst(1400, 60)
        val nmaHeaderOperational = ((NmaStatus.OPERATIONAL.ordinal shl 6) or (1 shl 4) or
            (Cpks.NOMINAL.ordinal shl 1)).toByte()
        val ts = 40
        val step = ts + 16
        val chain = TeslaChain(
            chainId = 1,
            hashFunction = HashFunction.SHA_256,
            macFunction = MacFunction.HMAC_SHA_256,
            keySizeBytes = 16,
            tagSizeBits = ts,
            macLookupTable = 34,
            alpha = 0x112233445566L
        )
        val k2 = TeslaKey(Bits.fromHex("0123456789ABCDEF1020304050607080"), chain, sf2)
        val k1 = k2.previous()
        val k0 = k1.previous()

        // Build valid CED words WT 1..5 for satellite 6 (cross-authenticated by satellite 5)
        val navWords = (1..5).map { wt ->
            ByteArray(16).also {
                Bits.write(it, 0, 6, wt.toLong())
                it[3] = (0x20 + wt).toByte()
            }
        }
        val navStore = NavDataStore()
        navWords.forEach { navStore.feed(6, sf0, it) }
        val cedBits = navStore.cedAndStatus(6, sf0)!!.bits

        fun buildWordPage(word: ByteArray): InavPage {
            val bits = ByteArray(InavPage.SIZE_BYTES)
            Bits.set(bits, 0, 0)
            Bits.set(bits, 1, 0)
            Bits.copy(word, 0, bits, 2, 112)
            Bits.set(bits, 114, 1)
            Bits.set(bits, 115, 0)
            Bits.copy(word, 112, bits, 116, 16)
            val crc = Crc24q.compute(bits, 0, 196)
            Bits.write(bits, 196, 24, crc.toLong())
            return InavPage.fromAndroid(bits)!!
        }

        // Build MACK for sf1 (prna = 5):
        // - Index 1 (FLX): valid dummy tag (COP = 0)
        // - Index 2 (F00E fixed cross-auth CED): valid real tag for PRND = 6 (COP = 2)
        val mack = ByteArray(SubframeLayout.MACK_BYTES)
        val tag1Offset = step
        val tag1InfoOffset = tag1Offset + ts
        Bits.write(mack, tag1InfoOffset, 8, 5L)
        Bits.write(mack, tag1InfoOffset + 8, 4, 0L)
        Bits.write(mack, tag1InfoOffset + 12, 4, 0L)
        val macseqInput = BitWriter(64)
            .put(5L, 8)
            .put(sf1.wn.toLong(), 12)
            .put(sf1.tow.toLong(), 20)
            .putBits(mack, tag1InfoOffset, 16)
            .toByteArray()
        val validMacseq = Bits.read(OsnmaCrypto.hmacSha256(k2.data, macseqInput), 0, 12)
        // Corrupt MACSEQ so verifyMacseq fails
        Bits.write(mack, ts, 12, validMacseq xor 1L)

        // Valid FLX dummy Tag 1 (ctr = 2)
        val tag1Input = BitWriter(96)
            .put(5L, 8)
            .put(5L, 8)
            .put(sf1.wn.toLong(), 12)
            .put(sf1.tow.toLong(), 20)
            .put(2L, 8)
            .put(NmaStatus.OPERATIONAL.ordinal.toLong(), 2)
            .putZeros(NavDataStore.CED_BITS)
            .toByteArray()
        Bits.copy(OsnmaCrypto.hmacSha256(k2.data, tag1Input), 0, mack, tag1Offset, ts)

        // Valid Fixed Tag 2 (F00E: PRND = 6 != PRNA = 5, ADKD = 0, COP = 2, ctr = 3)
        val tag2Offset = 2 * step
        val tag2InfoOffset = tag2Offset + ts
        Bits.write(mack, tag2InfoOffset, 8, 6L)
        Bits.write(mack, tag2InfoOffset + 8, 4, 0L)
        Bits.write(mack, tag2InfoOffset + 12, 4, 2L)
        val tag2Input = BitWriter(96)
            .put(6L, 8)
            .put(5L, 8)
            .put(sf1.wn.toLong(), 12)
            .put(sf1.tow.toLong(), 20)
            .put(3L, 8)
            .put(NmaStatus.OPERATIONAL.ordinal.toLong(), 2)
            .putBits(cedBits, 0, NavDataStore.CED_BITS)
            .toByteArray()
        Bits.copy(OsnmaCrypto.hmacSha256(k2.data, tag2Input), 0, mack, tag2Offset, ts)

        val mackSf2 = ByteArray(SubframeLayout.MACK_BYTES)
        Bits.copy(k2.data, 0, mackSf2, chain.keyOffsetBits, chain.keySizeBits)

        fun runCase(includePage0OnSvn5: Boolean): OsnmaEngine {
            val engine = OsnmaEngine(
                merkleRoot = null,
                storedKey = k0.toStored(),
                config = OsnmaConfig.BASELINE.copy(mackFieldExtraction = true)
            )
            // Feed satellite 6's CED words in sf0
            navWords.forEachIndexed { i, w ->
                engine.feedPage(6, sf0.addSeconds(1 + 2 * i), buildWordPage(w))
            }
            // Satellite 7 provides page 0 of sf1 so NMA header is known without altering E06's CED
            engine.feedPage(7, sf1.addSeconds(1), buildNominalPage(nmaHeaderOperational, ByteArray(4)))
            // Satellite 5 delivers sf1 pages covering MACSEQ, FLX Tag 1, and Fixed Tag 2 (bits 0..167 -> pages 0..5)
            val startPage = if (includePage0OnSvn5) 0 else 1
            for (p in startPage..5) {
                val hdr = if (p == 0) nmaHeaderOperational else 0x01
                val mackSlice = mack.copyOfRange(p * 4, p * 4 + 4)
                engine.feedPage(5, sf1.addSeconds(1 + 2 * p), buildNominalPage(hdr, mackSlice))
            }
            // Satellite 5 delivers sf2 carrying k2
            for (p in 0 until SubframeLayout.PAGES) {
                val hdr = if (p == 0) nmaHeaderOperational else 0x01
                val mackSlice = mackSf2.copyOfRange(p * 4, p * 4 + 4)
                engine.feedPage(5, sf2.addSeconds(1 + 2 * p), buildNominalPage(hdr, mackSlice))
            }
            engine.flushSubframe()
            return engine
        }

        // 1) Page 0 missing (!tag0Received): MACSEQ failure skips FLX Tag 1, but Fixed Tag 2 authenticates E06
        val partial = runCase(includePage0OnSvn5 = false)
        assertEquals(1, partial.statistics.mackFailed)
        assertEquals(0, partial.statistics.dummyTagsOk)
        assertEquals(1, partial.statistics.tagsOkAdkd0)
        assertEquals(0, partial.statistics.tagsFailed)
        assertTrue(partial.status().satellites.first { it.svn == 6 }.cedAuthenticated)

        // 2) Page 0 present (tag0Received): MACSEQ failure still rejects the whole MACK
        val withTag0 = runCase(includePage0OnSvn5 = true)
        assertEquals(1, withTag0.statistics.mackFailed)
        assertEquals(0, withTag0.statistics.dummyTagsOk)
        assertEquals(0, withTag0.statistics.tagsOkAdkd0)
    }
}
