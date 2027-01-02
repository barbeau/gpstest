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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReedSolomonCedTest {

    private data class RealVectorGroup(
        val name: String,
        val svn: Int,
        val gst: Gst,
        val fullIod: Int,
        val words: Map<Int, ByteArray>
    )

    private fun hex(s: String) = Bits.fromHex(s)

    private fun byteArrayOfInts(vararg values: Int): ByteArray =
        ByteArray(values.size) { values[it].toByte() }

    // Official Galileo OS SIS ICD Annex B example (rs_code_vector_example.csv, 58 info + 60 parity)
    private val icdCodeVectorGalileo: ByteArray = byteArrayOfInts(
        // Information vector (58 bytes)
        147, 109, 66, 23, 234, 140, 74, 234, 49, 89, 241, 253, 169, 161, 89, 93,
        75, 142, 83, 102, 98, 218, 14, 197, 155, 151, 43, 181, 9, 163, 142, 111,
        8, 118, 21, 47, 135, 139, 108, 215, 51, 147, 185, 52, 17, 151, 97, 102,
        238, 71, 83, 114, 47, 80, 67, 199, 215, 162,
        // Parity vector (60 bytes)
        238, 77, 12, 72, 235, 21, 148, 213, 230, 54, 183, 82, 49, 104, 12, 228,
        150, 157, 220, 112, 236, 187, 63, 31, 175, 47, 210, 164, 17, 104, 98, 46,
        252, 165, 194, 57, 26, 213, 14, 133, 176, 148, 34, 9, 167, 43, 204, 198,
        25, 164, 233, 55, 153, 31, 237, 84, 212, 76, 137, 242
    )

    // Real Galileo WT 1-4 + WT 17-20 vector from OSNMA-optimizations rs_aux.py (fullIod=104, iod2=0)
    private val rsAuxGroup = RealVectorGroup(
        name = "rs_aux",
        svn = 1,
        gst = Gst(1260, 1000),
        fullIod = 104,
        words = mapOf(
            1 to hex("0468384300F9D51000283CD2A8134A1F"),
            2 to hex("08680900A19727244C7F94321021F501"),
            3 to hex("0C68FFC01025A3F3FF0E4C1852F0776B"),
            4 to hex("106814007C000CE1009A5D85A000FE01"),
            17 to hex("46C882C3D91575048E05EB3A0E8A3EB5"),
            18 to hex("4B4C2DAEDFD30517EF41A79B281F5E4A"),
            19 to hex("4F6CEB3CC7334FB27753CE6B5974E501"),
            20 to hex("518C37D37A45F64E1767DEFF5DE81321")
        )
    )

    // Real recording from OSNMA-optimizations open_sky_inav.sbf (SVID 3, fullIod=127, iod2=3)
    private val openSkySvid3Group = RealVectorGroup(
        name = "open_sky_svid3",
        svn = 3,
        gst = Gst(1269, 313200),
        fullIod = 127,
        words = mapOf(
            1 to hex("047F4FD84C5CBA90008267E6A81335EB"),
            2 to hex("087F1D25C80A271D6F132F49588CFC91"),
            3 to hex("0C7FFFBFDE2704F86C0B861BC9F62C6B"),
            4 to hex("107F0C004FFFD53F6FFD554DBFFF4601"),
            17 to hex("47B780B5ED945796A4C8D44E90160087"),
            18 to hex("494BFED7FAF2774AAAD04351B98D458E"),
            19 to hex("4C17FAE68107B656688B79CB15B06D26"),
            20 to hex("536F5430941519D1BC79564E185A8E60")
        )
    )

    // Real recording from OSNMA-optimizations walk_atomium_inav.sbf (SVID 5, fullIod=65, iod2=1)
    private val walkAtomiumSvid5Group = RealVectorGroup(
        name = "walk_atomium_svid5",
        svn = 5,
        gst = Gst(1267, 39791),
        fullIod = 65,
        words = mapOf(
            1 to hex("04410A2B9D6A2270003E07EEA8138583"),
            2 to hex("0841274BB8A7271A1713550BCF8D0749"),
            3 to hex("0C41FFC3C32300F709135D117EF4726B"),
            4 to hex("1041140028006C28A099E82BE0010601"),
            17 to hex("4721820B7629AF82E21DA60F7947278E"),
            18 to hex("4B494630C4B7BCDB2145E69445C1DEF2"),
            19 to hex("4C85DA34507D69FCC36A79C428ECE061"),
            20 to hex("52D55F852E65F2F2D5833893E6CEA8CF")
        )
    )

    // Real recording from walk_atomium_inav.sbf (SVID 34, fullIod=61, iod2=1 - same iod2 as SVID 5)
    private val walkAtomiumSvid34Group = RealVectorGroup(
        name = "walk_atomium_svid34",
        svn = 34,
        gst = Gst(1267, 39791),
        fullIod = 61,
        words = mapOf(
            1 to hex("043D098B625D7DB80082308EA8136CCF"),
            2 to hex("083DD1E96E9328BACDBE8E54A4D709DD"),
            3 to hex("0C3DFFC35F1BDC085F075E23700A836B"),
            4 to hex("103D88004BFFF0262FFD56045FFF6D01"),
            17 to hex("4521DDACEA0BDC30F79D66FD6977043B"),
            18 to hex("4981EB1331B9E1FA1CB856B577B8EF39"),
            19 to hex("4D11DFF0FFEFB4D4B26737F79CB14419"),
            20 to hex("5351475594E9FCB229D740991FB9C41E")
        )
    )

    // Real Android capture from pixel10proxl_gal_inav.txt (SVID 3, fullIod=58, iod2=2)
    private val pixel10Svid3Group = RealVectorGroup(
        name = "pixel10proxl_svid3",
        svn = 3,
        gst = Gst(1360, 100000),
        fullIod = 58,
        words = mapOf(
            1 to hex("043A6C490D50B50C0105758EA813450F"),
            2 to hex("083A287912FA2784716D2E1F31A907A9"),
            3 to hex("0C3AFFBFA4261EFFA606F62235FF5A6B"),
            4 to hex("103A0FFFE3FFE1B12FFE60B29FFF7001"),
            17 to hex("467E964992730DABAA0051F49DA34095"),
            18 to hex("49A26358CBD8532CE480DC375A9283EC"),
            19 to hex("4C06A2F40409ACFAB413B0CD1AA9815B"),
            20 to hex("525EFD3F027EBD15F17BD877B9EBAC93")
        )
    )

    @Test
    fun gf256_fieldAxioms() {
        assertEquals(-1, Gf256.log[0])
        assertEquals(1, Gf256.exp[0])
        assertEquals(2, Gf256.exp[1])
        assertEquals(1, Gf256.exp[255])

        // Multiplicative group order is 255 and div is exact inverse of mul
        for (a in 1..255) {
            assertEquals(a, Gf256.exp[Gf256.log[a]])
            assertEquals(0, Gf256.mul(a, 0))
            assertEquals(0, Gf256.mul(0, a))
            assertEquals(0, Gf256.div(0, a))
            val inv = Gf256.div(1, a)
            assertEquals(1, Gf256.mul(a, inv))
            assertEquals(a, Gf256.div(1, inv))
        }

        // Polynomial multiplication and evaluation consistency: (a * b)(x) == a(x) * b(x)
        val p = intArrayOf(0x05, 0x13, 0xA4)
        val q = intArrayOf(0x01, 0x7F, 0x09, 0xC2)
        val pq = Gf256.polyMul(p, q)
        for (x in intArrayOf(0, 1, 2, 0x55, 0xFE, 0xFF)) {
            assertEquals(
                Gf256.mul(Gf256.polyEval(p, x), Gf256.polyEval(q, x)),
                Gf256.polyEval(pq, x)
            )
        }
    }

    @Test
    fun icdAnnexB_syndromesAndErasureRecoveryUpTo60Bytes() {
        val stdCodeword = ReedSolomonCedStore.swapCodeVectorFormat(icdCodeVectorGalileo)
        assertTrue(Rs255_195ErasureDecoder.verifySyndromes(stdCodeword))

        // 0 erasures returns identical codeword
        val decoded0 = Rs255_195ErasureDecoder.decode(stdCodeword, intArrayOf())
        assertNotNull(decoded0)
        assertArrayEquals(stdCodeword, decoded0)

        // Erase all 58 info bytes (in standard order: 0..57) with garbage values left in buffer
        val infoErasures = IntArray(58) { it }
        val erasedInfo = stdCodeword.copyOf()
        for (e in infoErasures) erasedInfo[e] = 0x5A
        val decodedInfo = Rs255_195ErasureDecoder.decode(erasedInfo, infoErasures)
        assertNotNull(decodedInfo)
        assertArrayEquals(stdCodeword, decodedInfo)

        // Erase maximum 60 bytes spanning both halves (0..29 and 88..117)
        val maxErasures = IntArray(60) { i -> if (i < 30) i else 88 + (i - 30) }
        val erasedMax = stdCodeword.copyOf()
        for (e in maxErasures) erasedMax[e] = 0xFF.toByte()
        val decodedMax = Rs255_195ErasureDecoder.decode(erasedMax, maxErasures)
        assertNotNull(decodedMax)
        assertArrayEquals(stdCodeword, decodedMax)

        // Duplicate erasure indices are deduplicated cleanly
        val dupErasures = intArrayOf(0, 0, 5, 5, 117, 117)
        val erasedDup = stdCodeword.copyOf()
        for (e in dupErasures) erasedDup[e] = 0
        assertArrayEquals(stdCodeword, Rs255_195ErasureDecoder.decode(erasedDup, dupErasures))

        // 61 unique erasures exceed NSYM=60 and must return null
        val tooManyErasures = IntArray(61) { it }
        assertNull(Rs255_195ErasureDecoder.decode(stdCodeword, tooManyErasures))

        // Out-of-range erasure index returns null
        assertNull(Rs255_195ErasureDecoder.decode(stdCodeword, intArrayOf(-1)))
        assertNull(Rs255_195ErasureDecoder.decode(stdCodeword, intArrayOf(118)))

        // Non-zero syndrome with 0 erasures returns null
        val oneError = stdCodeword.copyOf()
        oneError[10] = (oneError[10].toInt() xor 0x01).toByte()
        assertFalse(Rs255_195ErasureDecoder.verifySyndromes(oneError))
        assertNull(Rs255_195ErasureDecoder.decode(oneError, intArrayOf()))

        // Un-erased byte corruption alongside valid erasures fails final syndrome check
        assertNull(Rs255_195ErasureDecoder.decode(oneError, intArrayOf(0, 1, 2, 3)))
    }

    @Test
    fun store_recoversAllRealVectorsFromRsWordsOnly() {
        val allGroups = listOf(
            rsAuxGroup,
            openSkySvid3Group,
            walkAtomiumSvid5Group,
            walkAtomiumSvid34Group,
            pixel10Svid3Group
        )
        for (group in allGroups) {
            val store = ReedSolomonCedStore()
            var t = group.gst
            // Supply only WT 17, 18, 19 -> 3 words total, must return empty
            for (wt in listOf(17, 18, 19)) {
                val res = store.feed(group.svn, t, group.words.getValue(wt))
                assertTrue("${group.name}: expected empty after WT $wt", res.isEmpty())
                t = t.addSeconds(2)
            }
            // Supply WT 20 -> 4 words total (57 erasures: WT 1 bytes 1..15 + WT 2..4 bytes 16..57)
            val recovered = store.feed(group.svn, t, group.words.getValue(20)).toMap()
            assertEquals("${group.name}: expected all 4 CED words", setOf(1, 2, 3, 4), recovered.keys)
            for (wt in 1..4) {
                assertArrayEquals(
                    "${group.name}: WT $wt mismatch",
                    group.words.getValue(wt),
                    recovered.getValue(wt)
                )
            }
            // Feeding any remaining WT 1..4 afterwards returns empty (already complete)
            assertTrue(store.feed(group.svn, t.addSeconds(2), group.words.getValue(1)).isEmpty())
        }
    }

    @Test
    fun store_recoversDroppingOneTwoThreeOrFourCedWords() {
        val group = rsAuxGroup
        val dropPatterns = listOf(
            // Drop 1 CED word
            listOf(1),
            listOf(2),
            listOf(3),
            listOf(4),
            // Drop 2 CED words
            listOf(1, 2),
            listOf(3, 4),
            listOf(1, 4),
            // Drop 3 CED words
            listOf(1, 2, 3),
            listOf(2, 3, 4),
            // Drop all 4 CED words
            listOf(1, 2, 3, 4)
        )

        for (dropped in dropPatterns) {
            val store = ReedSolomonCedStore()
            val presentCed = (1..4).filter { it !in dropped }
            val neededRs = (17..20).take(dropped.size)
            val sequence = presentCed + neededRs
            assertEquals(4, sequence.size)

            var t = group.gst
            for (i in 0 until 3) {
                assertTrue(
                    "Expected empty before 4th word for dropped=$dropped",
                    store.feed(group.svn, t, group.words.getValue(sequence[i])).isEmpty()
                )
                t = t.addSeconds(2)
            }
            val recovered = store.feed(group.svn, t, group.words.getValue(sequence[3])).toMap()
            assertEquals(
                "Expected exact dropped set $dropped to be recovered",
                dropped.toSet(),
                recovered.keys
            )
            for (wt in dropped) {
                assertArrayEquals(
                    "WT $wt mismatch for dropped=$dropped",
                    group.words.getValue(wt),
                    recovered.getValue(wt)
                )
            }
        }
    }

    @Test
    fun store_recoversWorstCase59And60ErasureCombinations() {
        // Test both rs_aux (iod2=0) and open_sky SVID 3 (iod2=3) on worst-case erasure counts
        for (group in listOf(rsAuxGroup, openSkySvid3Group, pixel10Svid3Group)) {
            // 59 erasures: drop WT 1 (15 B) + WT 2 (14 B) + WT 17 (15 B) + WT 18 (15 B)
            // Keep WT 3, WT 4, WT 19, WT 20
            run {
                val store = ReedSolomonCedStore()
                var t = group.gst
                assertTrue(store.feed(group.svn, t, group.words.getValue(3)).isEmpty())
                t = t.addSeconds(2)
                assertTrue(store.feed(group.svn, t, group.words.getValue(19)).isEmpty())
                t = t.addSeconds(2)
                assertTrue(store.feed(group.svn, t, group.words.getValue(4)).isEmpty())
                t = t.addSeconds(2)
                val recovered = store.feed(group.svn, t, group.words.getValue(20)).toMap()
                assertEquals(setOf(1, 2), recovered.keys)
                assertArrayEquals(group.words.getValue(1), recovered.getValue(1))
                assertArrayEquals(group.words.getValue(2), recovered.getValue(2))
            }

            // 60 erasures (maximum possible!): drop WT 1 (15 B) + WT 17 (15 B) + WT 18 (15 B) + WT 19 (15 B)
            // Keep WT 2, WT 3, WT 4, WT 20
            run {
                val store = ReedSolomonCedStore()
                var t = group.gst
                assertTrue(store.feed(group.svn, t, group.words.getValue(20)).isEmpty())
                t = t.addSeconds(2)
                assertTrue(store.feed(group.svn, t, group.words.getValue(2)).isEmpty())
                t = t.addSeconds(2)
                assertTrue(store.feed(group.svn, t, group.words.getValue(3)).isEmpty())
                t = t.addSeconds(2)
                val recovered = store.feed(group.svn, t, group.words.getValue(4)).toMap()
                assertEquals(setOf(1), recovered.keys)
                assertArrayEquals(group.words.getValue(1), recovered.getValue(1))
            }

            // 60 erasures with WT 17 kept instead of WT 20: drop WT 1 + WT 18 + WT 19 + WT 20
            run {
                val store = ReedSolomonCedStore()
                var t = group.gst
                assertTrue(store.feed(group.svn, t, group.words.getValue(2)).isEmpty())
                t = t.addSeconds(2)
                assertTrue(store.feed(group.svn, t, group.words.getValue(3)).isEmpty())
                t = t.addSeconds(2)
                assertTrue(store.feed(group.svn, t, group.words.getValue(4)).isEmpty())
                t = t.addSeconds(2)
                val recovered = store.feed(group.svn, t, group.words.getValue(17)).toMap()
                assertEquals(setOf(1), recovered.keys)
                assertArrayEquals(group.words.getValue(1), recovered.getValue(1))
            }
        }
    }

    @Test
    fun store_onlyThreeWordsReturnsEmptyAndIgnoresOtherWordTypes() {
        val store = ReedSolomonCedStore()
        val group = openSkySvid3Group
        var t = group.gst

        // Non-CED/RS word types (e.g. WT 0, WT 5, WT 16) and wrong lengths are ignored
        val wt0 = ByteArray(16)
        val wt5 = ByteArray(16).also { Bits.write(it, 0, 6, 5L) }
        val wt16 = ByteArray(16).also { Bits.write(it, 0, 6, 16L) }
        assertTrue(store.feed(group.svn, t, wt0).isEmpty())
        assertTrue(store.feed(group.svn, t, wt5).isEmpty())
        assertTrue(store.feed(group.svn, t, wt16).isEmpty())
        assertTrue(store.feed(group.svn, t, ByteArray(15)).isEmpty())

        // Feed 3 valid words (WT 1, WT 17, WT 18) -> still insufficient
        assertTrue(store.feed(group.svn, t, group.words.getValue(1)).isEmpty())
        t = t.addSeconds(2)
        assertTrue(store.feed(group.svn, t, group.words.getValue(17)).isEmpty())
        t = t.addSeconds(2)
        assertTrue(store.feed(group.svn, t, group.words.getValue(18)).isEmpty())
    }

    @Test
    fun store_iod2LsbMismatchResetsBufferCleanly() {
        val store = ReedSolomonCedStore()
        val svn = 7
        var t = Gst(1269, 313200)

        // Feed 3 words with iod2=0 (rsAuxGroup)
        assertTrue(store.feed(svn, t, rsAuxGroup.words.getValue(17)).isEmpty())
        t = t.addSeconds(2)
        assertTrue(store.feed(svn, t, rsAuxGroup.words.getValue(18)).isEmpty())
        t = t.addSeconds(2)
        assertTrue(store.feed(svn, t, rsAuxGroup.words.getValue(19)).isEmpty())
        t = t.addSeconds(2)

        // Now feed WT 20 from openSkySvid3Group (iod2=3) -> must reset buffer, not falsely recover
        assertTrue(store.feed(svn, t, openSkySvid3Group.words.getValue(20)).isEmpty())
        t = t.addSeconds(2)

        // Supply 3 more words from openSkySvid3Group -> now recovers openSkySvid3Group cleanly
        assertTrue(store.feed(svn, t, openSkySvid3Group.words.getValue(17)).isEmpty())
        t = t.addSeconds(2)
        assertTrue(store.feed(svn, t, openSkySvid3Group.words.getValue(18)).isEmpty())
        t = t.addSeconds(2)
        val recovered = store.feed(svn, t, openSkySvid3Group.words.getValue(19)).toMap()
        assertEquals(setOf(1, 2, 3, 4), recovered.keys)
        for (wt in 1..4) {
            assertArrayEquals(openSkySvid3Group.words.getValue(wt), recovered.getValue(wt))
        }
    }

    @Test
    fun store_fullIodMismatchWithSameIod2LsbResetsBufferCleanly() {
        // walkAtomiumSvid5Group (fullIod=65, iod2=1) vs walkAtomiumSvid34Group (fullIod=61, iod2=1)
        val store = ReedSolomonCedStore()
        val svn = 5
        var t = Gst(1267, 39791)

        // Feed WT 1, WT 17, WT 18 from fullIod=65 (iod2=1)
        assertTrue(store.feed(svn, t, walkAtomiumSvid5Group.words.getValue(1)).isEmpty())
        t = t.addSeconds(2)
        assertTrue(store.feed(svn, t, walkAtomiumSvid5Group.words.getValue(17)).isEmpty())
        t = t.addSeconds(2)
        assertTrue(store.feed(svn, t, walkAtomiumSvid5Group.words.getValue(18)).isEmpty())
        t = t.addSeconds(2)

        // Feed WT 2 from fullIod=61 (same iod2=1, different 10-bit IOD!) -> must reset buffer
        assertTrue(store.feed(svn, t, walkAtomiumSvid34Group.words.getValue(2)).isEmpty())
        t = t.addSeconds(2)

        // Feed 3 more words from fullIod=61 -> recovers WT 1, 3, 4 of fullIod=61 cleanly
        assertTrue(store.feed(svn, t, walkAtomiumSvid34Group.words.getValue(17)).isEmpty())
        t = t.addSeconds(2)
        assertTrue(store.feed(svn, t, walkAtomiumSvid34Group.words.getValue(18)).isEmpty())
        t = t.addSeconds(2)
        val recovered = store.feed(svn, t, walkAtomiumSvid34Group.words.getValue(19)).toMap()
        assertEquals(setOf(1, 3, 4), recovered.keys)
        for (wt in listOf(1, 3, 4)) {
            assertArrayEquals(walkAtomiumSvid34Group.words.getValue(wt), recovered.getValue(wt))
        }
    }

    @Test
    fun store_staleRsWordsWithSameIod2DoNotPoisonNewEpoch() {
        // Case A: 3 stale RS words from fullIod=65 (iod2=1), then CED WT 1 from fullIod=61 (iod2=1).
        // Decode fails and drops the unverified stale RS words while keeping WT 1 of fullIod=61,
        // so the subsequent WT 17-19 of fullIod=61 recover WT 2-4 cleanly.
        run {
            val store = ReedSolomonCedStore()
            val svn = 5
            var t = Gst(1267, 39791)

            assertTrue(store.feed(svn, t, walkAtomiumSvid5Group.words.getValue(17)).isEmpty())
            t = t.addSeconds(2)
            assertTrue(store.feed(svn, t, walkAtomiumSvid5Group.words.getValue(18)).isEmpty())
            t = t.addSeconds(2)
            assertTrue(store.feed(svn, t, walkAtomiumSvid5Group.words.getValue(19)).isEmpty())
            t = t.addSeconds(2)

            // Mismatched CED WT 1 (fullIod=61, same iod2=1) fails safely and evicts stale RS words
            assertTrue(store.feed(svn, t, walkAtomiumSvid34Group.words.getValue(1)).isEmpty())
            t = t.addSeconds(2)

            // Feed WT 17, 18, 19 from fullIod=61 -> recovers WT 2, 3, 4 cleanly (not poisoned!)
            assertTrue(store.feed(svn, t, walkAtomiumSvid34Group.words.getValue(17)).isEmpty())
            t = t.addSeconds(2)
            assertTrue(store.feed(svn, t, walkAtomiumSvid34Group.words.getValue(18)).isEmpty())
            t = t.addSeconds(2)
            val recovered = store.feed(svn, t, walkAtomiumSvid34Group.words.getValue(19)).toMap()
            assertEquals(setOf(2, 3, 4), recovered.keys)
            for (wt in listOf(2, 3, 4)) {
                assertArrayEquals(walkAtomiumSvid34Group.words.getValue(wt), recovered.getValue(wt))
            }
        }

        // Case B: 2 stale RS words from fullIod=65 (iod2=1), then CED WT 1 and WT 2 from fullIod=61.
        // Decode fails on WT 2 and drops the 2 stale RS words while keeping both WT 1 and WT 2,
        // so WT 17 and WT 18 of fullIod=61 recover WT 3 and WT 4 cleanly.
        run {
            val store = ReedSolomonCedStore()
            val svn = 5
            var t = Gst(1267, 39791)

            assertTrue(store.feed(svn, t, walkAtomiumSvid5Group.words.getValue(17)).isEmpty())
            t = t.addSeconds(2)
            assertTrue(store.feed(svn, t, walkAtomiumSvid5Group.words.getValue(18)).isEmpty())
            t = t.addSeconds(2)

            assertTrue(store.feed(svn, t, walkAtomiumSvid34Group.words.getValue(1)).isEmpty())
            t = t.addSeconds(2)
            // 4th word triggers decode failure and drops pre-fullIod stale RS words
            assertTrue(store.feed(svn, t, walkAtomiumSvid34Group.words.getValue(2)).isEmpty())
            t = t.addSeconds(2)

            assertTrue(store.feed(svn, t, walkAtomiumSvid34Group.words.getValue(17)).isEmpty())
            t = t.addSeconds(2)
            val recovered = store.feed(svn, t, walkAtomiumSvid34Group.words.getValue(18)).toMap()
            assertEquals(setOf(3, 4), recovered.keys)
            for (wt in listOf(3, 4)) {
                assertArrayEquals(walkAtomiumSvid34Group.words.getValue(wt), recovered.getValue(wt))
            }
        }
    }

    @Test
    fun store_stalenessWindow_totalSpanSlidingWindowAndBackwardJumpReset() {
        val group = walkAtomiumSvid5Group
        val t0 = group.gst

        // 1) Exactly 1800 s from firstUpdateGst does NOT reset (condition is > 1800)
        run {
            val store = ReedSolomonCedStore()
            assertTrue(store.feed(group.svn, t0, group.words.getValue(17)).isEmpty())
            assertTrue(store.feed(group.svn, t0.addSeconds(2), group.words.getValue(18)).isEmpty())
            assertTrue(store.feed(group.svn, t0.addSeconds(4), group.words.getValue(19)).isEmpty())
            val recoveredAtBoundary =
                store.feed(group.svn, t0.addSeconds(1800), group.words.getValue(20)).toMap()
            assertEquals(setOf(1, 2, 3, 4), recoveredAtBoundary.keys)
        }

        // 2) > 1800 s from firstUpdateGst (1801 s) resets buffer
        run {
            val store = ReedSolomonCedStore()
            assertTrue(store.feed(group.svn, t0, group.words.getValue(17)).isEmpty())
            assertTrue(store.feed(group.svn, t0.addSeconds(2), group.words.getValue(18)).isEmpty())
            assertTrue(store.feed(group.svn, t0.addSeconds(4), group.words.getValue(19)).isEmpty())

            val tAfterGap = t0.addSeconds(1801)
            assertTrue(store.feed(group.svn, tAfterGap, group.words.getValue(20)).isEmpty())
            assertTrue(store.feed(group.svn, tAfterGap.addSeconds(2), group.words.getValue(17)).isEmpty())
            assertTrue(store.feed(group.svn, tAfterGap.addSeconds(4), group.words.getValue(18)).isEmpty())
            val recoveredAfterGap =
                store.feed(group.svn, tAfterGap.addSeconds(6), group.words.getValue(19)).toMap()
            assertEquals(setOf(1, 2, 3, 4), recoveredAfterGap.keys)
            for (wt in 1..4) {
                assertArrayEquals(group.words.getValue(wt), recoveredAfterGap.getValue(wt))
            }
        }

        // 3) Sliding-window staleness: words every 1000 s (each step <= 1800 s) span 2000 s > 1800 s
        //    so the buffer resets on the 3rd word at t0 + 2000 instead of keeping stale t0 words
        run {
            val store = ReedSolomonCedStore()
            assertTrue(store.feed(group.svn, t0, group.words.getValue(17)).isEmpty())
            assertTrue(store.feed(group.svn, t0.addSeconds(1000), group.words.getValue(18)).isEmpty())
            // t0 + 2000 exceeds firstUpdateGst (t0) by 2000 s -> resets; WT 19 is now word #1
            assertTrue(store.feed(group.svn, t0.addSeconds(2000), group.words.getValue(19)).isEmpty())
            // WT 20 is only word #2 -> must NOT recover using stale WT 17/18
            assertTrue(store.feed(group.svn, t0.addSeconds(2002), group.words.getValue(20)).isEmpty())
            // Supplying fresh WT 17 and WT 18 recovers cleanly
            assertTrue(store.feed(group.svn, t0.addSeconds(2004), group.words.getValue(17)).isEmpty())
            val recovered =
                store.feed(group.svn, t0.addSeconds(2006), group.words.getValue(18)).toMap()
            assertEquals(setOf(1, 2, 3, 4), recovered.keys)
        }

        // 4) Backward GST jump (gst < firstUpdateGst) resets buffer cleanly
        run {
            val store = ReedSolomonCedStore()
            assertTrue(store.feed(group.svn, t0, group.words.getValue(17)).isEmpty())
            assertTrue(store.feed(group.svn, t0.addSeconds(2), group.words.getValue(18)).isEmpty())
            assertTrue(store.feed(group.svn, t0.addSeconds(4), group.words.getValue(19)).isEmpty())

            // Backward jump to t0 - 2 -> resets; WT 20 is now word #1
            assertTrue(store.feed(group.svn, t0.addSeconds(-2), group.words.getValue(20)).isEmpty())
            assertTrue(store.feed(group.svn, t0, group.words.getValue(17)).isEmpty())
            assertTrue(store.feed(group.svn, t0.addSeconds(2), group.words.getValue(18)).isEmpty())
            val recovered =
                store.feed(group.svn, t0.addSeconds(4), group.words.getValue(19)).toMap()
            assertEquals(setOf(1, 2, 3, 4), recovered.keys)
        }
    }

    @Test
    fun store_corruptedRsWordFailsSafelyWithoutCorruptingBuffer() {
        val store = ReedSolomonCedStore()
        val group = pixel10Svid3Group
        var t = group.gst

        // Feed valid WT 1, WT 17, WT 18
        assertTrue(store.feed(group.svn, t, group.words.getValue(1)).isEmpty())
        t = t.addSeconds(2)
        assertTrue(store.feed(group.svn, t, group.words.getValue(17)).isEmpty())
        t = t.addSeconds(2)
        assertTrue(store.feed(group.svn, t, group.words.getValue(18)).isEmpty())
        t = t.addSeconds(2)

        // Corrupt a payload byte of WT 19 (preserving WT=19 and iod2=2)
        val corruptedWt19 = group.words.getValue(19).copyOf()
        corruptedWt19[5] = (corruptedWt19[5].toInt() xor 0xFF).toByte()
        assertTrue(store.feed(group.svn, t, corruptedWt19).isEmpty())
        t = t.addSeconds(2)

        // Replacing WT 19 with the uncorrupted word recovers WT 2, 3, 4 cleanly
        val recovered = store.feed(group.svn, t, group.words.getValue(19)).toMap()
        assertEquals(setOf(2, 3, 4), recovered.keys)
        for (wt in listOf(2, 3, 4)) {
            assertArrayEquals(group.words.getValue(wt), recovered.getValue(wt))
        }
    }

    @Test
    fun store_isolatesMultipleSatellites() {
        val store = ReedSolomonCedStore()
        var t = Gst(1269, 313200)

        // Interleave words for SVID 3 and SVID 5
        for (wt in listOf(17, 18, 19)) {
            assertTrue(store.feed(3, t, openSkySvid3Group.words.getValue(wt)).isEmpty())
            assertTrue(store.feed(5, t, walkAtomiumSvid5Group.words.getValue(wt)).isEmpty())
            t = t.addSeconds(2)
        }
        val rec3 = store.feed(3, t, openSkySvid3Group.words.getValue(20)).toMap()
        assertEquals(setOf(1, 2, 3, 4), rec3.keys)
        for (wt in 1..4) {
            assertArrayEquals(openSkySvid3Group.words.getValue(wt), rec3.getValue(wt))
        }

        // SVID 5 retains its 3 buffered words independently and recovers on its 4th word
        val rec5 = store.feed(5, t.addSeconds(2), walkAtomiumSvid5Group.words.getValue(20)).toMap()
        assertEquals(setOf(1, 2, 3, 4), rec5.keys)
        for (wt in 1..4) {
            assertArrayEquals(walkAtomiumSvid5Group.words.getValue(wt), rec5.getValue(wt))
        }
    }

    /**
     * End-to-end engine test on real Galileo I/NAV data (Pixel 10 Pro XL log):
     * 1) On the unmodified log, RS recovery recovers missing CED words and authenticates E34
     *    (which fails to authenticate under BASELINE) with zero tag failures.
     * 2) Dropping all four CED words (WT 1-4) on SVID 32 forces 100% RS recovery from WT 17-20;
     *    OsnmaEngine recovers WT 1-4 and authenticates SVID 32's ADKD 0 and ADKD 12 tags with
     *    zero failures, whereas BASELINE never authenticates SVID 32.
     */
    @Test
    fun engine_recoversMissingCedWordsViaWt17To20AndAuthenticatesAdkd0() {
        val log = "/osnma/pixel10proxl_gal_inav.txt"
        val rsOnly = OsnmaConfig.BASELINE.copy(reedSolomonRecovery = true)

        // 1) Unmodified real log: RS recovery authenticates E34 (not authenticated under BASELINE)
        val fullRs = NavLogReplay.replay(log, config = rsOnly)
        val fullBase = NavLogReplay.replay(log, config = OsnmaConfig.BASELINE)
        assertTrue(fullRs.engine.optimizationStatistics.rsWordsRecovered > 0)
        assertEquals(0, fullBase.engine.optimizationStatistics.rsWordsRecovered)
        assertEquals(0, fullRs.engine.statistics.tagsFailed)
        assertTrue(fullRs.engine.status().satellites.first { it.svn == 34 }.cedAuthenticated)
        assertFalse(fullBase.engine.status().satellites.first { it.svn == 34 }.cedAuthenticated)
        assertTrue(fullRs.engine.statistics.tagsOkAdkd0 > fullBase.engine.statistics.tagsOkAdkd0)

        // 2) Targeted erasure: drop ALL WT 1-4 CED words on SVID 32 (leaving WT 5 and WT 17-20)
        val targetSvn = 32
        fun replayDroppingCedOnTarget(config: OsnmaConfig): Pair<OsnmaEngine, Boolean> {
            var targetEverAuthenticated = false
            val res = NavLogReplay.replay(
                log,
                config = config,
                pageFilter = { svn, _, page -> !(svn == targetSvn && page.wordType in 1..4) }
            ) { engine ->
                if (!targetEverAuthenticated &&
                    engine.status().satellites.any { it.svn == targetSvn && it.cedAuthenticated }
                ) {
                    targetEverAuthenticated = true
                }
            }
            return res.engine to targetEverAuthenticated
        }

        val (withRs, rsTargetAuthed) = replayDroppingCedOnTarget(rsOnly)
        val (baseline, baseTargetAuthed) = replayDroppingCedOnTarget(OsnmaConfig.BASELINE)

        val rsStats = withRs.statistics
        val baseStats = baseline.statistics
        val rsRecovered = withRs.optimizationStatistics.rsWordsRecovered

        assertEquals(1, rsStats.krootVerified)
        assertTrue("Expected RS words recovered, got $rsRecovered", rsRecovered >= 4)
        assertEquals(0, baseline.optimizationStatistics.rsWordsRecovered)
        assertEquals(0, rsStats.tagsFailed)
        assertEquals(0, rsStats.mackFailed)
        assertEquals(0, rsStats.teslaKeysFailed)
        assertEquals(0, rsStats.krootFailed)

        val satRs = withRs.status().satellites.first { it.svn == targetSvn }
        val satBase = baseline.status().satellites.first { it.svn == targetSvn }
        assertTrue("Expected SVID $targetSvn CED to authenticate via RS recovery", rsTargetAuthed)
        assertFalse("Expected BASELINE not to authenticate SVID $targetSvn without WT 1-4", baseTargetAuthed)
        assertTrue("Expected SVID $targetSvn cedAuthBits >= 40 (got ${satRs.cedAuthBits})", satRs.cedAuthBits >= 40)
        assertEquals(0, satBase.cedAuthBits)
        assertTrue("Expected more SVID $targetSvn tags with RS (${satRs.tagsOk} vs ${satBase.tagsOk})", satRs.tagsOk > satBase.tagsOk)
        assertTrue(
            "Expected more ADKD0 tags with RS recovery (${rsStats.tagsOkAdkd0} vs ${baseStats.tagsOkAdkd0})",
            rsStats.tagsOkAdkd0 > baseStats.tagsOkAdkd0
        )
    }

    private fun buildInavPageFromWord(
        word: ByteArray,
        hkrootByte: Byte = 0,
        mackWord: ByteArray = ByteArray(4)
    ): InavPage {
        val bits = ByteArray(InavPage.SIZE_BYTES)
        Bits.set(bits, 0, 0)
        Bits.set(bits, 1, 0)
        Bits.copy(word, 0, bits, 2, 112)
        Bits.set(bits, 114, 1)
        Bits.set(bits, 115, 0)
        Bits.copy(word, 112, bits, 116, 16)
        Bits.write(bits, 132, 8, (hkrootByte.toInt() and 0xFF).toLong())
        Bits.copy(mackWord, 0, bits, 140, 32)
        val crc = Crc24q.compute(bits, 0, 196)
        Bits.write(bits, 196, 24, crc.toLong())
        return InavPage.fromAndroid(bits)!!
    }

    private fun assembleCedBits(group: RealVectorGroup, wt5: ByteArray): ByteArray {
        val nav = NavDataStore()
        val sf = Gst(1400, 0)
        for (wt in 1..4) nav.feed(group.svn, sf, group.words.getValue(wt))
        nav.feed(group.svn, sf, wt5)
        return nav.cedAndStatus(group.svn, sf)!!.bits
    }

    @Test
    fun engine_rsRecoveryEnablesAdkd12SlowMacVerification() {
        // Real Pixel 10 Pro XL log: dropping WT 1-4 on SVID 3 (which receives Slow MAC tags)
        // forces RS recovery for ADKD 12 as well as ADKD 0.
        val log = "/osnma/pixel10proxl_gal_inav.txt"
        val rsOnly = OsnmaConfig.BASELINE.copy(reedSolomonRecovery = true)
        val filterDropSvid3Ced: (Int, Gst, InavPage) -> Boolean = { svn, _, page ->
            !(svn == 3 && page.wordType in 1..4)
        }
        val withRsLog = NavLogReplay.replay(log, config = rsOnly, pageFilter = filterDropSvid3Ced)
        val baseLog = NavLogReplay.replay(log, config = OsnmaConfig.BASELINE, pageFilter = filterDropSvid3Ced)
        assertEquals(0, withRsLog.engine.statistics.tagsFailed)
        assertTrue(
            "Expected RS recovery to enable ADKD 12 tags on real log " +
                "(${withRsLog.engine.statistics.tagsOkAdkd12} vs ${baseLog.engine.statistics.tagsOkAdkd12})",
            withRsLog.engine.statistics.tagsOkAdkd12 > baseLog.engine.statistics.tagsOkAdkd12
        )

        // Synthetic SLOW_MAC_ONLY engine test: deliver ONLY WT 17-20 + WT 5 (no WT 1-4) for
        // pixel10Svid3Group, verify ADKD 12 Slow MAC tag 10 subframes later authenticates CED.
        val group = pixel10Svid3Group
        val svn = group.svn
        val sfNav = Gst(1400, 0)
        val sfMack = sfNav.addSubframes(1) // +30 s: MACK carries ADKD 12 tag at fixed index 3 (MACLT 33)
        val sfSlowKey = sfMack.addSubframes(11) // +330 s: discloses key authenticating sfMack's Slow MAC tag
        val chain = TeslaChain(
            chainId = 1,
            hashFunction = HashFunction.SHA_256,
            macFunction = MacFunction.HMAC_SHA_256,
            keySizeBytes = 16,
            tagSizeBits = 40,
            macLookupTable = 33, // msg=1 (tow=30): index 3 = F12S (fixed Slow MAC self-auth)
            alpha = 0x112233445566L
        )
        val kSlow = TeslaKey(Bits.fromHex("CAFEBABE0123456789ABCDEF10203040"), chain, sfSlowKey)
        val kAnchor = kSlow.derive(12) // sfNav
        val wt5 = ByteArray(16).also { Bits.write(it, 0, 6, 5L); it[3] = 0x3C }
        val cedBits = assembleCedBits(group, wt5)
        val nmaHeader = ((NmaStatus.OPERATIONAL.ordinal shl 6) or (1 shl 4) or
            (Cpks.NOMINAL.ordinal shl 1)).toByte()

        // Build sfMack with valid MACSEQ (authenticated by kSlow.derive(10), the key of sfMack + 30 s)
        // and valid ADKD 12 tag at fixed slot 3 (index = 3 -> ctr = 4, offset = 3 * 56 = 168)
        val mack = ByteArray(SubframeLayout.MACK_BYTES)
        val macseqKey = kSlow.derive(10)
        val macseqInput = BitWriter(64)
            .put(svn.toLong(), 8)
            .put(sfMack.wn.toLong(), 12)
            .put(sfMack.tow.toLong(), 20)
            .toByteArray()
        val validMacseq = Bits.read(OsnmaCrypto.hmacSha256(macseqKey.data, macseqInput), 0, 12)
        Bits.write(mack, 40, 12, validMacseq)
        val tag3Offset = 3 * 56
        val tag3InfoOffset = tag3Offset + 40
        Bits.write(mack, tag3InfoOffset, 8, svn.toLong()) // PRND = svn
        Bits.write(mack, tag3InfoOffset + 8, 4, 12L) // ADKD = 12 (SLOW_MAC)
        Bits.write(mack, tag3InfoOffset + 12, 4, 2L) // COP = 2
        val tagInput = BitWriter(96)
            .put(svn.toLong(), 8)
            .put(svn.toLong(), 8)
            .put(sfMack.wn.toLong(), 12)
            .put(sfMack.tow.toLong(), 20)
            .put(4L, 8) // ctr = index + 1 = 4
            .put(NmaStatus.OPERATIONAL.ordinal.toLong(), 2)
            .putBits(cedBits, 0, NavDataStore.CED_BITS)
            .toByteArray()
        Bits.copy(OsnmaCrypto.hmacSha256(kSlow.data, tagInput), 0, mack, tag3Offset, 40)

        val mackSlowKey = ByteArray(SubframeLayout.MACK_BYTES)
        Bits.copy(kSlow.data, 0, mackSlowKey, chain.keyOffsetBits, chain.keySizeBits)

        fun runSlowMac(config: OsnmaConfig): OsnmaEngine {
            val engine = OsnmaEngine(
                merkleRoot = null,
                timeSync = TimeSync.SLOW_MAC_ONLY,
                storedKey = kAnchor.toStored(),
                config = config
            )
            // Subframe sfNav: WT 5 + WT 17..20 (NO WT 1..4!)
            engine.feedPage(svn, sfNav.addSeconds(1), buildInavPageFromWord(wt5))
            for ((idx, wt) in listOf(17, 18, 19, 20).withIndex()) {
                engine.feedPage(
                    svn,
                    sfNav.addSeconds(3 + 2 * idx),
                    buildInavPageFromWord(group.words.getValue(wt))
                )
            }
            // Subframe sfMack: page 0 (NMA header), page 1 (MACSEQ), and pages 5..7 (fixed ADKD 12 tag 3)
            val dummyWord = ByteArray(16).also { Bits.write(it, 0, 6, 16L) }
            for (p in listOf(0, 1, 5, 6, 7)) {
                val hdr = if (p == 0) nmaHeader else 0x01
                engine.feedPage(
                    svn,
                    sfMack.addSeconds(1 + 2 * p),
                    buildInavPageFromWord(dummyWord, hdr, mack.copyOfRange(p * 4, p * 4 + 4))
                )
            }
            // Subframe sfSlowKey: discloses kSlow (11 subframes after sfMack -> verifies Slow MAC!)
            for (p in 0 until SubframeLayout.PAGES) {
                val hdr = if (p == 0) nmaHeader else 0x01
                engine.feedPage(
                    svn,
                    sfSlowKey.addSeconds(1 + 2 * p),
                    buildInavPageFromWord(dummyWord, hdr, mackSlowKey.copyOfRange(p * 4, p * 4 + 4))
                )
            }
            engine.flushSubframe()
            return engine
        }

        val slowRs = runSlowMac(rsOnly)
        val slowBase = runSlowMac(OsnmaConfig.BASELINE)
        assertEquals(4, slowRs.optimizationStatistics.rsWordsRecovered)
        assertEquals(1, slowRs.statistics.tagsOkAdkd12)
        assertEquals(0, slowRs.statistics.tagsFailed)
        assertEquals(0, slowRs.statistics.mackFailed)
        assertEquals(0, slowRs.statistics.teslaKeysFailed)
        assertTrue(slowRs.status().satellites.first { it.svn == svn }.cedAuthenticated)
        assertEquals(0, slowBase.statistics.tagsOkAdkd12)
        assertFalse(slowBase.status().satellites.first { it.svn == svn }.cedAuthenticated)
    }

    @Test
    fun engine_iodTransition_recoveredWordsNeverClobberNewerIodInNavDataStore() {
        // Epoch 1: walkAtomiumSvid5Group (fullIod=65, iod2=1)
        // Epoch 2: walkAtomiumSvid34Group (fullIod=61, same iod2=1!)
        val svn = 5
        val sf0 = Gst(1400, 0)
        val sf1 = Gst(1400, 30)
        val sfMack = Gst(1400, 60) // Authenticates CED as of sf1 (Epoch 2!)
        val sfKey = Gst(1400, 90)
        val wt5 = ByteArray(16).also { Bits.write(it, 0, 6, 5L); it[4] = 0x55 }
        val epoch2CedBits = assembleCedBits(walkAtomiumSvid34Group, wt5)

        val chain = TeslaChain(
            chainId = 1,
            hashFunction = HashFunction.SHA_256,
            macFunction = MacFunction.HMAC_SHA_256,
            keySizeBytes = 16,
            tagSizeBits = 40,
            macLookupTable = 33,
            alpha = 0x112233445566L
        )
        val kKey = TeslaKey(Bits.fromHex("112233445566778899AABBCCDDEEFF01"), chain, sfKey)
        val kAnchor = kKey.derive(3) // sf0
        val nmaHeader = ((NmaStatus.OPERATIONAL.ordinal shl 6) or (1 shl 4) or
            (Cpks.NOMINAL.ordinal shl 1)).toByte()

        // Build sfMack with valid MACSEQ and Tag0 (ADKD 0 self-auth) computed over Epoch 2's CED
        val mack = ByteArray(SubframeLayout.MACK_BYTES)
        val macseqInput = BitWriter(64)
            .put(svn.toLong(), 8)
            .put(sfMack.wn.toLong(), 12)
            .put(sfMack.tow.toLong(), 20)
            .toByteArray()
        val validMacseq = Bits.read(OsnmaCrypto.hmacSha256(kKey.data, macseqInput), 0, 12)
        Bits.write(mack, 40, 12, validMacseq)
        Bits.write(mack, 52, 4, 2L) // Tag0 COP = 2
        val tag0Input = BitWriter(96)
            .put(svn.toLong(), 8)
            .put(sfMack.wn.toLong(), 12)
            .put(sfMack.tow.toLong(), 20)
            .put(1L, 8) // ctr = 1 for Tag0
            .put(NmaStatus.OPERATIONAL.ordinal.toLong(), 2)
            .putBits(epoch2CedBits, 0, NavDataStore.CED_BITS)
            .toByteArray()
        Bits.copy(OsnmaCrypto.hmacSha256(kKey.data, tag0Input), 0, mack, 0, 40)

        val mackKey = ByteArray(SubframeLayout.MACK_BYTES)
        Bits.copy(kKey.data, 0, mackKey, chain.keyOffsetBits, chain.keySizeBits)

        val engine = OsnmaEngine(
            merkleRoot = null,
            storedKey = kAnchor.toStored(),
            config = OsnmaConfig.BASELINE.copy(reedSolomonRecovery = true)
        )

        // sf0: 3 stale RS words (WT 17-19) of Epoch 1 (fullIod=65, iod2=1)
        engine.feedPage(svn, sf0.addSeconds(1), buildInavPageFromWord(walkAtomiumSvid5Group.words.getValue(17)))
        engine.feedPage(svn, sf0.addSeconds(3), buildInavPageFromWord(walkAtomiumSvid5Group.words.getValue(18)))
        engine.feedPage(svn, sf0.addSeconds(5), buildInavPageFromWord(walkAtomiumSvid5Group.words.getValue(19)))

        // sf1: IOD transitions to Epoch 2 (fullIod=61, same iod2=1): WT 1..4 + WT 5 arrive,
        // followed by a late stale WT 20 from Epoch 1 -> must NOT recover Epoch 1 or clobber Epoch 2!
        engine.feedPage(svn, sf1.addSeconds(1), buildInavPageFromWord(walkAtomiumSvid34Group.words.getValue(1)))
        engine.feedPage(svn, sf1.addSeconds(3), buildInavPageFromWord(walkAtomiumSvid34Group.words.getValue(2)))
        engine.feedPage(svn, sf1.addSeconds(5), buildInavPageFromWord(walkAtomiumSvid34Group.words.getValue(3)))
        engine.feedPage(svn, sf1.addSeconds(7), buildInavPageFromWord(walkAtomiumSvid34Group.words.getValue(4)))
        engine.feedPage(svn, sf1.addSeconds(9), buildInavPageFromWord(wt5))
        engine.feedPage(svn, sf1.addSeconds(11), buildInavPageFromWord(walkAtomiumSvid5Group.words.getValue(20)))

        // sfMack & sfKey: pages 0..1 of sfMack carry NMA header, Tag0 (bits 0..55), and MACSEQ
        val dummyWord = ByteArray(16).also { Bits.write(it, 0, 6, 16L) }
        for (p in 0..1) {
            val hdr = if (p == 0) nmaHeader else 0x01
            engine.feedPage(
                svn,
                sfMack.addSeconds(1 + 2 * p),
                buildInavPageFromWord(dummyWord, hdr, mack.copyOfRange(p * 4, p * 4 + 4))
            )
        }
        for (p in 0 until SubframeLayout.PAGES) {
            val hdr = if (p == 0) nmaHeader else 0x01
            engine.feedPage(
                svn,
                sfKey.addSeconds(1 + 2 * p),
                buildInavPageFromWord(dummyWord, hdr, mackKey.copyOfRange(p * 4, p * 4 + 4))
            )
        }
        engine.flushSubframe()

        assertEquals(0, engine.optimizationStatistics.rsWordsRecovered)
        assertEquals(1, engine.statistics.tagsOkAdkd0)
        assertEquals(0, engine.statistics.tagsFailed)
        assertEquals(0, engine.statistics.mackFailed)
        assertEquals(0, engine.statistics.teslaKeysFailed)
        assertTrue(engine.status().satellites.first { it.svn == svn }.cedAuthenticated)
    }

    @Test
    fun store_staleRsCleanupPreservesAgeOfRetainedCedWords() {
        // Stale RS words from fullIod=65 (iod2=1) arrive at t=0 and t=2; current CED words from
        // fullIod=61 (iod2=1) arrive at t=4 (WT 1) and t=1700 (WT 2). Cleanup drops stale RS words
        // but must preserve WT 1's timestamp (t=4), so fresh parity at t=1806/1808 (> 1800 s after
        // WT 1) must reset the buffer instead of decoding with the stale WT 1.
        val store = ReedSolomonCedStore()
        val svn = 5
        val t0 = Gst(1267, 39791)

        assertTrue(store.feed(svn, t0, walkAtomiumSvid5Group.words.getValue(17)).isEmpty())
        assertTrue(store.feed(svn, t0.addSeconds(2), walkAtomiumSvid5Group.words.getValue(18)).isEmpty())
        assertTrue(store.feed(svn, t0.addSeconds(4), walkAtomiumSvid34Group.words.getValue(1)).isEmpty())
        // 4th word at t0 + 1700 fails decode and drops stale pre-fullIod RS words
        assertTrue(store.feed(svn, t0.addSeconds(1700), walkAtomiumSvid34Group.words.getValue(2)).isEmpty())

        // t0 + 1806 is 1802 s after retained WT 1 (t0 + 4) -> exceeds 1800 s limit and resets!
        assertTrue(store.feed(svn, t0.addSeconds(1806), walkAtomiumSvid34Group.words.getValue(17)).isEmpty())
        assertTrue(store.feed(svn, t0.addSeconds(1808), walkAtomiumSvid34Group.words.getValue(18)).isEmpty())
    }

    @Test
    fun store_andEngine_refreshRecoveredWordForCopCheckOnFreshSufficientGroup() {
        val group = pixel10Svid3Group
        val svn = group.svn
        val sf0 = Gst(1400, 0)
        val sf2 = Gst(1400, 60)

        // 1) Store-level checks:
        //    - Initial recovery in sf0 from WT 2-4 + WT 17 recovers WT 1.
        //    - Another RS word (WT 18) in the same subframe sf0 does not duplicate recovery.
        //    - In sf2, receiving only WT 2-4 without fresh parity does NOT refresh using sf0's parity.
        //    - Receiving fresh WT 17 in sf2 completes a fresh sufficient group and refreshes WT 1.
        //    - A healthy subframe receiving direct WT 1-4 + WT 17-20 returns empty (no redundant decode).
        run {
            val store = ReedSolomonCedStore()
            assertTrue(store.feed(svn, sf0.addSeconds(1), group.words.getValue(2)).isEmpty())
            assertTrue(store.feed(svn, sf0.addSeconds(3), group.words.getValue(3)).isEmpty())
            assertTrue(store.feed(svn, sf0.addSeconds(5), group.words.getValue(4)).isEmpty())
            val first = store.feed(svn, sf0.addSeconds(7), group.words.getValue(17)).toMap()
            assertEquals(setOf(1), first.keys)
            assertArrayEquals(group.words.getValue(1), first.getValue(1))

            // Same-subframe extra parity word does not re-emit WT 1
            assertTrue(store.feed(svn, sf0.addSeconds(9), group.words.getValue(18)).isEmpty())

            // In sf2, 3 fresh CED words alone must NOT refresh WT 1 using sf0's stale parity
            assertTrue(store.feed(svn, sf2.addSeconds(1), group.words.getValue(2)).isEmpty())
            assertTrue(store.feed(svn, sf2.addSeconds(3), group.words.getValue(3)).isEmpty())
            assertTrue(store.feed(svn, sf2.addSeconds(5), group.words.getValue(4)).isEmpty())

            // 4th fresh word in sf2 refreshes WT 1 cleanly with effective subframe sf2
            val refreshed = store.feedRecovered(svn, sf2.addSeconds(7), group.words.getValue(17))
            assertEquals(1, refreshed.size)
            assertEquals(1, refreshed[0].wordType)
            assertEquals(sf2, refreshed[0].subframe)
            assertArrayEquals(group.words.getValue(1), refreshed[0].word)

            // Extra parity word in sf2 does not refresh again
            assertTrue(store.feed(svn, sf2.addSeconds(9), group.words.getValue(18)).isEmpty())
        }

        // Cross-subframe group stamps recovered words with the oldest input subframe (never newer)
        run {
            val store = ReedSolomonCedStore()
            assertTrue(store.feedRecovered(svn, sf0.addSeconds(1), group.words.getValue(17)).isEmpty())
            assertTrue(store.feedRecovered(svn, sf2.addSeconds(1), group.words.getValue(2)).isEmpty())
            assertTrue(store.feedRecovered(svn, sf2.addSeconds(3), group.words.getValue(3)).isEmpty())
            val rec = store.feedRecovered(svn, sf2.addSeconds(5), group.words.getValue(4))
            assertEquals(1, rec.size)
            assertEquals(1, rec[0].wordType)
            assertEquals(sf0, rec[0].subframe)
        }

        run {
            val store = ReedSolomonCedStore()
            for ((i, wt) in listOf(1, 2, 3, 4, 17, 18, 19, 20).withIndex()) {
                assertTrue(
                    "Healthy subframe with direct WT 1-4 must not emit RS recovery on WT $wt",
                    store.feed(svn, sf0.addSeconds(1 + 2 * i), group.words.getValue(wt)).isEmpty()
                )
            }
        }

        // 2) Engine-level COP=2 check:
        //    Recover WT 1 in sf0, skip sf1, then receive fresh WT 2-4 + WT 17 + WT 5 in sf2.
        //    A COP=2 ADKD 0 tag in sfMack (sf2 + 30 s, authenticating nav as of sf2) requires
        //    maxAge + 1 <= 2, which fails if WT 1 stayed stuck at sf0 (age 2) and passes once
        //    refreshed at sf2 (age 0).
        val sfMack = sf2.addSubframes(1)
        val sfKey = sfMack.addSubframes(1)
        val wt5 = ByteArray(16).also { Bits.write(it, 0, 6, 5L); it[4] = 0x2A }
        val cedBits = assembleCedBits(group, wt5)
        val chain = TeslaChain(
            chainId = 1,
            hashFunction = HashFunction.SHA_256,
            macFunction = MacFunction.HMAC_SHA_256,
            keySizeBytes = 16,
            tagSizeBits = 40,
            macLookupTable = 33,
            alpha = 0x112233445566L
        )
        val kKey = TeslaKey(Bits.fromHex("2233445566778899AABBCCDDEEFF0011"), chain, sfKey)
        val kAnchor = kKey.derive(4) // sf0
        val nmaHeader = ((NmaStatus.OPERATIONAL.ordinal shl 6) or (1 shl 4) or
            (Cpks.NOMINAL.ordinal shl 1)).toByte()

        val mack = ByteArray(SubframeLayout.MACK_BYTES)
        val macseqInput = BitWriter(64)
            .put(svn.toLong(), 8)
            .put(sfMack.wn.toLong(), 12)
            .put(sfMack.tow.toLong(), 20)
            .toByteArray()
        val validMacseq = Bits.read(OsnmaCrypto.hmacSha256(kKey.data, macseqInput), 0, 12)
        Bits.write(mack, 40, 12, validMacseq)
        Bits.write(mack, 52, 4, 2L) // Tag0 COP = 2 (maxAge <= 1)
        val tag0Input = BitWriter(96)
            .put(svn.toLong(), 8)
            .put(sfMack.wn.toLong(), 12)
            .put(sfMack.tow.toLong(), 20)
            .put(1L, 8) // ctr = 1 for Tag0
            .put(NmaStatus.OPERATIONAL.ordinal.toLong(), 2)
            .putBits(cedBits, 0, NavDataStore.CED_BITS)
            .toByteArray()
        Bits.copy(OsnmaCrypto.hmacSha256(kKey.data, tag0Input), 0, mack, 0, 40)

        val mackKey = ByteArray(SubframeLayout.MACK_BYTES)
        Bits.copy(kKey.data, 0, mackKey, chain.keyOffsetBits, chain.keySizeBits)

        val engine = OsnmaEngine(
            merkleRoot = null,
            storedKey = kAnchor.toStored(),
            config = OsnmaConfig.BASELINE.copy(reedSolomonRecovery = true)
        )
        // sf0: WT 2, 3, 4, 17 -> recovers WT 1 at sf0
        for ((i, wt) in listOf(2, 3, 4, 17).withIndex()) {
            engine.feedPage(svn, sf0.addSeconds(1 + 2 * i), buildInavPageFromWord(group.words.getValue(wt)))
        }
        // sf2 (60 s later): WT 2, 3, 4, 17, 5 -> refreshes WT 1 at sf2
        for ((i, wt) in listOf(2, 3, 4, 17).withIndex()) {
            engine.feedPage(svn, sf2.addSeconds(1 + 2 * i), buildInavPageFromWord(group.words.getValue(wt)))
        }
        engine.feedPage(svn, sf2.addSeconds(9), buildInavPageFromWord(wt5))

        val dummyWord = ByteArray(16).also { Bits.write(it, 0, 6, 16L) }
        for (p in 0..1) {
            val hdr = if (p == 0) nmaHeader else 0x01
            engine.feedPage(
                svn,
                sfMack.addSeconds(1 + 2 * p),
                buildInavPageFromWord(dummyWord, hdr, mack.copyOfRange(p * 4, p * 4 + 4))
            )
        }
        for (p in 0 until SubframeLayout.PAGES) {
            val hdr = if (p == 0) nmaHeader else 0x01
            engine.feedPage(
                svn,
                sfKey.addSeconds(1 + 2 * p),
                buildInavPageFromWord(dummyWord, hdr, mackKey.copyOfRange(p * 4, p * 4 + 4))
            )
        }
        engine.flushSubframe()

        assertEquals(2, engine.optimizationStatistics.rsWordsRecovered)
        assertEquals(1, engine.statistics.tagsOkAdkd0)
        assertEquals(0, engine.statistics.tagsFailed)
        assertTrue(engine.status().satellites.first { it.svn == svn }.cedAuthenticated)
    }

    @Test
    fun engine_parityOnlyRecovery_doesNotDisplaceDirectCedInSameSubframe() {
        val svn = 5
        val sf0 = Gst(1400, 0)
        val sfMack = Gst(1400, 30)
        val sfKey = Gst(1400, 60)
        val wt5 = ByteArray(16).also { Bits.write(it, 0, 6, 5L); it[4] = 0x77 }
        val directGroup = walkAtomiumSvid34Group // fullIod=61, iod2=1
        val otherGroup = openSkySvid3Group // fullIod=127, iod2=3 (different iod2 -> resets RS buffer)
        val directCedBits = assembleCedBits(directGroup, wt5)

        val chain = TeslaChain(
            chainId = 1,
            hashFunction = HashFunction.SHA_256,
            macFunction = MacFunction.HMAC_SHA_256,
            keySizeBytes = 16,
            tagSizeBits = 40,
            macLookupTable = 33,
            alpha = 0x112233445566L
        )
        val kKey = TeslaKey(Bits.fromHex("33445566778899AABBCCDDEEFF001122"), chain, sfKey)
        val kAnchor = kKey.derive(2) // sf0
        val nmaHeader = ((NmaStatus.OPERATIONAL.ordinal shl 6) or (1 shl 4) or
            (Cpks.NOMINAL.ordinal shl 1)).toByte()

        val mack = ByteArray(SubframeLayout.MACK_BYTES)
        val macseqInput = BitWriter(64)
            .put(svn.toLong(), 8)
            .put(sfMack.wn.toLong(), 12)
            .put(sfMack.tow.toLong(), 20)
            .toByteArray()
        val validMacseq = Bits.read(OsnmaCrypto.hmacSha256(kKey.data, macseqInput), 0, 12)
        Bits.write(mack, 40, 12, validMacseq)
        Bits.write(mack, 52, 4, 2L)
        val tag0Input = BitWriter(96)
            .put(svn.toLong(), 8)
            .put(sfMack.wn.toLong(), 12)
            .put(sfMack.tow.toLong(), 20)
            .put(1L, 8)
            .put(NmaStatus.OPERATIONAL.ordinal.toLong(), 2)
            .putBits(directCedBits, 0, NavDataStore.CED_BITS)
            .toByteArray()
        Bits.copy(OsnmaCrypto.hmacSha256(kKey.data, tag0Input), 0, mack, 0, 40)

        val mackKey = ByteArray(SubframeLayout.MACK_BYTES)
        Bits.copy(kKey.data, 0, mackKey, chain.keyOffsetBits, chain.keySizeBits)
        val dummyWord = ByteArray(16).also { Bits.write(it, 0, 6, 16L) }

        fun runCase(partialDirectFirst: Boolean) {
            val engine = OsnmaEngine(
                merkleRoot = null,
                storedKey = kAnchor.toStored(),
                config = OsnmaConfig.BASELINE.copy(reedSolomonRecovery = true)
            )
            if (partialDirectFirst) {
                // Direct WT 1-2 of fullIod=61, then 4 parity words of fullIod=127, then direct WT 3-4
                engine.feedPage(svn, sf0.addSeconds(1), buildInavPageFromWord(directGroup.words.getValue(1)))
                engine.feedPage(svn, sf0.addSeconds(3), buildInavPageFromWord(directGroup.words.getValue(2)))
                for ((i, wt) in listOf(17, 18, 19, 20).withIndex()) {
                    engine.feedPage(svn, sf0.addSeconds(5 + 2 * i), buildInavPageFromWord(otherGroup.words.getValue(wt)))
                }
                engine.feedPage(svn, sf0.addSeconds(13), buildInavPageFromWord(directGroup.words.getValue(3)))
                engine.feedPage(svn, sf0.addSeconds(15), buildInavPageFromWord(directGroup.words.getValue(4)))
                engine.feedPage(svn, sf0.addSeconds(17), buildInavPageFromWord(wt5))
            } else {
                // Complete direct WT 1-4 + WT 5 of fullIod=61, then 4 parity words of fullIod=127 in sf0
                for ((i, wt) in listOf(1, 2, 3, 4).withIndex()) {
                    engine.feedPage(svn, sf0.addSeconds(1 + 2 * i), buildInavPageFromWord(directGroup.words.getValue(wt)))
                }
                engine.feedPage(svn, sf0.addSeconds(9), buildInavPageFromWord(wt5))
                for ((i, wt) in listOf(17, 18, 19, 20).withIndex()) {
                    engine.feedPage(svn, sf0.addSeconds(11 + 2 * i), buildInavPageFromWord(otherGroup.words.getValue(wt)))
                }
            }
            for (p in 0..1) {
                val hdr = if (p == 0) nmaHeader else 0x01
                engine.feedPage(
                    svn,
                    sfMack.addSeconds(1 + 2 * p),
                    buildInavPageFromWord(dummyWord, hdr, mack.copyOfRange(p * 4, p * 4 + 4))
                )
            }
            for (p in 0 until SubframeLayout.PAGES) {
                val hdr = if (p == 0) nmaHeader else 0x01
                engine.feedPage(
                    svn,
                    sfKey.addSeconds(1 + 2 * p),
                    buildInavPageFromWord(dummyWord, hdr, mackKey.copyOfRange(p * 4, p * 4 + 4))
                )
            }
            engine.flushSubframe()

            assertEquals(0, engine.optimizationStatistics.rsWordsRecovered)
            assertEquals(1, engine.statistics.tagsOkAdkd0)
            assertEquals(0, engine.statistics.tagsFailed)
            assertTrue(engine.status().satellites.first { it.svn == svn }.cedAuthenticated)
        }

        runCase(partialDirectFirst = false)
        runCase(partialDirectFirst = true)
    }

    @Test
    fun navDataStore_directCedEvictsSameSubframeMismatchedRecoveredWords() {
        val svn = 5
        val sf0 = Gst(1400, 0)
        val sf1 = Gst(1400, 30)
        val wt5 = ByteArray(16).also { Bits.write(it, 0, 6, 5L); it[4] = 0x33 }
        val directGroup = walkAtomiumSvid34Group // fullIod=61
        val otherGroup = openSkySvid3Group // fullIod=127
        val expectedDirectBits = assembleCedBits(directGroup, wt5)

        // 1) Mismatched IOD: parity-only recovery of IOD 127 in sf1 followed by direct WT 1-2 of
        //    IOD 61 in sf1 evicts the recovered IOD 127 WT 3-4 so sf1 falls back to sf0's direct
        //    WT 3-4 (IOD 61) instead of mixing IOD 61 and IOD 127.
        run {
            val nav = NavDataStore()
            for (wt in 1..4) nav.feed(svn, sf0, directGroup.words.getValue(wt), direct = true)
            for (wt in 1..4) nav.feed(svn, sf1, otherGroup.words.getValue(wt), direct = false)
            nav.feed(svn, sf1, directGroup.words.getValue(1), direct = true)
            nav.feed(svn, sf1, directGroup.words.getValue(2), direct = true)
            nav.feed(svn, sf1, wt5, direct = true)

            val assembled = nav.cedAndStatus(svn, sf1)
            assertNotNull(assembled)
            assertArrayEquals(expectedDirectBits, assembled!!.bits)
            assertEquals(1, assembled.maxAge) // WT 3-4 from sf0 (age 1)
            assertEquals(directGroup.fullIod, nav.directCedIod(svn, sf0))
            assertEquals(directGroup.fullIod, nav.directCedIod(svn, sf1))
        }

        // 2) Matching IOD: recovered WT 3-4 of the same IOD 61 are preserved when direct WT 1-2
        //    of IOD 61 arrive in sf1, and directCedIod still reports earlier subframes after IOD change.
        run {
            val nav = NavDataStore()
            for (wt in 1..4) nav.feed(svn, sf0, directGroup.words.getValue(wt), direct = false)
            nav.feed(svn, sf0, directGroup.words.getValue(1), direct = true)
            nav.feed(svn, sf0, directGroup.words.getValue(2), direct = true)
            nav.feed(svn, sf0, wt5, direct = true)

            val assembled = nav.cedAndStatus(svn, sf0)
            assertNotNull(assembled)
            assertArrayEquals(expectedDirectBits, assembled!!.bits)
            assertEquals(0, assembled.maxAge)

            // Direct word from a newer IOD in sf1 must not lose sf0's directCedIod lookup
            nav.feed(svn, sf1, otherGroup.words.getValue(1), direct = true)
            assertEquals(directGroup.fullIod, nav.directCedIod(svn, sf0))
            assertEquals(otherGroup.fullIod, nav.directCedIod(svn, sf1))
        }
    }

    @Test
    fun engine_parityOnlyRecoveryBeforeDirectCed_evictedByLaterDirectCedInSameSubframe() {
        val svn = 5
        val sf0 = Gst(1400, 0)
        val sf1 = Gst(1400, 30)
        val sfMack = Gst(1400, 60) // Authenticates CED as of sf1
        val sfKey = Gst(1400, 90)
        val wt5 = ByteArray(16).also { Bits.write(it, 0, 6, 5L); it[4] = 0x88.toByte() }
        val directGroup = walkAtomiumSvid34Group // fullIod=61, iod2=1
        val otherGroup = openSkySvid3Group // fullIod=127, iod2=3
        val directCedBits = assembleCedBits(directGroup, wt5)

        val chain = TeslaChain(
            chainId = 1,
            hashFunction = HashFunction.SHA_256,
            macFunction = MacFunction.HMAC_SHA_256,
            keySizeBytes = 16,
            tagSizeBits = 40,
            macLookupTable = 33,
            alpha = 0x112233445566L
        )
        val kKey = TeslaKey(Bits.fromHex("445566778899AABBCCDDEEFF00112233"), chain, sfKey)
        val kAnchor = kKey.derive(3) // sf0
        val nmaHeader = ((NmaStatus.OPERATIONAL.ordinal shl 6) or (1 shl 4) or
            (Cpks.NOMINAL.ordinal shl 1)).toByte()

        val mack = ByteArray(SubframeLayout.MACK_BYTES)
        val macseqInput = BitWriter(64)
            .put(svn.toLong(), 8)
            .put(sfMack.wn.toLong(), 12)
            .put(sfMack.tow.toLong(), 20)
            .toByteArray()
        val validMacseq = Bits.read(OsnmaCrypto.hmacSha256(kKey.data, macseqInput), 0, 12)
        Bits.write(mack, 40, 12, validMacseq)
        Bits.write(mack, 52, 4, 2L) // COP = 2 (allows maxAge <= 1)
        val tag0Input = BitWriter(96)
            .put(svn.toLong(), 8)
            .put(sfMack.wn.toLong(), 12)
            .put(sfMack.tow.toLong(), 20)
            .put(1L, 8)
            .put(NmaStatus.OPERATIONAL.ordinal.toLong(), 2)
            .putBits(directCedBits, 0, NavDataStore.CED_BITS)
            .toByteArray()
        Bits.copy(OsnmaCrypto.hmacSha256(kKey.data, tag0Input), 0, mack, 0, 40)

        val mackKey = ByteArray(SubframeLayout.MACK_BYTES)
        Bits.copy(kKey.data, 0, mackKey, chain.keyOffsetBits, chain.keySizeBits)
        val dummyWord = ByteArray(16).also { Bits.write(it, 0, 6, 16L) }

        val engine = OsnmaEngine(
            merkleRoot = null,
            storedKey = kAnchor.toStored(),
            config = OsnmaConfig.BASELINE.copy(reedSolomonRecovery = true)
        )
        // sf0: direct WT 1..4 of IOD 61
        for ((i, wt) in listOf(1, 2, 3, 4).withIndex()) {
            engine.feedPage(svn, sf0.addSeconds(1 + 2 * i), buildInavPageFromWord(directGroup.words.getValue(wt)))
        }
        // sf1: parity-only WT 17..20 of mismatched IOD 127 arrive FIRST, then direct WT 1-2 + WT 5
        // of IOD 61 arrive later in sf1 (WT 3-4 dropped in sf1). Direct WT 1 must evict sf1's
        // recovered IOD 127 words so ADKD 0 verifies against IOD 61 (WT 1-2 sf1 + WT 3-4 sf0).
        for ((i, wt) in listOf(17, 18, 19, 20).withIndex()) {
            engine.feedPage(svn, sf1.addSeconds(1 + 2 * i), buildInavPageFromWord(otherGroup.words.getValue(wt)))
        }
        engine.feedPage(svn, sf1.addSeconds(9), buildInavPageFromWord(directGroup.words.getValue(1)))
        engine.feedPage(svn, sf1.addSeconds(11), buildInavPageFromWord(directGroup.words.getValue(2)))
        engine.feedPage(svn, sf1.addSeconds(13), buildInavPageFromWord(wt5))

        for (p in 0..1) {
            val hdr = if (p == 0) nmaHeader else 0x01
            engine.feedPage(
                svn,
                sfMack.addSeconds(1 + 2 * p),
                buildInavPageFromWord(dummyWord, hdr, mack.copyOfRange(p * 4, p * 4 + 4))
            )
        }
        for (p in 0 until SubframeLayout.PAGES) {
            val hdr = if (p == 0) nmaHeader else 0x01
            engine.feedPage(
                svn,
                sfKey.addSeconds(1 + 2 * p),
                buildInavPageFromWord(dummyWord, hdr, mackKey.copyOfRange(p * 4, p * 4 + 4))
            )
        }
        engine.flushSubframe()

        assertEquals(1, engine.statistics.tagsOkAdkd0)
        assertEquals(0, engine.statistics.tagsFailed)
        assertTrue(engine.status().satellites.first { it.svn == svn }.cedAuthenticated)
    }

    @Test
    fun store_parityOnlyFreshGroup_establishesNewEpochSharingSameIod2() {
        // Both groups share iod2 = 1: walkAtomiumSvid5Group (fullIod = 65) and
        // walkAtomiumSvid34Group (fullIod = 61).
        val epoch1 = walkAtomiumSvid5Group
        val epoch2 = walkAtomiumSvid34Group
        val svn = 5
        val sf0 = Gst(1400, 0)
        val sf1 = Gst(1400, 30)
        val sf2 = Gst(1400, 60)

        // 1) Parity-only IOD 65 in sf0 -> parity-only IOD 61 in sf1 must establish IOD 61
        //    (and subsequent parity-only IOD 61 refresh in sf2 continues working).
        run {
            val store = ReedSolomonCedStore()
            for (wt in 17..19) {
                assertTrue(store.feedRecovered(svn, sf0.addSeconds(1 + 2 * (wt - 17)), epoch1.words.getValue(wt)).isEmpty())
            }
            val rec1 = store.feedRecovered(svn, sf0.addSeconds(7), epoch1.words.getValue(20))
            assertEquals(setOf(1, 2, 3, 4), rec1.map { it.wordType }.toSet())
            rec1.forEach {
                assertEquals(sf0, it.subframe)
                assertArrayEquals(epoch1.words.getValue(it.wordType), it.word)
            }

            // First 3 parity words of epoch2 (mixed with old WT 20 from epoch1) must not emit
            for (wt in 17..19) {
                assertTrue(store.feedRecovered(svn, sf1.addSeconds(1 + 2 * (wt - 17)), epoch2.words.getValue(wt)).isEmpty())
            }
            // 4th parity word completes epoch2 -> must establish fullIod = 61 and emit WT 1-4
            val rec2 = store.feedRecovered(svn, sf1.addSeconds(7), epoch2.words.getValue(20))
            assertEquals(setOf(1, 2, 3, 4), rec2.map { it.wordType }.toSet())
            rec2.forEach {
                assertEquals(sf1, it.subframe)
                assertArrayEquals(epoch2.words.getValue(it.wordType), it.word)
            }

            // Follow-up fresh group for epoch2 in sf2 refreshes cleanly
            for (wt in 17..19) {
                assertTrue(store.feedRecovered(svn, sf2.addSeconds(1 + 2 * (wt - 17)), epoch2.words.getValue(wt)).isEmpty())
            }
            val rec3 = store.feedRecovered(svn, sf2.addSeconds(7), epoch2.words.getValue(20))
            assertEquals(setOf(1, 2, 3, 4), rec3.map { it.wordType }.toSet())
            rec3.forEach {
                assertEquals(sf2, it.subframe)
                assertArrayEquals(epoch2.words.getValue(it.wordType), it.word)
            }
        }

        // 2) Complete direct IOD 65 in sf0 -> parity-only IOD 61 in sf1 establishes IOD 61 and
        //    clears stale IOD 65 CED words so subsequent epoch2 recovery stays clean.
        run {
            val store = ReedSolomonCedStore()
            for (wt in 1..4) {
                assertTrue(store.feedRecovered(svn, sf0.addSeconds(1 + 2 * (wt - 1)), epoch1.words.getValue(wt)).isEmpty())
            }
            for (wt in 17..19) {
                assertTrue(store.feedRecovered(svn, sf1.addSeconds(1 + 2 * (wt - 17)), epoch2.words.getValue(wt)).isEmpty())
            }
            val rec = store.feedRecovered(svn, sf1.addSeconds(7), epoch2.words.getValue(20))
            assertEquals(setOf(1, 2, 3, 4), rec.map { it.wordType }.toSet())
            rec.forEach {
                assertEquals(sf1, it.subframe)
                assertArrayEquals(epoch2.words.getValue(it.wordType), it.word)
            }

            // In sf2, direct WT 1 + RS WT 17-19 of epoch2 refreshes WT 2-4 cleanly (no stale WT 2-4)
            assertTrue(store.feedRecovered(svn, sf2.addSeconds(1), epoch2.words.getValue(1)).isEmpty())
            assertTrue(store.feedRecovered(svn, sf2.addSeconds(3), epoch2.words.getValue(17)).isEmpty())
            assertTrue(store.feedRecovered(svn, sf2.addSeconds(5), epoch2.words.getValue(18)).isEmpty())
            val refreshed = store.feedRecovered(svn, sf2.addSeconds(7), epoch2.words.getValue(19))
            assertEquals(setOf(2, 3, 4), refreshed.map { it.wordType }.toSet())
            refreshed.forEach {
                assertEquals(sf2, it.subframe)
                assertArrayEquals(epoch2.words.getValue(it.wordType), it.word)
            }
        }

        // 3) Incomplete direct IOD 65 (WT 1-3 only) in sf0 -> parity-only IOD 61 in sf1 still
        //    switches to IOD 61 once all 4 fresher parity words arrive.
        run {
            val store = ReedSolomonCedStore()
            for (wt in 1..3) {
                assertTrue(store.feedRecovered(svn, sf0.addSeconds(1 + 2 * (wt - 1)), epoch1.words.getValue(wt)).isEmpty())
            }
            for (wt in 17..19) {
                assertTrue(store.feedRecovered(svn, sf1.addSeconds(1 + 2 * (wt - 17)), epoch2.words.getValue(wt)).isEmpty())
            }
            val rec = store.feedRecovered(svn, sf1.addSeconds(7), epoch2.words.getValue(20))
            assertEquals(setOf(1, 2, 3, 4), rec.map { it.wordType }.toSet())
            rec.forEach {
                assertEquals(sf1, it.subframe)
                assertArrayEquals(epoch2.words.getValue(it.wordType), it.word)
            }
        }

        // 4) Mixed-input groups remain rejected:
        //    (a) 1 parity of epoch1 (sf1) + 3 parity of epoch2 (sf2) after epoch1 in sf0.
        run {
            val store = ReedSolomonCedStore()
            for (wt in 17..20) {
                store.feedRecovered(svn, sf0.addSeconds(1 + 2 * (wt - 17)), epoch1.words.getValue(wt))
            }
            assertTrue(store.feedRecovered(svn, sf1.addSeconds(1), epoch1.words.getValue(17)).isEmpty())
            for (wt in 18..20) {
                assertTrue(store.feedRecovered(svn, sf2.addSeconds(1 + 2 * (wt - 18)), epoch2.words.getValue(wt)).isEmpty())
            }
        }
        //    (b) Same-subframe direct WT 1 of epoch1 + 4 parity words of epoch2 in sf1.
        run {
            val store = ReedSolomonCedStore()
            for (wt in 1..4) {
                store.feedRecovered(svn, sf0.addSeconds(1 + 2 * (wt - 1)), epoch1.words.getValue(wt))
            }
            assertTrue(store.feedRecovered(svn, sf1.addSeconds(1), epoch1.words.getValue(1)).isEmpty())
            for (wt in 17..20) {
                assertTrue(store.feedRecovered(svn, sf1.addSeconds(3 + 2 * (wt - 17)), epoch2.words.getValue(wt)).isEmpty())
            }
        }
    }

    @Test
    fun store_fullIodTransitionWithSameIod2_validatesRetainedParityBeforeClearing() {
        // Both groups share iod2 = 1: epoch1 (fullIod = 65) and epoch2 (fullIod = 61).
        val epoch1 = walkAtomiumSvid5Group
        val epoch2 = walkAtomiumSvid34Group
        val svn = 5
        val sf0 = Gst(1400, 0)
        val sf1 = Gst(1400, 30)

        // 1) Parity-only epoch1 in sf0 -> WT 17-19 of epoch2 then direct WT 1 of epoch2 in sf1
        //    must retain WT 17-19, drop verified WT 20 of epoch1, and recover WT 2-4 on WT 1.
        run {
            val store = ReedSolomonCedStore()
            for (wt in 17..19) {
                assertTrue(store.feedRecovered(svn, sf0.addSeconds(1 + 2 * (wt - 17)), epoch1.words.getValue(wt)).isEmpty())
            }
            val rec1 = store.feedRecovered(svn, sf0.addSeconds(7), epoch1.words.getValue(20))
            assertEquals(setOf(1, 2, 3, 4), rec1.map { it.wordType }.toSet())

            for (wt in 17..19) {
                assertTrue(store.feedRecovered(svn, sf1.addSeconds(1 + 2 * (wt - 17)), epoch2.words.getValue(wt)).isEmpty())
            }
            val rec2 = store.feedRecovered(svn, sf1.addSeconds(7), epoch2.words.getValue(1))
            assertEquals(setOf(2, 3, 4), rec2.map { it.wordType }.toSet())
            rec2.forEach {
                assertEquals(sf1, it.subframe)
                assertArrayEquals(epoch2.words.getValue(it.wordType), it.word)
            }
        }

        // 2) Direct WT 1-4 + unverified WT 20 of epoch1 in sf0 -> WT 17-19 + WT 1 of epoch2 in sf1
        //    must still recover WT 2-4 via the fresher 4-word subset and drop stale WT 20 of epoch1.
        run {
            val store = ReedSolomonCedStore()
            for (wt in 1..4) {
                assertTrue(store.feedRecovered(svn, sf0.addSeconds(1 + 2 * (wt - 1)), epoch1.words.getValue(wt)).isEmpty())
            }
            assertTrue(store.feedRecovered(svn, sf0.addSeconds(9), epoch1.words.getValue(20)).isEmpty())

            for (wt in 17..19) {
                assertTrue(store.feedRecovered(svn, sf1.addSeconds(1 + 2 * (wt - 17)), epoch2.words.getValue(wt)).isEmpty())
            }
            val rec = store.feedRecovered(svn, sf1.addSeconds(7), epoch2.words.getValue(1))
            assertEquals(setOf(2, 3, 4), rec.map { it.wordType }.toSet())
            rec.forEach {
                assertEquals(sf1, it.subframe)
                assertArrayEquals(epoch2.words.getValue(it.wordType), it.word)
            }
        }

        // 3) Partial matching parity (WT 17-18 of epoch2) retained across WT 1 transition so the
        //    4th word (WT 2 of epoch2) recovers WT 3-4 immediately.
        run {
            val store = ReedSolomonCedStore()
            for (wt in 17..20) {
                store.feedRecovered(svn, sf0.addSeconds(1 + 2 * (wt - 17)), epoch1.words.getValue(wt))
            }
            assertTrue(store.feedRecovered(svn, sf1.addSeconds(1), epoch2.words.getValue(17)).isEmpty())
            assertTrue(store.feedRecovered(svn, sf1.addSeconds(3), epoch2.words.getValue(18)).isEmpty())
            assertTrue(store.feedRecovered(svn, sf1.addSeconds(5), epoch2.words.getValue(1)).isEmpty())
            val rec = store.feedRecovered(svn, sf1.addSeconds(7), epoch2.words.getValue(2))
            assertEquals(setOf(3, 4), rec.map { it.wordType }.toSet())
            rec.forEach {
                assertEquals(sf1, it.subframe)
                assertArrayEquals(epoch2.words.getValue(it.wordType), it.word)
            }
        }

        // 4) Stale unverified parity from epoch1 fails validation against incoming epoch2 WT 1,
        //    is evicted cleanly, and subsequent epoch2 words recover normally.
        run {
            val store = ReedSolomonCedStore()
            for (wt in 1..4) {
                store.feedRecovered(svn, sf0.addSeconds(1 + 2 * (wt - 1)), epoch1.words.getValue(wt))
            }
            for (wt in 17..19) {
                assertTrue(store.feedRecovered(svn, sf0.addSeconds(9 + 2 * (wt - 17)), epoch1.words.getValue(wt)).isEmpty())
            }
            // Incoming WT 1 of epoch2 validates against stale WT 17-19 of epoch1, fails, and evicts them
            assertTrue(store.feedRecovered(svn, sf1.addSeconds(1), epoch2.words.getValue(1)).isEmpty())
            // Fresh WT 17-19 of epoch2 now complete recovery with the retained WT 1 of epoch2
            assertTrue(store.feedRecovered(svn, sf1.addSeconds(3), epoch2.words.getValue(17)).isEmpty())
            assertTrue(store.feedRecovered(svn, sf1.addSeconds(5), epoch2.words.getValue(18)).isEmpty())
            val rec = store.feedRecovered(svn, sf1.addSeconds(7), epoch2.words.getValue(19))
            assertEquals(setOf(2, 3, 4), rec.map { it.wordType }.toSet())
            rec.forEach {
                assertEquals(sf1, it.subframe)
                assertArrayEquals(epoch2.words.getValue(it.wordType), it.word)
            }
        }

        // 5) Retained candidate parity preserves its original reception timestamp so the 1800 s
        //    age guard still resets if the 4th word arrives >1800 s after the retained parity.
        run {
            val store = ReedSolomonCedStore()
            val t0 = Gst(1400, 0)
            for (wt in 17..20) {
                store.feedRecovered(svn, t0.addSeconds(1 + 2 * (wt - 17)), epoch1.words.getValue(wt))
            }
            assertTrue(store.feedRecovered(svn, t0.addSeconds(30), epoch2.words.getValue(17)).isEmpty())
            assertTrue(store.feedRecovered(svn, t0.addSeconds(32), epoch2.words.getValue(18)).isEmpty())
            // WT 1 at t0 + 1700 retains WT 17-18 with firstUpdateGst = t0 + 30
            assertTrue(store.feedRecovered(svn, t0.addSeconds(1700), epoch2.words.getValue(1)).isEmpty())
            // t0 + 1835 is 1805 s after retained WT 17 (t0 + 30) -> exceeds 1800 s limit and resets!
            assertTrue(store.feedRecovered(svn, t0.addSeconds(1835), epoch2.words.getValue(19)).isEmpty())
        }
    }
}
