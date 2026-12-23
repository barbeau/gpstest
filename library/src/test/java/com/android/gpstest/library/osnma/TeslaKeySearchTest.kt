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

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TeslaKeySearchTest {

    private fun testChain(
        hashFunction: HashFunction = HashFunction.SHA_256,
        chainId: Int = 1,
        keySizeBytes: Int = 16,
        alpha: Long = 0x123456789ABCL
    ): TeslaChain = TeslaChain(
        chainId = chainId,
        hashFunction = hashFunction,
        macFunction = MacFunction.HMAC_SHA_256,
        keySizeBytes = keySizeBytes,
        tagSizeBits = 40,
        macLookupTable = 27,
        alpha = alpha
    )

    private fun maskGap(key: ByteArray, gapBitOffset: Int, gapBits: Int, fillBit: Int = 0): ByteArray {
        val masked = key.copyOf()
        for (i in 0 until gapBits) {
            Bits.set(masked, gapBitOffset + i, fillBit)
        }
        return masked
    }

    private fun flipBit(data: ByteArray, bitIndex: Int): ByteArray {
        val out = data.copyOf()
        Bits.set(out, bitIndex, 1 - Bits.get(out, bitIndex))
        return out
    }

    @Test
    fun sha256_page10AndPage14_oneAndTwoSteps() {
        val chain = testChain(HashFunction.SHA_256)
        val subframe = Gst(1251, 277290)
        val secretBytes = Bits.fromHex("A1B2C3D4E5F60718293A4B5C6D7E8F90")
        val fullKey = TeslaKey(secretBytes, chain, subframe)

        for (steps in 1..2) {
            val target = fullKey.derive(steps)
            for (gapOffset in listOf(0, 112)) {
                for (fillBit in listOf(0, 1)) {
                    val known = maskGap(secretBytes, gapOffset, 16, fillBit)
                    val knownBefore = known.copyOf()
                    val found = TeslaKey.completeMissing16Bits(
                        knownKey = known,
                        gapBitOffset = gapOffset,
                        gapBits = 16,
                        chain = chain,
                        subframe = subframe,
                        target = target
                    )
                    assertNotNull("steps=$steps gapOffset=$gapOffset fill=$fillBit", found)
                    assertArrayEquals(secretBytes, found!!.data)
                    assertEquals(subframe, found.gstSubframe)
                    assertEquals(chain, found.chain)
                    assertTrue(target.authenticates(found))
                    // Caller buffer must not be mutated
                    assertArrayEquals(knownBefore, known)
                }
            }
        }
    }

    @Test
    fun sha256_nonByteAlignedGaps_oneTwoAndThreeByteSpans() {
        val chain = testChain(HashFunction.SHA_256)
        val subframe = Gst(1251, 277320)
        val secretBytes = Bits.fromHex("5A3C9E17B482D60F71E3A94C28D56B81")
        val fullKey = TeslaKey(secretBytes, chain, subframe)
        val target1 = fullKey.derive(1)
        val target2 = fullKey.derive(2)

        // (gapBitOffset, gapBits): 1-byte span, 2-byte non-aligned span, 3-byte span, single bit
        val cases = listOf(
            2 to 4,
            4 to 12,
            7 to 16,
            127 to 1
        )
        for ((offset, bits) in cases) {
            val knownZero = maskGap(secretBytes, offset, bits, fillBit = 0)
            val knownOnes = maskGap(secretBytes, offset, bits, fillBit = 1)

            val found1 = TeslaKey.completeMissing16Bits(
                knownZero, offset, bits, chain, subframe, target1
            )
            assertNotNull("1-step offset=$offset bits=$bits", found1)
            assertArrayEquals(secretBytes, found1!!.data)

            val found2 = TeslaKey.completeMissing16Bits(
                knownOnes, offset, bits, chain, subframe, target2
            )
            assertNotNull("2-step offset=$offset bits=$bits", found2)
            assertArrayEquals(secretBytes, found2!!.data)
        }
    }

    @Test
    fun sha256_boundaryCandidateValues_zeroAndMax() {
        val chain = testChain(HashFunction.SHA_256)
        val subframe = Gst(1251, 277350)

        val zeroGapBytes = Bits.fromHex("0000112233445566778899AABBCC0000")
        val zeroKey = TeslaKey(zeroGapBytes, chain, subframe)
        val zeroTarget = zeroKey.derive(1)
        for (offset in listOf(0, 112)) {
            val known = maskGap(zeroGapBytes, offset, 16, fillBit = 1)
            val found = TeslaKey.completeMissing16Bits(known, offset, 16, chain, subframe, zeroTarget)
            assertNotNull(found)
            assertArrayEquals(zeroGapBytes, found!!.data)
        }

        val maxGapBytes = Bits.fromHex("FFFF112233445566778899AABBCCFFFF")
        val maxKey = TeslaKey(maxGapBytes, chain, subframe)
        val maxTarget = maxKey.derive(1)
        for (offset in listOf(0, 112)) {
            val known = maskGap(maxGapBytes, offset, 16, fillBit = 0)
            val found = TeslaKey.completeMissing16Bits(known, offset, 16, chain, subframe, maxTarget)
            assertNotNull(found)
            assertArrayEquals(maxGapBytes, found!!.data)
        }
    }

    @Test
    fun sha256_weekRollover_oneAndTwoSteps() {
        val chain = testChain(HashFunction.SHA_256)
        val subframe = Gst(1252, 0)
        val secretBytes = Bits.fromHex("DEADBEEF0123456789ABCDEF10203040")
        val fullKey = TeslaKey(secretBytes, chain, subframe)

        for (steps in 1..2) {
            val target = fullKey.derive(steps)
            val known = maskGap(secretBytes, 112, 16)
            val found = TeslaKey.completeMissing16Bits(known, 112, 16, chain, subframe, target)
            assertNotNull("week rollover steps=$steps", found)
            assertArrayEquals(secretBytes, found!!.data)
            assertTrue(target.authenticates(found))
        }
    }

    @Test
    fun sha3_256_alignedAndNonAligned_oneAndTwoSteps() {
        val chain = testChain(HashFunction.SHA3_256)
        val subframe = Gst(1251, 277380)
        val secretBytes = Bits.fromHex("0F1E2D3C4B5A69788796A5B4C3D2E1F0")
        val fullKey = TeslaKey(secretBytes, chain, subframe)
        val target1 = fullKey.derive(1)
        val target2 = fullKey.derive(2)

        // Page 10 (offset 0, 16 bits) - 1 step
        val foundP10 = TeslaKey.completeMissing16Bits(
            maskGap(secretBytes, 0, 16), 0, 16, chain, subframe, target1
        )
        assertNotNull(foundP10)
        assertArrayEquals(secretBytes, foundP10!!.data)
        assertTrue(target1.authenticates(foundP10))

        // Page 14 (offset 112, 16 bits) - 2 steps
        val foundP14 = TeslaKey.completeMissing16Bits(
            maskGap(secretBytes, 112, 16), 112, 16, chain, subframe, target2
        )
        assertNotNull(foundP14)
        assertArrayEquals(secretBytes, foundP14!!.data)
        assertTrue(target2.authenticates(foundP14))

        // Non-byte-aligned (offset 4, 12 bits) - 2 steps
        val foundUnaligned = TeslaKey.completeMissing16Bits(
            maskGap(secretBytes, 4, 12, fillBit = 1), 4, 12, chain, subframe, target2
        )
        assertNotNull(foundUnaligned)
        assertArrayEquals(secretBytes, foundUnaligned!!.data)

        // Corrupted known bit returns null
        val corrupted = flipBit(maskGap(secretBytes, 112, 16), 40)
        assertNull(TeslaKey.completeMissing16Bits(corrupted, 112, 16, chain, subframe, target1))
    }

    @Test
    fun realKeysFromConfiguration1_recoveredForPage10Page14AndUnaligned() {
        val verifiedKeys = mutableListOf<StoredTeslaKey>()
        val engine = OsnmaEngine(
            merkleRoot = Bits.fromHex(TestVectors.MERKLE_ROOT_1),
            initialKeys = listOf(TestVectors.publicKey1()),
            listener = object : OsnmaEngine.Listener {
                override fun onTeslaKeyVerified(key: StoredTeslaKey) {
                    verifiedKeys.add(key)
                }
            }
        )
        for (p in TestVectors.configuration1()) {
            assertTrue(engine.feedPage(p.svn, p.gst, p.page))
        }
        assertTrue("Expected at least 3 verified keys, got ${verifiedKeys.size}", verifiedKeys.size >= 3)

        val newestStored = verifiedKeys[verifiedKeys.size - 1]
        val prev1Stored = verifiedKeys[verifiedKeys.size - 2]
        val prev2Stored = verifiedKeys[verifiedKeys.size - 3]
        assertEquals(1, newestStored.gstSubframe.subframesSince(prev1Stored.gstSubframe))
        assertEquals(2, newestStored.gstSubframe.subframesSince(prev2Stored.gstSubframe))

        val chain = newestStored.chain
        assertEquals(16, chain.keySizeBytes)
        val subframe = newestStored.gstSubframe
        val prev1 = TeslaKey(prev1Stored.key, prev1Stored.chain, prev1Stored.gstSubframe)
        val prev2 = TeslaKey(prev2Stored.key, prev2Stored.chain, prev2Stored.gstSubframe)

        // Recover newest real key across 1-step and 2-step gaps for page 10, page 14, and unaligned
        for ((target, label) in listOf(prev1 to "1-step", prev2 to "2-step")) {
            for ((offset, bits) in listOf(0 to 16, 112 to 16, 4 to 12)) {
                val known = maskGap(newestStored.key, offset, bits)
                val recovered = TeslaKey.completeMissing16Bits(
                    knownKey = known,
                    gapBitOffset = offset,
                    gapBits = bits,
                    chain = chain,
                    subframe = subframe,
                    target = target
                )
                assertNotNull("$label offset=$offset bits=$bits", recovered)
                assertArrayEquals(newestStored.key, recovered!!.data)
                assertEquals(subframe, recovered.gstSubframe)
                assertTrue(target.authenticates(recovered))
            }
        }

        // Flipping a single known bit prevents recovery
        val corrupted = flipBit(maskGap(newestStored.key, 112, 16), 40)
        assertNull(TeslaKey.completeMissing16Bits(corrupted, 112, 16, chain, subframe, prev1))
    }

    @Test
    fun rejectionCases_returnNull() {
        val chain = testChain(HashFunction.SHA_256)
        val subframe = Gst(1251, 277440)
        val secretBytes = Bits.fromHex("112233445566778899AABBCCDDEEFF00")
        val fullKey = TeslaKey(secretBytes, chain, subframe)
        val target1 = fullKey.derive(1)
        val target3 = fullKey.derive(3)
        val knownP14 = maskGap(secretBytes, 112, 16)

        // steps == 0 (same subframe as target)
        assertNull(TeslaKey.completeMissing16Bits(knownP14, 112, 16, chain, target1.gstSubframe, target1))

        // negative steps (subframe earlier than target)
        assertNull(
            TeslaKey.completeMissing16Bits(
                knownP14, 112, 16, chain, target1.gstSubframe.addSubframes(-1), target1
            )
        )

        // steps == 3 (> KEY_SEARCH_MAX_STEPS)
        assertNull(TeslaKey.completeMissing16Bits(knownP14, 112, 16, chain, subframe, target3))

        // gapBits == 0 and gapBits == 17 (> KEY_SEARCH_MAX_BITS)
        assertNull(TeslaKey.completeMissing16Bits(secretBytes, 0, 0, chain, subframe, target1))
        assertNull(TeslaKey.completeMissing16Bits(knownP14, 0, 17, chain, subframe, target1))

        // Invalid gapBitOffset / out-of-bounds gap
        assertNull(TeslaKey.completeMissing16Bits(knownP14, -1, 16, chain, subframe, target1))
        assertNull(TeslaKey.completeMissing16Bits(knownP14, 113, 16, chain, subframe, target1))

        // Wrong knownKey length
        assertNull(TeslaKey.completeMissing16Bits(ByteArray(15), 0, 16, chain, subframe, target1))

        // Non-subframe GST
        assertNull(
            TeslaKey.completeMissing16Bits(
                knownP14, 112, 16, chain, subframe.addSeconds(2), target1
            )
        )

        // Wrong chain (different chainId / alpha / hashFunction)
        val otherChainId = testChain(chainId = 2)
        assertNull(TeslaKey.completeMissing16Bits(knownP14, 112, 16, otherChainId, subframe, target1))
        val otherAlpha = testChain(alpha = 0x111111111111L)
        assertNull(TeslaKey.completeMissing16Bits(knownP14, 112, 16, otherAlpha, subframe, target1))
        val otherHash = testChain(hashFunction = HashFunction.SHA3_256)
        assertNull(TeslaKey.completeMissing16Bits(knownP14, 112, 16, otherHash, subframe, target1))

        // 1 flipped known bit (byte-aligned and non-byte-aligned)
        val flippedAligned = flipBit(knownP14, 40)
        assertNull(TeslaKey.completeMissing16Bits(flippedAligned, 112, 16, chain, subframe, target1))
        val flippedUnaligned = flipBit(maskGap(secretBytes, 4, 12), 64)
        assertNull(TeslaKey.completeMissing16Bits(flippedUnaligned, 4, 12, chain, subframe, target1))
    }

    @Test
    fun performance_worstCase16BitSearch_sha256AndSha3WithinBudget() {
        val subframe = Gst(1251, 277500)
        // Missing page 14 bits are 0xFFFF so the loop must inspect all 65,536 candidates
        val secretBytes = Bits.fromHex("102030405060708090A0B0C0D0E0FFFF")
        val known = maskGap(secretBytes, 112, 16)

        for (hash in listOf(HashFunction.SHA_256, HashFunction.SHA3_256)) {
            val chain = testChain(hash)
            val fullKey = TeslaKey(secretBytes, chain, subframe)
            val target1 = fullKey.derive(1)
            val target2 = fullKey.derive(2)

            // Warm up JIT
            assertNotNull(TeslaKey.completeMissing16Bits(known, 112, 16, chain, subframe, target1))

            val start1 = System.nanoTime()
            val found1 = TeslaKey.completeMissing16Bits(known, 112, 16, chain, subframe, target1)
            val elapsed1Ms = (System.nanoTime() - start1) / 1_000_000L
            assertNotNull(found1)
            assertArrayEquals(secretBytes, found1!!.data)
            assertTrue(
                "1-step 16-bit $hash search took ${elapsed1Ms}ms (expected < 5000ms)",
                elapsed1Ms < 5000L
            )

            val start2 = System.nanoTime()
            val found2 = TeslaKey.completeMissing16Bits(known, 112, 16, chain, subframe, target2)
            val elapsed2Ms = (System.nanoTime() - start2) / 1_000_000L
            assertNotNull(found2)
            assertArrayEquals(secretBytes, found2!!.data)
            assertTrue(
                "2-step 16-bit $hash search took ${elapsed2Ms}ms (expected < 5000ms)",
                elapsed2Ms < 5000L
            )
        }
    }

    private fun flipPage12MackBit(page: InavPage): InavPage {
        val bits = page.toByteArray()
        // OSNMA starts at bit 132 (8 HKROOT + 32 MACK); flip a bit inside the 32-bit MACK slice
        val bit = 144
        Bits.set(bits, bit, 1 - Bits.get(bits, bit))
        val crc = Crc24q.compute(bits, 0, 196)
        Bits.write(bits, 196, 24, crc.toLong())
        val tampered = InavPage.fromAndroid(bits)!!
        assertTrue(tampered.crcOk)
        return tampered
    }

    @Test
    fun engine_keySearchRecoversMissingPage10AndPage14AtOneAndTwoSteps() {
        val allPages = TestVectors.configuration1()
        val verifiedSubframes = mutableListOf<Gst>()
        val probe = OsnmaEngine(
            Bits.fromHex(TestVectors.MERKLE_ROOT_1),
            listOf(TestVectors.publicKey1()),
            listener = object : OsnmaEngine.Listener {
                override fun onTeslaKeyVerified(key: StoredTeslaKey) {
                    verifiedSubframes.add(key.gstSubframe)
                }
            },
            config = OsnmaConfig.BASELINE
        )
        allPages.forEach { probe.feedPage(it.svn, it.gst, it.page) }
        assertTrue("Need at least 6 verified key subframes", verifiedSubframes.size >= 6)

        val keySearchOnly = OsnmaConfig.BASELINE.copy(teslaKeySearch = true)

        // 1-step gap: strip page 10 or page 14 across ALL satellites on the final subframe of a prefix
        val targetSf1 = verifiedSubframes[4]
        val prefix1 = allPages.filter { it.gst.subframe() <= targetSf1 }
        for (strippedPage in listOf(10, 14)) {
            val engine = OsnmaEngine(
                Bits.fromHex(TestVectors.MERKLE_ROOT_1),
                listOf(TestVectors.publicKey1()),
                config = keySearchOnly
            )
            val baseline = OsnmaEngine(
                Bits.fromHex(TestVectors.MERKLE_ROOT_1),
                listOf(TestVectors.publicKey1()),
                config = OsnmaConfig.BASELINE
            )
            for (p in prefix1) {
                if (p.gst.subframe() == targetSf1 && SubframeLayout.pageOf(p.gst) == strippedPage) {
                    continue
                }
                engine.feedPage(p.svn, p.gst, p.page)
                baseline.feedPage(p.svn, p.gst, p.page)
            }
            engine.flushSubframe()
            baseline.flushSubframe()

            assertEquals(
                "1-step strippedPage=$strippedPage",
                1,
                engine.optimizationStatistics.teslaKeysSearched
            )
            assertEquals(targetSf1, engine.status().teslaKey!!.gstSubframe)
            assertEquals(0, engine.statistics.teslaKeysFailed)
            assertEquals(0, engine.statistics.tagsFailed)
            assertTrue(
                "TESLA key search should verify more tags than baseline for strippedPage=$strippedPage",
                engine.statistics.tagsOk > baseline.statistics.tagsOk
            )
            assertEquals(0, baseline.optimizationStatistics.teslaKeysSearched)
            assertEquals(targetSf1.addSubframes(-1), baseline.status().teslaKey!!.gstSubframe)
        }

        // 2-step gap: strip page 12 (32 bits, unsearchable) on targetSf2 - 1 and page 14 on targetSf2
        val targetSf2 = verifiedSubframes[5]
        val skippedSf = targetSf2.addSubframes(-1)
        val prefix2 = allPages.filter { it.gst.subframe() <= targetSf2 }
        val engine2 = OsnmaEngine(
            Bits.fromHex(TestVectors.MERKLE_ROOT_1),
            listOf(TestVectors.publicKey1()),
            config = keySearchOnly
        )
        val baseline2 = OsnmaEngine(
            Bits.fromHex(TestVectors.MERKLE_ROOT_1),
            listOf(TestVectors.publicKey1()),
            config = OsnmaConfig.BASELINE
        )
        for (p in prefix2) {
            val sf = p.gst.subframe()
            val pageIdx = SubframeLayout.pageOf(p.gst)
            if (sf == skippedSf && pageIdx == 12) continue
            if (sf == targetSf2 && pageIdx == 14) continue
            engine2.feedPage(p.svn, p.gst, p.page)
            baseline2.feedPage(p.svn, p.gst, p.page)
        }
        engine2.flushSubframe()
        baseline2.flushSubframe()

        assertEquals(1, engine2.optimizationStatistics.teslaKeysSearched)
        assertEquals(targetSf2, engine2.status().teslaKey!!.gstSubframe)
        assertEquals(0, engine2.statistics.teslaKeysFailed)
        assertEquals(0, engine2.statistics.tagsFailed)
        assertTrue(engine2.statistics.tagsOk > baseline2.statistics.tagsOk)
        assertEquals(targetSf2.addSubframes(-2), baseline2.status().teslaKey!!.gstSubframe)
    }

    @Test
    fun engine_keySearchDoesNotRunAtThreeStepsAndMissDoesNotIncrementFailed() {
        val allPages = TestVectors.configuration1()
        val verifiedSubframes = mutableListOf<Gst>()
        val probe = OsnmaEngine(
            Bits.fromHex(TestVectors.MERKLE_ROOT_1),
            listOf(TestVectors.publicKey1()),
            listener = object : OsnmaEngine.Listener {
                override fun onTeslaKeyVerified(key: StoredTeslaKey) {
                    verifiedSubframes.add(key.gstSubframe)
                }
            },
            config = OsnmaConfig.BASELINE
        )
        allPages.forEach { probe.feedPage(it.svn, it.gst, it.page) }
        assertTrue(verifiedSubframes.size >= 6)

        val keySearchOnly = OsnmaConfig.BASELINE.copy(teslaKeySearch = true)

        // 3-step gap: drop page 12 on sf-2 and sf-1, drop page 14 on sf -> NOT searched
        val targetSf = verifiedSubframes[5]
        val prefix = allPages.filter { it.gst.subframe() <= targetSf }
        val engine3 = OsnmaEngine(
            Bits.fromHex(TestVectors.MERKLE_ROOT_1),
            listOf(TestVectors.publicKey1()),
            config = keySearchOnly
        )
        for (p in prefix) {
            val sf = p.gst.subframe()
            val pageIdx = SubframeLayout.pageOf(p.gst)
            if ((sf == targetSf.addSubframes(-2) || sf == targetSf.addSubframes(-1)) && pageIdx == 12) {
                continue
            }
            if (sf == targetSf && pageIdx == 14) continue
            engine3.feedPage(p.svn, p.gst, p.page)
        }
        engine3.flushSubframe()
        assertEquals(0, engine3.optimizationStatistics.teslaKeysSearched)
        assertEquals(0, engine3.statistics.teslaKeysFailed)
        assertEquals(targetSf.addSubframes(-3), engine3.status().teslaKey!!.gstSubframe)

        // Corrupted known key bit + missing page 14 -> search misses without counting teslaKeysFailed
        val targetMiss = verifiedSubframes[4]
        val prefixMiss = allPages.filter { it.gst.subframe() <= targetMiss }
        val engineMiss = OsnmaEngine(
            Bits.fromHex(TestVectors.MERKLE_ROOT_1),
            listOf(TestVectors.publicKey1()),
            config = keySearchOnly
        )
        for (p in prefixMiss) {
            val sf = p.gst.subframe()
            val pageIdx = SubframeLayout.pageOf(p.gst)
            if (sf == targetMiss && pageIdx == 14) continue
            val pageToFeed = if (sf == targetMiss && pageIdx == 12) {
                flipPage12MackBit(p.page)
            } else {
                p.page
            }
            engineMiss.feedPage(p.svn, p.gst, pageToFeed)
        }
        engineMiss.flushSubframe()
        assertEquals(0, engineMiss.optimizationStatistics.teslaKeysSearched)
        assertEquals(0, engineMiss.statistics.teslaKeysFailed)
        assertEquals(0, engineMiss.statistics.tagsFailed)
    }

    @Test
    fun engine_outOfOrderPageDeliveryAcrossSubframeBoundary_avoidsWastedSearch() {
        val allPages = TestVectors.configuration1()
        val verifiedSubframes = mutableListOf<Gst>()
        val probe = OsnmaEngine(
            Bits.fromHex(TestVectors.MERKLE_ROOT_1),
            listOf(TestVectors.publicKey1()),
            listener = object : OsnmaEngine.Listener {
                override fun onTeslaKeyVerified(key: StoredTeslaKey) {
                    verifiedSubframes.add(key.gstSubframe)
                }
            },
            config = OsnmaConfig.BASELINE
        )
        allPages.forEach { probe.feedPage(it.svn, it.gst, it.page) }
        val targetSf = verifiedSubframes[4]
        val nextSf = targetSf.addSubframes(1)
        val keySearchOnly = OsnmaConfig.BASELINE.copy(teslaKeySearch = true)

        // 1) Satellite A delivers pages 0..2 of S+1 before Satellite B delivers page 14 of S:
        //    S must NOT be flushed yet, so late page 14 verifies directly with 0 key searches.
        val jitterEngine = OsnmaEngine(
            Bits.fromHex(TestVectors.MERKLE_ROOT_1),
            listOf(TestVectors.publicKey1()),
            config = keySearchOnly
        )
        val latePage14 = allPages.first {
            it.gst.subframe() == targetSf && SubframeLayout.pageOf(it.gst) == 14 && !it.page.osnmaEmpty
        }
        val nextSfEarly = allPages.filter {
            it.gst.subframe() == nextSf && SubframeLayout.pageOf(it.gst) in 0..2 && !it.page.osnmaEmpty
        }
        assertTrue(nextSfEarly.isNotEmpty())
        for (p in allPages) {
            val sf = p.gst.subframe()
            if (sf > targetSf) break
            if (sf == targetSf && SubframeLayout.pageOf(p.gst) == 14) continue
            jitterEngine.feedPage(p.svn, p.gst, p.page)
        }
        // Feed pages 0..2 of S+1 before late page 14 of S
        nextSfEarly.forEach { jitterEngine.feedPage(it.svn, it.gst, it.page) }
        assertEquals(0, jitterEngine.optimizationStatistics.teslaKeysSearched)
        assertEquals(targetSf.addSubframes(-1), jitterEngine.status().teslaKey!!.gstSubframe)

        // Late page 14 of S arrives -> key verifies directly without triggering 16-bit search
        jitterEngine.feedPage(latePage14.svn, latePage14.gst, latePage14.page)
        assertEquals(0, jitterEngine.optimizationStatistics.teslaKeysSearched)
        assertEquals(targetSf, jitterEngine.status().teslaKey!!.gstSubframe)
        assertEquals(0, jitterEngine.statistics.teslaKeysFailed)

        // 2) When page 14 of S is genuinely missing, advancing S+1 to page 3 flushes S and
        //    recovers the key automatically without calling flushSubframe().
        val flushEngine = OsnmaEngine(
            Bits.fromHex(TestVectors.MERKLE_ROOT_1),
            listOf(TestVectors.publicKey1()),
            config = keySearchOnly
        )
        for (p in allPages) {
            val sf = p.gst.subframe()
            if (sf > nextSf) break
            if (sf == targetSf && SubframeLayout.pageOf(p.gst) == 14) continue
            if (sf == nextSf && SubframeLayout.pageOf(p.gst) > 3) break
            flushEngine.feedPage(p.svn, p.gst, p.page)
        }
        assertEquals(1, flushEngine.optimizationStatistics.teslaKeysSearched)
        assertEquals(targetSf, flushEngine.status().teslaKey!!.gstSubframe)
        assertEquals(0, flushEngine.statistics.teslaKeysFailed)
    }

    private fun buildSyntheticOsnmaPage(hkrootByte: Byte, mackWord: ByteArray): InavPage {
        val bits = ByteArray(InavPage.SIZE_BYTES)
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

    @Test
    fun engine_non40BitTagLayouts_ts20Searches4BitGapAndTs28Skips32BitPages() {
        val sf0 = Gst(1400, 0)
        val sf1 = Gst(1400, 30)
        val nmaHeader = ((NmaStatus.OPERATIONAL.ordinal shl 6) or (1 shl 4) or
            (Cpks.NOMINAL.ordinal shl 1)).toByte()
        val keySearchOnly = OsnmaConfig.BASELINE.copy(teslaKeySearch = true)

        fun feedKeySubframe(chain: TeslaChain, dropPage: Int): OsnmaEngine {
            val k1 = TeslaKey(Bits.fromHex("A1B2C3D4E5F60718293A4B5C6D7E8F90"), chain, sf1)
            val k0 = k1.previous()
            val mack = ByteArray(SubframeLayout.MACK_BYTES)
            Bits.copy(k1.data, 0, mack, chain.keyOffsetBits, chain.keySizeBits)
            val engine = OsnmaEngine(
                merkleRoot = null,
                storedKey = k0.toStored(),
                config = keySearchOnly
            )
            for (p in 0 until SubframeLayout.PAGES) {
                if (p == dropPage) continue
                val hdr = if (p == 0) nmaHeader else 0
                engine.feedPage(
                    1,
                    sf1.addSeconds(1 + 2 * p),
                    buildSyntheticOsnmaPage(hdr, mack.copyOfRange(p * 4, p * 4 + 4))
                )
            }
            engine.flushSubframe()
            return engine
        }

        // TS=20, KS=128: key sits at bits 324..451 -> page 10 has 28 bits (>16, skipped),
        // page 14 has 4 bits (<=16, searched and recovered)
        val chainTs20 = TeslaChain(
            chainId = 1,
            hashFunction = HashFunction.SHA_256,
            macFunction = MacFunction.HMAC_SHA_256,
            keySizeBytes = 16,
            tagSizeBits = 20,
            macLookupTable = 28,
            alpha = 0x112233445566L
        )
        assertEquals(324, chainTs20.keyOffsetBits)
        assertEquals(10, chainTs20.keyFirstPage)
        assertEquals(14, chainTs20.keyLastPage)

        val ts20Drop14 = feedKeySubframe(chainTs20, dropPage = 14)
        assertEquals(1, ts20Drop14.optimizationStatistics.teslaKeysSearched)
        assertEquals(sf1, ts20Drop14.status().teslaKey!!.gstSubframe)
        assertEquals(0, ts20Drop14.statistics.teslaKeysFailed)

        val ts20Drop10 = feedKeySubframe(chainTs20, dropPage = 10)
        assertEquals(0, ts20Drop10.optimizationStatistics.teslaKeysSearched)
        assertEquals(sf0, ts20Drop10.status().teslaKey!!.gstSubframe)
        assertEquals(0, ts20Drop10.statistics.teslaKeysFailed)

        // TS=28, KS=128: key sits at bits 352..479 -> pages 11..14 each carry 32 bits (>16),
        // so dropping any single key page must skip search cleanly
        val chainTs28 = TeslaChain(
            chainId = 1,
            hashFunction = HashFunction.SHA_256,
            macFunction = MacFunction.HMAC_SHA_256,
            keySizeBytes = 16,
            tagSizeBits = 28,
            macLookupTable = 27,
            alpha = 0x112233445566L
        )
        assertEquals(352, chainTs28.keyOffsetBits)
        assertEquals(11, chainTs28.keyFirstPage)
        assertEquals(14, chainTs28.keyLastPage)

        for (dropPage in 11..14) {
            val engine = feedKeySubframe(chainTs28, dropPage = dropPage)
            assertEquals("TS=28 dropPage=$dropPage", 0, engine.optimizationStatistics.teslaKeysSearched)
            assertEquals("TS=28 dropPage=$dropPage", sf0, engine.status().teslaKey!!.gstSubframe)
            assertEquals(0, engine.statistics.teslaKeysFailed)
        }
    }
}
