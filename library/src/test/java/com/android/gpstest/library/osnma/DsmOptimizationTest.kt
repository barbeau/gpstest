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
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.Signature
import java.security.interfaces.ECPublicKey

class DsmOptimizationTest {

    private fun captureRealKroot(): BuiltInKroot {
        var captured: BuiltInKroot? = null
        val engine = OsnmaEngine(
            Bits.fromHex(TestVectors.MERKLE_ROOT_1),
            listOf(TestVectors.publicKey1()),
            object : OsnmaEngine.Listener {
                override fun onKrootVerified(kroot: BuiltInKroot) {
                    captured = kroot
                }
            }
        )
        for (p in TestVectors.configuration1()) {
            engine.feedPage(p.svn, p.gst, p.page)
            if (captured != null) break
        }
        return requireNotNull(captured) { "Expected DSM-KROOT in configuration1 test vectors" }
    }

    @Test
    fun dsmKroot_signatureEndByte_matchesRealAndSyntheticBlocks() {
        val real = captureRealKroot()
        val dsm = DsmKroot(real.dsmKroot)
        val block0 = real.dsmKroot.copyOf(DsmAssembler.BLOCK_BYTES)

        // Configuration 1: 8 blocks (104 bytes), 128-bit KROOT (16 bytes), P-256 signature (64 bytes)
        assertEquals(104, dsm.data.size)
        assertEquals(93, dsm.signatureEndByte)
        assertEquals(93, DsmKroot.signatureEndByte(block0))

        // Synthetic P-521 block 0: nb = 7 -> 13 blocks (169 bytes), ks = 4 -> 128-bit key (16 bytes),
        // 13 + 16 + 132 = 161 bytes (8 padding bytes)
        val p521Block0 = ByteArray(DsmAssembler.BLOCK_BYTES)
        Bits.write(p521Block0, 0, 4, 7L)
        Bits.write(p521Block0, 16, 4, 4L)
        assertEquals(161, DsmKroot.signatureEndByte(p521Block0))
        assertEquals(161, DsmKroot(p521Block0.copyOf(13 * DsmAssembler.BLOCK_BYTES)).signatureEndByte)

        // Reserved key size (ks = 15) -> null
        val reservedKs = block0.copyOf()
        Bits.write(reservedKs, 16, 4, 0xFL)
        assertNull(DsmKroot.signatureEndByte(reservedKs))

        // Reserved number of blocks (nb = 0 and nb = 9) -> null
        val reservedNb0 = block0.copyOf()
        Bits.write(reservedNb0, 0, 4, 0L)
        assertNull(DsmKroot.signatureEndByte(reservedNb0))

        val reservedNb9 = block0.copyOf()
        Bits.write(reservedNb9, 0, 4, 9L)
        assertNull(DsmKroot.signatureEndByte(reservedNb9))

        // Valid nb and ks that fit neither P-256 (64) nor P-521 (132) signature length -> null
        val impossible = ByteArray(DsmAssembler.BLOCK_BYTES)
        Bits.write(impossible, 0, 4, 1L) // 7 blocks = 91 bytes
        Bits.write(impossible, 16, 4, 8L) // 256-bit key = 32 bytes -> remaining 46 bytes
        assertNull(DsmKroot.signatureEndByte(impossible))

        // Block shorter than 13 bytes -> null
        assertNull(DsmKroot.signatureEndByte(ByteArray(12)))
    }

    @Test
    fun dsmKroot_paddingOk_handlesFullZeroPartialAndCorruptedPadding() {
        val real = captureRealKroot()
        val header = NmaHeader(real.nmaHeader)
        val fullDsm = DsmKroot(real.dsmKroot)
        val sigEnd = fullDsm.signatureEndByte!!
        val padLen = real.dsmKroot.size - sigEnd
        assertEquals(11, padLen)
        val fullMask = (1 shl padLen) - 1

        // Full padding checks pass with default (-1) and explicit full mask
        assertTrue(fullDsm.paddingOk(header))
        assertTrue(fullDsm.paddingOk(header, fullMask))

        // Zero received padding bytes: passes with mask 0, fails with default mask
        val strippedBytes = real.dsmKroot.copyOf()
        for (i in sigEnd until strippedBytes.size) strippedBytes[i] = 0
        val stripped = DsmKroot(strippedBytes)
        assertTrue(stripped.paddingOk(header, 0))
        assertFalse(stripped.paddingOk(header))

        // Partial padding: first 3 bytes present, remaining 8 zeroed
        val partialBytes = real.dsmKroot.copyOf()
        for (i in sigEnd + 3 until partialBytes.size) partialBytes[i] = 0
        val partialMask = 0b111
        assertTrue(DsmKroot(partialBytes).paddingOk(header, partialMask))

        // Corrupted received padding byte fails
        val badReceived = partialBytes.copyOf()
        badReceived[sigEnd + 1] = (badReceived[sigEnd + 1].toInt() xor 0x01).toByte()
        assertFalse(DsmKroot(badReceived).paddingOk(header, partialMask))

        // Corrupted unreceived padding byte is ignored and passes
        val badUnreceived = partialBytes.copyOf()
        badUnreceived[sigEnd + 5] = (badUnreceived[sigEnd + 5].toInt() xor 0xFF).toByte()
        assertTrue(DsmKroot(badUnreceived).paddingOk(header, partialMask))
    }

    @Test
    fun dsmKroot_withFilledPadding_reconstructsExactOriginalBytes() {
        val real = captureRealKroot()
        val header = NmaHeader(real.nmaHeader)
        val sigEnd = DsmKroot(real.dsmKroot).signatureEndByte!!

        val strippedBytes = real.dsmKroot.copyOf()
        for (i in sigEnd until strippedBytes.size) strippedBytes[i] = 0
        val stripped = DsmKroot(strippedBytes)

        val reconstructed = stripped.withFilledPadding(header)
        assertArrayEquals(real.dsmKroot, reconstructed)
        assertTrue(DsmKroot(reconstructed).paddingOk(header))
        // Original backing array is left untouched
        for (i in sigEnd until strippedBytes.size) {
            assertEquals(0.toByte(), stripped.data[i])
        }
    }

    @Test
    fun dsmAssembler_blockInferenceRules() {
        // blockAfter with known numBlocks
        assertEquals(4, DsmAssembler.blockAfter(3, 8, isPkr = false))
        assertEquals(0, DsmAssembler.blockAfter(7, 8, isPkr = false))
        assertEquals(0, DsmAssembler.blockAfter(12, 13, isPkr = true))
        assertNull(DsmAssembler.blockAfter(8, 8, isPkr = false))
        assertNull(DsmAssembler.blockAfter(9, 8, isPkr = false))
        assertNull(DsmAssembler.blockAfter(-1, 8, isPkr = false))

        // blockAfter with unknown numBlocks: never wraps across shortest message end
        assertEquals(6, DsmAssembler.blockAfter(5, null, isPkr = false))
        assertNull(DsmAssembler.blockAfter(6, null, isPkr = false))
        assertEquals(12, DsmAssembler.blockAfter(11, null, isPkr = true))
        assertNull(DsmAssembler.blockAfter(12, null, isPkr = true))
        assertNull(DsmAssembler.blockAfter(-1, null, isPkr = false))

        // blockBefore
        assertEquals(3, DsmAssembler.blockBefore(4, 8))
        assertEquals(7, DsmAssembler.blockBefore(0, 8))
        assertEquals(12, DsmAssembler.blockBefore(0, 13))
        assertEquals(3, DsmAssembler.blockBefore(4, null))
        assertNull(DsmAssembler.blockBefore(0, null))
        assertNull(DsmAssembler.blockBefore(8, 8))
        assertNull(DsmAssembler.blockBefore(9, 8))
        assertNull(DsmAssembler.blockBefore(-1, null))
    }

    @Test
    fun dsmAssembler_inferredPrecedenceDropAndExport() {
        val real = captureRealKroot()
        val krootBytes = real.dsmKroot
        val dsmId = 3
        val assembler = DsmAssembler()

        // Confirmed byte cannot be overwritten by an inferred byte
        assembler.write(dsmId, 0, 0, krootBytes[0], inferred = false)
        assembler.write(dsmId, 0, 0, (krootBytes[0].toInt() xor 0xFF).toByte(), inferred = true)
        assertEquals(0, assembler.dropInferred(dsmId))

        // Inferred byte is overwritten by a later confirmed byte and clears inferredMasks
        assembler.write(dsmId, 0, 1, (krootBytes[1].toInt() xor 0xFF).toByte(), inferred = true)
        assembler.write(dsmId, 0, 1, krootBytes[1], inferred = false)
        assertEquals(0, assembler.dropInferred(dsmId))

        // Write inferred bytes in block 1 and verify export() excludes them
        assembler.write(dsmId, 1, 0, 0x11, inferred = true)
        assembler.write(dsmId, 1, 1, 0x22, inferred = true)
        assembler.write(dsmId, 0, 2, 0x33, inferred = true)

        val exported = assembler.export()
        val restored = DsmAssembler()
        restored.import(exported)
        // Only block 0 bytes 0 and 1 were confirmed; block 1 had only inferred bytes
        val expectedOnlyConfirmed = DsmAssembler().apply {
            write(dsmId, 0, 0, krootBytes[0])
            write(dsmId, 0, 1, krootBytes[1])
        }.export()
        assertEquals(expectedOnlyConfirmed, exported)
        assertEquals(0, restored.dropInferred(dsmId))

        // Entry containing only inferred bytes exports empty string
        val inferredOnly = DsmAssembler()
        inferredOnly.write(5, 2, 0, 0x42, inferred = true)
        assertEquals("", inferredOnly.export())

        // dropInferred evicts only inferred bytes and preserves confirmed bytes
        assertEquals(3, assembler.dropInferred(dsmId))
        assertEquals(0, assembler.dropInferred(dsmId))

        // Finish writing remaining confirmed bytes (0..103 except already-confirmed 0, 1)
        var completed: DsmAssembler.Completed? = null
        for (pos in 2 until krootBytes.size) {
            val res = assembler.write(
                dsmId,
                pos / DsmAssembler.BLOCK_BYTES,
                pos % DsmAssembler.BLOCK_BYTES,
                krootBytes[pos],
                inferred = false
            )
            if (res != null) completed = res
        }
        assertNotNull(completed)
        assertArrayEquals(krootBytes, completed!!.data)
    }

    @Test
    fun dsmAssembler_restoredBytesProtectedAgainstInferredWrites() {
        val dsmId = 2
        val original = DsmAssembler().apply {
            write(dsmId, 0, 5, 0xAA.toByte())
        }.export()

        val assembler = DsmAssembler()
        assembler.import(original)

        // An inferred write must NOT overwrite a restored byte
        assembler.write(dsmId, 0, 5, 0xBB.toByte(), inferred = true)
        assertEquals(original, assembler.export())
        assertEquals(0, assembler.dropInferred(dsmId))
        assertEquals(original, assembler.export())

        // A confirmed live write still overwrites the restored byte and survives dropRestored()
        assembler.write(dsmId, 0, 5, 0xCC.toByte(), inferred = false)
        assembler.dropRestored(dsmId)
        val expectedConfirmed = DsmAssembler().apply {
            write(dsmId, 0, 5, 0xCC.toByte())
        }.export()
        assertEquals(expectedConfirmed, assembler.export())
    }

    @Test
    fun dsmAssembler_inferredCompletionRecoversAfterDrop() {
        val real = captureRealKroot()
        val krootBytes = real.dsmKroot
        val dsmId = 2
        val assembler = DsmAssembler()

        // Write bytes 0..102 confirmed, and byte 103 as a corrupted inferred byte
        for (pos in 0 until krootBytes.size - 1) {
            assertNull(
                assembler.write(
                    dsmId,
                    pos / DsmAssembler.BLOCK_BYTES,
                    pos % DsmAssembler.BLOCK_BYTES,
                    krootBytes[pos]
                )
            )
        }
        val badLast = (krootBytes[103].toInt() xor 0xFF).toByte()
        val first = assembler.write(dsmId, 7, 12, badLast, inferred = true)
        assertNotNull(first)

        // Evict inferred byte and supply the confirmed byte
        assertEquals(1, assembler.dropInferred(dsmId))
        val second = assembler.write(dsmId, 7, 12, krootBytes[103], inferred = false)
        assertNotNull(second)
        assertArrayEquals(krootBytes, second!!.data)
    }

    @Test
    fun dsmAssembler_markVerified_clearsInferredAndAllowsNewEditionWithSameDsmId() {
        val real = captureRealKroot()
        val krootBytes = real.dsmKroot
        val sigEnd = DsmKroot(krootBytes).signatureEndByte!!
        val dsmId = 1
        val assembler = DsmAssembler()

        // Assemble KROOT with block 3 arriving via inferred header
        var completed: DsmAssembler.Completed? = null
        for (pos in 0 until sigEnd) {
            val blockId = pos / DsmAssembler.BLOCK_BYTES
            val res = assembler.write(
                dsmId,
                blockId,
                pos % DsmAssembler.BLOCK_BYTES,
                krootBytes[pos],
                inferred = blockId == 3,
                krootPaddingSkip = true
            )
            if (res != null) completed = res
        }
        assertNotNull(completed)

        // markVerified clears inferredMasks on 0 until sigEnd so export() keeps them and dropInferred() is 0
        assembler.markVerified(dsmId, completed!!.data.copyOf(sigEnd))
        assertEquals(0, assembler.dropInferred(dsmId))
        assertTrue(assembler.export().contains("3=1fff/"))

        // Repeated bytes and trailing padding of Edition 1 do not re-trigger
        for (pos in 0 until krootBytes.size) {
            assertNull(
                assembler.write(
                    dsmId,
                    pos / DsmAssembler.BLOCK_BYTES,
                    pos % DsmAssembler.BLOCK_BYTES,
                    krootBytes[pos],
                    krootPaddingSkip = true
                )
            )
        }

        // An inferred byte cannot overwrite verified Edition 1
        assertNull(
            assembler.write(
                dsmId,
                2,
                0,
                (krootBytes[2 * DsmAssembler.BLOCK_BYTES].toInt() xor 0xFF).toByte(),
                inferred = true,
                krootPaddingSkip = true
            )
        )

        // A new KROOT edition with the same dsmId arriving via confirmed bytes IS emitted
        val edition2 = krootBytes.copyOf()
        edition2[2 * DsmAssembler.BLOCK_BYTES] =
            (edition2[2 * DsmAssembler.BLOCK_BYTES].toInt() xor 0x5A).toByte()
        val emittedEdition2 = assembler.write(
            dsmId,
            2,
            0,
            edition2[2 * DsmAssembler.BLOCK_BYTES],
            inferred = false,
            krootPaddingSkip = true
        )
        assertNotNull(emittedEdition2)
        assertEquals(edition2[2 * DsmAssembler.BLOCK_BYTES], emittedEdition2!!.data[2 * DsmAssembler.BLOCK_BYTES])
    }

    @Test
    fun dsmAssembler_krootPaddingSkip_completesAtSignatureEndAndSuppressesTrailingPadding() {
        val real = captureRealKroot()
        val header = NmaHeader(real.nmaHeader)
        val krootBytes = real.dsmKroot
        val sigEnd = DsmKroot(krootBytes).signatureEndByte!!
        assertEquals(93, sigEnd)

        // With krootPaddingSkip = true: completes at byte 92 (block 7, index 1)
        val skipAssembler = DsmAssembler()
        val dsmId = 1
        for (pos in 0 until sigEnd - 1) {
            assertNull(
                skipAssembler.write(
                    dsmId,
                    pos / DsmAssembler.BLOCK_BYTES,
                    pos % DsmAssembler.BLOCK_BYTES,
                    krootBytes[pos],
                    krootPaddingSkip = true
                )
            )
        }
        assertEquals(8, skipAssembler.knownBlockCount(dsmId))

        val completed = skipAssembler.write(
            dsmId,
            (sigEnd - 1) / DsmAssembler.BLOCK_BYTES,
            (sigEnd - 1) % DsmAssembler.BLOCK_BYTES,
            krootBytes[sigEnd - 1],
            krootPaddingSkip = true
        )
        assertNotNull(completed)
        assertEquals(dsmId, completed!!.id)
        assertFalse(completed.isPkr)
        assertEquals(104, completed.data.size)
        assertEquals(0, completed.receivedPaddingMask)
        assertTrue(completed.hasMissingPadding)

        val dsm = DsmKroot(completed.data)
        assertTrue(dsm.paddingOk(header, completed.receivedPaddingMask))
        assertArrayEquals(krootBytes, dsm.withFilledPadding(header))

        // Mark verified: trailing padding bytes 93..103 must NOT re-trigger completion
        skipAssembler.markVerified(dsmId, completed.data.copyOf(sigEnd))
        for (pos in sigEnd until krootBytes.size) {
            assertNull(
                skipAssembler.write(
                    dsmId,
                    pos / DsmAssembler.BLOCK_BYTES,
                    pos % DsmAssembler.BLOCK_BYTES,
                    krootBytes[pos],
                    krootPaddingSkip = true
                )
            )
        }

        // With krootPaddingSkip = false: waits until all 104 bytes arrive
        val fullAssembler = DsmAssembler()
        for (pos in 0 until krootBytes.size - 1) {
            assertNull(
                fullAssembler.write(
                    dsmId,
                    pos / DsmAssembler.BLOCK_BYTES,
                    pos % DsmAssembler.BLOCK_BYTES,
                    krootBytes[pos],
                    krootPaddingSkip = false
                )
            )
        }
        val fullCompleted = fullAssembler.write(dsmId, 7, 12, krootBytes[103], krootPaddingSkip = false)
        assertNotNull(fullCompleted)
        assertEquals(-1, fullCompleted!!.receivedPaddingMask)
        assertFalse(fullCompleted.hasMissingPadding)
        assertArrayEquals(krootBytes, fullCompleted.data)
    }

    @Test
    fun dsmAssembler_krootPaddingSkip_tracksPartialPaddingMask() {
        val real = captureRealKroot()
        val krootBytes = real.dsmKroot
        val sigEnd = DsmKroot(krootBytes).signatureEndByte!!
        val assembler = DsmAssembler()
        val dsmId = 4

        // Deliver two padding bytes (offsets 0 and 2 into padding) before finishing signature
        assertNull(assembler.write(dsmId, 7, 2, krootBytes[sigEnd], krootPaddingSkip = true))
        assertNull(assembler.write(dsmId, 7, 4, krootBytes[sigEnd + 2], krootPaddingSkip = true))

        var completed: DsmAssembler.Completed? = null
        for (pos in 0 until sigEnd) {
            val res = assembler.write(
                dsmId,
                pos / DsmAssembler.BLOCK_BYTES,
                pos % DsmAssembler.BLOCK_BYTES,
                krootBytes[pos],
                krootPaddingSkip = true
            )
            if (res != null) completed = res
        }
        assertNotNull(completed)
        assertEquals(0b101, completed!!.receivedPaddingMask)
        assertTrue(completed!!.hasMissingPadding)

        // Without markVerified, receiving a new padding byte (even 0x00) updates the mask and retries
        val retry = assembler.write(dsmId, 7, 3, 0, krootPaddingSkip = true)
        assertNotNull(retry)
        assertEquals(0b111, retry!!.receivedPaddingMask)
    }

    @Test
    fun dsmAssembler_expireStale_enforcesKrootAndPkrLimitsAndKeepsVerified() {
        val t0 = Gst(1251, 277200)
        val assembler = DsmAssembler()

        // Incomplete KROOT (dsmId = 3), incomplete PKR (dsmId = 12), and verified KROOT (dsmId = 5)
        assembler.write(3, 0, 1, 0x01, subframe = t0)
        assembler.write(12, 0, 1, 0x02, subframe = t0)
        assembler.write(5, 0, 0, 0x03, subframe = t0)
        assertTrue(assembler.markVerified(5, byteArrayOf(0x03)))

        // Exactly at 3600 s (1 h): KROOT still kept
        assertEquals(0, assembler.expireStale(t0.addSeconds(DsmAssembler.KROOT_EXPIRY_SECONDS)))
        assertNotNull(assembler.progress(3))
        assertNotNull(assembler.progress(12))
        assertNotNull(assembler.progress(5))

        // Past 3600 s: incomplete KROOT expires, PKR and verified KROOT stay
        assertEquals(1, assembler.expireStale(t0.addSeconds(DsmAssembler.KROOT_EXPIRY_SECONDS + 30)))
        assertNull(assembler.progress(3))
        assertNotNull(assembler.progress(12))
        assertNotNull(assembler.progress(5))

        // Exactly at 46800 s (13 h): PKR still kept
        assertEquals(0, assembler.expireStale(t0.addSeconds(DsmAssembler.PKR_EXPIRY_SECONDS)))
        assertNotNull(assembler.progress(12))
        assertNotNull(assembler.progress(5))

        // Past 46800 s: incomplete PKR expires, verified KROOT still kept
        assertEquals(1, assembler.expireStale(t0.addSeconds(DsmAssembler.PKR_EXPIRY_SECONDS + 30)))
        assertNull(assembler.progress(12))
        assertNotNull(assembler.progress(5))

        // write() with a later subframe automatically triggers expireStale
        assembler.write(6, 0, 1, 0x04, subframe = t0)
        assertNotNull(assembler.progress(6))
        assembler.write(7, 0, 1, 0x05, subframe = t0.addSeconds(DsmAssembler.KROOT_EXPIRY_SECONDS + 30))
        assertNull(assembler.progress(6))
        assertNotNull(assembler.progress(7))
    }

    @Test
    fun dsmAssembler_expireStale_handlesImportedFailedNegativeDeltaAndWeekRollover() {
        val real = captureRealKroot()
        val t0 = Gst(1251, Gst.SECS_IN_WEEK - 30) // 30 s before week rollover

        // 1) Imported restored entries (firstSeenSubframe == null) are stamped on first expireStale
        //    and expire after 1 h (KROOT) / 13 h (PKR), across a week boundary
        val saved = DsmAssembler().apply {
            write(2, 0, 1, 0x11)
            write(12, 0, 1, 0x22)
        }.export()
        val imported = DsmAssembler()
        imported.import(saved)
        // First expireStale stamps firstSeenSubframe = t0 without removing
        assertEquals(0, imported.expireStale(t0))
        // Negative GST delta does not spuriously expire
        assertEquals(0, imported.expireStale(t0.addSeconds(-7200)))
        assertNotNull(imported.progress(2))
        assertNotNull(imported.progress(12))
        // Exactly 1 h later (across week rollover to WN 1252 TOW 3570): still kept
        assertEquals(0, imported.expireStale(t0.addSeconds(DsmAssembler.KROOT_EXPIRY_SECONDS)))
        assertNotNull(imported.progress(2))
        // 1 h + 30 s (WN 1252 TOW 3600): imported KROOT expires, imported PKR stays
        assertEquals(1, imported.expireStale(t0.addSeconds(DsmAssembler.KROOT_EXPIRY_SECONDS + 30)))
        assertNull(imported.progress(2))
        assertNotNull(imported.progress(12))
        // 13 h + 30 s: imported PKR expires
        assertEquals(1, imported.expireStale(t0.addSeconds(DsmAssembler.PKR_EXPIRY_SECONDS + 30)))
        assertNull(imported.progress(12))

        // 2) Completed-but-unverified (failed or pending) DSM has lastProcessed != null,
        //    verifiedSigned == null -> MUST still expire after 1 h
        val unverified = DsmAssembler()
        var completed: DsmAssembler.Completed? = null
        for (pos in real.dsmKroot.indices) {
            val res = unverified.write(
                4,
                pos / DsmAssembler.BLOCK_BYTES,
                pos % DsmAssembler.BLOCK_BYTES,
                real.dsmKroot[pos],
                subframe = t0
            )
            if (res != null) completed = res
        }
        assertNotNull(completed)
        assertEquals(1, unverified.expireStale(t0.addSeconds(DsmAssembler.KROOT_EXPIRY_SECONDS + 30)))
        assertNull(unverified.progress(4))
    }

    private fun flipHkrootByte(page: InavPage): InavPage {
        val bits = page.toByteArray()
        // OSNMA starts at bit 132; HKROOT byte is bits 132..139
        Bits.set(bits, 132, 1 - Bits.get(bits, 132))
        val crc = Crc24q.compute(bits, 0, 196)
        Bits.write(bits, 196, 24, crc.toLong())
        val tampered = InavPage.fromAndroid(bits)!!
        assertTrue(tampered.crcOk)
        return tampered
    }

    /**
     * Maps every (subframe, svn) in Configuration 1 that transmits a DSM-KROOT page 1 to its
     * (dsmId, blockId).
     */
    private fun krootHeadersBySubframe(pages: List<TestVectors.Page>): Map<Pair<Gst, Int>, Pair<Int, Int>> {
        val map = HashMap<Pair<Gst, Int>, Pair<Int, Int>>()
        for (p in pages) {
            if (p.page.osnmaEmpty) continue
            if (SubframeLayout.pageOf(p.gst) != 1) continue
            val hdr = p.page.osnma[0].toInt() and 0xFF
            val dsmId = hdr ushr 4
            val blockId = hdr and 0xF
            if (dsmId < 12) map[p.gst.subframe() to p.svn] = dsmId to blockId
        }
        return map
    }

    @Test
    fun engine_headerInference_forwardAndBackwardRecoverHiddenPage1() {
        val pages = TestVectors.configuration1()
        val headers = krootHeadersBySubframe(pages)
        val targetBlock = 3

        // Pick a (subframe, svn) transmitting KROOT block 3 whose previous subframe also has a
        // confirmed header for the same dsmId (for forward inference), AND whose next subframe also
        // has a confirmed header (for backward inference).
        val candidate = headers.entries.first { (key, value) ->
            val (sf, svn) = key
            val (dsmId, blockId) = value
            val prev = headers[sf.addSubframes(-1) to svn]
            val next = headers[sf.addSubframes(1) to svn]
            val hasOtherInSf = headers.any { (k, v) -> k.first == sf && k.second != svn && v.first == dsmId }
            blockId == targetBlock && prev?.first == dsmId && next?.first == dsmId && hasOtherInSf
        }
        val (targetSf, targetSvn) = candidate.key
        val inferenceOnly = OsnmaConfig.BASELINE.copy(dsmHeaderInference = true)

        // 1) Forward inference: drop ALL data pages of targetBlock from every other (sf, svn), and
        //    hide page 1 on (targetSf, targetSvn). BASELINE misses targetBlock completely; header
        //    inference recovers it from targetSf - 1 and verifies KROOT.
        val fwdEngine = OsnmaEngine(
            Bits.fromHex(TestVectors.MERKLE_ROOT_1),
            listOf(TestVectors.publicKey1()),
            config = inferenceOnly
        )
        val fwdBase = OsnmaEngine(
            Bits.fromHex(TestVectors.MERKLE_ROOT_1),
            listOf(TestVectors.publicKey1()),
            config = OsnmaConfig.BASELINE
        )
        for (p in pages) {
            val sf = p.gst.subframe()
            val pageIdx = SubframeLayout.pageOf(p.gst)
            val hdr = headers[sf to p.svn]
            if (hdr?.second == targetBlock) {
                if (sf == targetSf && p.svn == targetSvn) {
                    if (pageIdx == 1) continue // Hide page 1 on sole surviving source
                } else {
                    if (pageIdx >= 2) continue // Suppress all other copies of targetBlock
                }
            }
            fwdEngine.feedPage(p.svn, p.gst, p.page)
            fwdBase.feedPage(p.svn, p.gst, p.page)
        }
        fwdEngine.flushSubframe()
        fwdBase.flushSubframe()

        assertTrue(
            "Expected forward DSM header inference",
            fwdEngine.optimizationStatistics.dsmHeadersInferred >= 1
        )
        assertEquals(1, fwdEngine.statistics.krootVerified)
        assertEquals(0, fwdEngine.statistics.krootFailed)
        assertEquals(0, fwdEngine.optimizationStatistics.dsmBytesEvicted)
        assertEquals(0, fwdEngine.statistics.tagsFailed)
        assertEquals(0, fwdBase.statistics.krootVerified)

        // 2) Backward inference (30 s): also hide page 1 on (targetSf - 1, targetSvn) so forward
        //    inference cannot fire; the engine holds back (targetSf, targetSvn) and resolves it
        //    when (targetSf + 1, targetSvn) provides its confirmed page 1.
        val bwdEngine = OsnmaEngine(
            Bits.fromHex(TestVectors.MERKLE_ROOT_1),
            listOf(TestVectors.publicKey1()),
            config = inferenceOnly
        )
        for (p in pages) {
            val sf = p.gst.subframe()
            val pageIdx = SubframeLayout.pageOf(p.gst)
            val hdr = headers[sf to p.svn]
            if (sf == targetSf.addSubframes(-1) && p.svn == targetSvn && pageIdx == 1) continue
            if (hdr?.second == targetBlock) {
                if (sf == targetSf && p.svn == targetSvn) {
                    if (pageIdx == 1) continue
                } else {
                    if (pageIdx >= 2) continue
                }
            }
            bwdEngine.feedPage(p.svn, p.gst, p.page)
        }
        bwdEngine.flushSubframe()

        assertTrue(
            "Expected backward DSM header inference",
            bwdEngine.optimizationStatistics.dsmHeadersInferred >= 1
        )
        assertEquals(1, bwdEngine.statistics.krootVerified)
        assertEquals(0, bwdEngine.statistics.krootFailed)
        assertEquals(0, bwdEngine.optimizationStatistics.dsmBytesEvicted)
        assertEquals(0, bwdEngine.statistics.tagsFailed)
    }

    @Test
    fun engine_krootPaddingSkip_verifiesAndReconstructsCanonicalAndRejectsBadReceivedPadding() {
        val pages = TestVectors.configuration1()
        val headers = krootHeadersBySubframe(pages)
        val canonicalReal = captureRealKroot()
        val paddingSkipOnly = OsnmaConfig.BASELINE.copy(krootPaddingSkip = true)

        // Drop pages 4..14 (all 11 trailing SHA-256 padding bytes) on every block-7 subframe
        var captured: BuiltInKroot? = null
        val engine = OsnmaEngine(
            Bits.fromHex(TestVectors.MERKLE_ROOT_1),
            listOf(TestVectors.publicKey1()),
            listener = object : OsnmaEngine.Listener {
                override fun onKrootVerified(kroot: BuiltInKroot) {
                    captured = kroot
                }
            },
            config = paddingSkipOnly
        )
        val baseline = OsnmaEngine(
            Bits.fromHex(TestVectors.MERKLE_ROOT_1),
            listOf(TestVectors.publicKey1()),
            config = OsnmaConfig.BASELINE
        )
        for (p in pages) {
            val hdr = headers[p.gst.subframe() to p.svn]
            if (hdr?.second == 7 && SubframeLayout.pageOf(p.gst) >= 4) continue
            engine.feedPage(p.svn, p.gst, p.page)
            baseline.feedPage(p.svn, p.gst, p.page)
        }

        assertEquals(1, engine.statistics.krootVerified)
        assertEquals(1, engine.optimizationStatistics.krootVerifiedWithoutPadding)
        assertEquals(0, engine.statistics.krootFailed)
        assertEquals(0, engine.statistics.tagsFailed)
        assertTrue(engine.statistics.tagsOk > 1000)
        assertNotNull(captured)
        assertEquals(canonicalReal.nmaHeader, captured!!.nmaHeader)
        assertArrayEquals(canonicalReal.dsmKroot, captured!!.dsmKroot)
        // BASELINE cannot complete KROOT without trailing padding pages
        assertEquals(0, baseline.statistics.krootVerified)
        assertEquals(0, baseline.statistics.tagsOk)

        // Corrupt received padding byte (page 4 of block 7) while dropping pages 5..14 -> must fail
        val badPadEngine = OsnmaEngine(
            Bits.fromHex(TestVectors.MERKLE_ROOT_1),
            listOf(TestVectors.publicKey1()),
            config = paddingSkipOnly
        )
        for (p in pages) {
            val hdr = headers[p.gst.subframe() to p.svn]
            val pageIdx = SubframeLayout.pageOf(p.gst)
            if (hdr?.second == 7 && pageIdx >= 5) continue
            val pageToFeed = if (hdr?.second == 7 && pageIdx == 4) {
                flipHkrootByte(p.page)
            } else {
                p.page
            }
            badPadEngine.feedPage(p.svn, p.gst, pageToFeed)
        }
        assertEquals(0, badPadEngine.statistics.krootVerified)
        assertTrue(badPadEngine.statistics.krootFailed > 0)
    }

    @Test
    fun engine_corruptedInferredByte_evictsWithWarningAndRecoversOnConfirmedByte() {
        val pages = TestVectors.configuration1()
        val headers = krootHeadersBySubframe(pages)
        val targetBlock = 2

        val candidate = headers.entries.first { (key, value) ->
            val (sf, svn) = key
            val (dsmId, blockId) = value
            val prev = headers[sf.addSubframes(-1) to svn]
            val hasOtherInSf = headers.any { (k, v) -> k.first == sf && k.second != svn && v.first == dsmId }
            blockId == targetBlock && prev?.first == dsmId && hasOtherInSf
        }
        val (targetSf, targetSvn) = candidate.key
        val events = mutableListOf<OsnmaEvent>()
        val engine = OsnmaEngine(
            Bits.fromHex(TestVectors.MERKLE_ROOT_1),
            listOf(TestVectors.publicKey1()),
            listener = object : OsnmaEngine.Listener {
                override fun onEvent(event: OsnmaEvent) {
                    events.add(event)
                }
            },
            config = OsnmaConfig.BASELINE.copy(dsmHeaderInference = true)
        )

        // Feed pages up to after targetSf where targetBlock ONLY arrives via corrupted inferred byte
        val confirmedBlock2Pages = mutableListOf<TestVectors.Page>()
        for (p in pages) {
            val sf = p.gst.subframe()
            val pageIdx = SubframeLayout.pageOf(p.gst)
            val hdr = headers[sf to p.svn]
            if (hdr?.second == targetBlock) {
                if (sf == targetSf && p.svn == targetSvn) {
                    if (pageIdx == 1) continue // Force DSM header inference
                    val pageToFeed = if (pageIdx == 2) flipHkrootByte(p.page) else p.page
                    engine.feedPage(p.svn, p.gst, pageToFeed)
                } else {
                    // Save one complete confirmed copy of targetBlock to feed after eviction
                    if (confirmedBlock2Pages.isEmpty() ||
                        (confirmedBlock2Pages.first().gst.subframe() == sf &&
                            confirmedBlock2Pages.first().svn == p.svn)
                    ) {
                        confirmedBlock2Pages.add(p)
                    }
                    if (pageIdx >= 2) continue
                    engine.feedPage(p.svn, p.gst, p.page)
                }
            } else {
                engine.feedPage(p.svn, p.gst, p.page)
            }
        }
        engine.flushSubframe()

        assertTrue(
            "Expected inferred bytes to be evicted",
            engine.optimizationStatistics.dsmBytesEvicted > 0
        )
        assertEquals("Eviction must not increment krootFailed", 0, engine.statistics.krootFailed)
        assertEquals(0, engine.statistics.krootVerified)
        assertTrue(events.any { it.type == OsnmaEvent.Type.WARNING && it.message.contains("Evicted") })
        assertFalse(events.any { it.type == OsnmaEvent.Type.ERROR })

        // Now feed the genuine confirmed pages of targetBlock -> KROOT verifies cleanly
        assertTrue(confirmedBlock2Pages.size >= 14)
        confirmedBlock2Pages.forEach { engine.feedPage(it.svn, it.gst, it.page) }
        assertEquals(1, engine.statistics.krootVerified)
        assertEquals(0, engine.statistics.krootFailed)
    }

    @Test
    fun engine_coldStartGuard_doesNotEvictInferredKrootWithoutPublicKey() {
        val pages = TestVectors.configuration1()
        val headers = krootHeadersBySubframe(pages)
        val targetBlock = 3

        val candidate = headers.entries.first { (key, value) ->
            val (sf, svn) = key
            val (dsmId, blockId) = value
            val prev = headers[sf.addSubframes(-1) to svn]
            val hasOtherInSf = headers.any { (k, v) -> k.first == sf && k.second != svn && v.first == dsmId }
            blockId == targetBlock && prev?.first == dsmId && hasOtherInSf
        }
        val (targetSf, targetSvn) = candidate.key

        // Start with NO public key loaded (cold start)
        val engine = OsnmaEngine(
            Bits.fromHex(TestVectors.MERKLE_ROOT_1),
            initialKeys = emptyList(),
            config = OsnmaConfig.BASELINE.copy(dsmHeaderInference = true)
        )
        for (p in pages) {
            val sf = p.gst.subframe()
            val pageIdx = SubframeLayout.pageOf(p.gst)
            val hdr = headers[sf to p.svn]
            if (hdr?.second == targetBlock) {
                if (sf == targetSf && p.svn == targetSvn) {
                    if (pageIdx == 1) continue
                } else {
                    if (pageIdx >= 2) continue
                }
            }
            engine.feedPage(p.svn, p.gst, p.page)
        }
        engine.flushSubframe()

        // KROOT completed using inferred bytes, waiting for PKID 1 -> MUST NOT evict
        assertTrue(engine.optimizationStatistics.dsmHeadersInferred >= 1)
        assertEquals(0, engine.optimizationStatistics.dsmBytesEvicted)
        assertEquals(0, engine.statistics.krootFailed)
        assertEquals(0, engine.statistics.krootVerified)
        assertNull(engine.status().teslaKey)

        // Once the public key arrives, pending KROOT verifies immediately without re-collecting
        engine.addPublicKey(TestVectors.publicKey1())
        assertEquals(1, engine.statistics.krootVerified)
        assertEquals(0, engine.optimizationStatistics.dsmBytesEvicted)
        assertEquals(0, engine.statistics.krootFailed)
        assertNotNull(engine.status().teslaKey)
    }

    private fun buildDsmPage(hkrootByte: Byte): InavPage {
        val bits = ByteArray(InavPage.SIZE_BYTES)
        Bits.set(bits, 0, 0)
        Bits.set(bits, 1, 0)
        Bits.write(bits, 2, 6, 1L)
        Bits.set(bits, 114, 1)
        Bits.set(bits, 115, 0)
        Bits.write(bits, 132, 8, (hkrootByte.toInt() and 0xFF).toLong())
        // Ensure OSNMA field is non-zero even if hkrootByte == 0
        Bits.write(bits, 140, 32, 1L)
        val crc = Crc24q.compute(bits, 0, 196)
        Bits.write(bits, 196, 24, crc.toLong())
        return InavPage.fromAndroid(bits)!!
    }

    private fun buildSyntheticPkr(
        npkt: Int,
        npkid: Int,
        keyOrPayload: ByteArray,
        mid: Int = 3
    ): Pair<ByteArray, ByteArray> {
        val numBlocks = 13 // NB_DP = 7 -> 13 * 13 = 169 bytes
        val data = ByteArray(numBlocks * DsmAssembler.BLOCK_BYTES)
        data[0] = ((7 shl 4) or (mid and 0xF)).toByte()
        // 4 deterministic 32-byte intermediate Merkle nodes at bytes 1..128
        for (level in 0 until MerkleTree.DEPTH) {
            for (i in 0 until 32) {
                data[1 + level * 32 + i] = ((level + 1) * 17 + i).toByte()
            }
        }
        data[129] = (((npkt and 0xF) shl 4) or (npkid and 0xF)).toByte()
        System.arraycopy(keyOrPayload, 0, data, 130, keyOrPayload.size)
        val leafLen = 1 + if (npkt == 4) (numBlocks * 13 - 130) else keyOrPayload.size
        val leaf = data.copyOfRange(129, 129 + leafLen)
        val root = MerkleTree.computeRoot(leaf, mid) { level ->
            data.copyOfRange(1 + level * 32, 1 + (level + 1) * 32)
        }
        return data to root
    }

    private fun feedDsmBlock(
        engine: OsnmaEngine,
        svn: Int,
        subframe: Gst,
        nmaHeader: Byte,
        dsmId: Int,
        blockId: Int,
        blockBytes: ByteArray,
        includePage1: Boolean = true,
        pages: IntRange = 2..14
    ) {
        engine.feedPage(svn, subframe.addSeconds(1), buildDsmPage(nmaHeader))
        if (includePage1) {
            val dsmHeader = (((dsmId and 0xF) shl 4) or (blockId and 0xF)).toByte()
            engine.feedPage(svn, subframe.addSeconds(3), buildDsmPage(dsmHeader))
        }
        for (p in pages) {
            engine.feedPage(svn, subframe.addSeconds(1 + 2 * p), buildDsmPage(blockBytes[p - 2]))
        }
    }

    @Test
    fun engine_evictingInferredTrailingPadding_immediatelyVerifiesConfirmedKroot() {
        val real = captureRealKroot()
        val krootBytes = real.dsmKroot
        val nmaHeader = real.nmaHeader.toByte()
        val dsmId = 1
        val sf0 = Gst(1400, 0)
        val sf1 = Gst(1400, 30)

        val engine = OsnmaEngine(
            Bits.fromHex(TestVectors.MERKLE_ROOT_1),
            listOf(TestVectors.publicKey1()),
            config = OsnmaConfig.BASELINE.copy(dsmHeaderInference = true, krootPaddingSkip = true)
        )

        // Deliver confirmed blocks 0..6 across satellites in sf0
        for (b in 0..6) {
            feedDsmBlock(
                engine,
                svn = b + 1,
                subframe = sf0,
                nmaHeader = nmaHeader,
                dsmId = dsmId,
                blockId = b,
                blockBytes = krootBytes.copyOfRange(b * 13, (b + 1) * 13)
            )
        }
        // In sf1:
        // - Satellite 7 (had confirmed block 6 in sf0) misses page 1, sends ONLY a corrupted
        //   trailing padding byte (page 4 = byte 95, offset 2 into block 7) -> inferred!
        // - Satellite 1 sends confirmed block 7 pages 2..3 (bytes 91..92, completing 0 until sigEnd)
        //   and confirmed page 1 (so Condition 1 agrees on dsmId = 1).
        val block7 = krootBytes.copyOfRange(7 * 13, 8 * 13)
        val corruptedBlock7 = block7.copyOf().also { it[2] = (it[2].toInt() xor 0xFF).toByte() }
        // Feed corrupted inferred padding byte first via forward inference at end of sf1
        feedDsmBlock(
            engine,
            svn = 7,
            subframe = sf1,
            nmaHeader = nmaHeader,
            dsmId = dsmId,
            blockId = 7,
            blockBytes = corruptedBlock7,
            includePage1 = false,
            pages = 4..4
        )
        // Feed confirmed block 7 byte 0 only (page 2) in sf1 so KROOT is NOT yet complete before flush
        feedDsmBlock(
            engine,
            svn = 1,
            subframe = sf1,
            nmaHeader = nmaHeader,
            dsmId = dsmId,
            blockId = 7,
            blockBytes = block7,
            includePage1 = true,
            pages = 2..2
        )
        engine.flushSubframe()
        assertEquals(1, engine.optimizationStatistics.dsmHeadersInferred)
        assertEquals(0, engine.statistics.krootVerified)

        // Now deliver confirmed byte 1 of block 7 (page 3 = sigEnd - 1): triggers padding failure
        // on the corrupted inferred byte, evicts it, and IMMEDIATELY re-verifies confirmed 0..92!
        engine.feedPage(1, sf1.addSeconds(1 + 2 * 3), buildDsmPage(block7[1]))
        assertTrue(engine.optimizationStatistics.dsmBytesEvicted >= 1)
        assertEquals(0, engine.statistics.krootFailed)
        assertEquals(1, engine.statistics.krootVerified)
        assertEquals(1, engine.optimizationStatistics.krootVerifiedWithoutPadding)
        assertNotNull(engine.status().teslaKey)
    }

    @Test
    fun engine_outOfOrderPage14AcrossSubframeBoundary_includedInForwardInference() {
        val real = captureRealKroot()
        val krootBytes = real.dsmKroot
        val nmaHeader = real.nmaHeader.toByte()
        val dsmId = 1
        val sf0 = Gst(1400, 0)
        val sf1 = Gst(1400, 30)
        val sf2 = Gst(1400, 60)

        val engine = OsnmaEngine(
            Bits.fromHex(TestVectors.MERKLE_ROOT_1),
            listOf(TestVectors.publicKey1()),
            config = OsnmaConfig.BASELINE.copy(dsmHeaderInference = true)
        )

        // sf0: confirmed blocks 0..6 (with svn 3 sending block 2)
        for (b in 0..6) {
            feedDsmBlock(
                engine,
                svn = b + 1,
                subframe = sf0,
                nmaHeader = nmaHeader,
                dsmId = dsmId,
                blockId = b,
                blockBytes = krootBytes.copyOfRange(b * 13, (b + 1) * 13)
            )
        }
        // sf1: svn 1 sends confirmed block 7 pages 2..13 (missing page 14!),
        //      svn 7 (had confirmed block 6 in sf0) misses page 1 and sends block 7 pages 2..13 now
        //      and delivers page 14 LATE (after svn 2 delivers page 0 of sf2).
        val block7 = krootBytes.copyOfRange(7 * 13, 8 * 13)
        feedDsmBlock(
            engine,
            svn = 1,
            subframe = sf1,
            nmaHeader = nmaHeader,
            dsmId = dsmId,
            blockId = 7,
            blockBytes = block7,
            includePage1 = true,
            pages = 2..13
        )
        feedDsmBlock(
            engine,
            svn = 7,
            subframe = sf1,
            nmaHeader = nmaHeader,
            dsmId = dsmId,
            blockId = 7,
            blockBytes = block7,
            includePage1 = false,
            pages = 2..13
        )
        // Satellite 2 delivers page 0 of sf2 BEFORE Satellite 7 delivers page 14 of sf1
        engine.feedPage(2, sf2.addSeconds(1), buildDsmPage(nmaHeader))
        assertEquals(0, engine.optimizationStatistics.dsmHeadersInferred)

        // Late page 14 of sf1 arrives from Satellite 7 (carrying final byte 12 of block 7)
        engine.feedPage(7, sf1.addSeconds(1 + 2 * 14), buildDsmPage(block7[12]))

        // Advancing sf2 to page 3 flushes sf1 -> forward inference includes late page 14 and verifies KROOT
        engine.feedPage(2, sf2.addSeconds(1 + 2 * 3), buildDsmPage(0))
        assertEquals(1, engine.optimizationStatistics.dsmHeadersInferred)
        assertEquals(1, engine.statistics.krootVerified)
        assertEquals(0, engine.statistics.krootFailed)
    }

    @Test
    fun engine_dsmInferenceRejections_disagreement_idChange_andUnknownNbWrapAround() {
        val nmaHeader = ((NmaStatus.OPERATIONAL.ordinal shl 6) or (1 shl 4) or
            (Cpks.NOMINAL.ordinal shl 1)).toByte()
        val dummyBlock = ByteArray(13) { (it + 1).toByte() }
        val sf0 = Gst(1400, 0)
        val sf1 = Gst(1400, 30)
        val sf2 = Gst(1400, 60)
        val inferenceOnly = OsnmaConfig.BASELINE.copy(dsmHeaderInference = true)

        // 1) Multi-dsmId disagreement among other satellites in the same subframe (Condition 1)
        run {
            val engine = OsnmaEngine(null, emptyList(), config = inferenceOnly)
            feedDsmBlock(engine, 1, sf0, nmaHeader, dsmId = 1, blockId = 2, blockBytes = dummyBlock)
            // In sf1: svn 1 misses page 1, while svn 2 says dsmId=1 and svn 3 says dsmId=2
            feedDsmBlock(engine, 1, sf1, nmaHeader, dsmId = 1, blockId = 3, blockBytes = dummyBlock, includePage1 = false)
            feedDsmBlock(engine, 2, sf1, nmaHeader, dsmId = 1, blockId = 4, blockBytes = dummyBlock)
            feedDsmBlock(engine, 3, sf1, nmaHeader, dsmId = 2, blockId = 1, blockBytes = dummyBlock)
            feedDsmBlock(engine, 1, sf2, nmaHeader, dsmId = 1, blockId = 4, blockBytes = dummyBlock)
            engine.flushSubframe()
            assertEquals(0, engine.optimizationStatistics.dsmHeadersInferred)
        }

        // 2) dsmId change between subframes (Condition 2)
        run {
            val engine = OsnmaEngine(null, emptyList(), config = inferenceOnly)
            // svn 1 had dsmId=1 in sf0 and dsmId=1 in sf2, but other satellites in sf1 agree on dsmId=2
            feedDsmBlock(engine, 1, sf0, nmaHeader, dsmId = 1, blockId = 2, blockBytes = dummyBlock)
            feedDsmBlock(engine, 1, sf1, nmaHeader, dsmId = 2, blockId = 3, blockBytes = dummyBlock, includePage1 = false)
            feedDsmBlock(engine, 2, sf1, nmaHeader, dsmId = 2, blockId = 4, blockBytes = dummyBlock)
            feedDsmBlock(engine, 1, sf2, nmaHeader, dsmId = 1, blockId = 4, blockBytes = dummyBlock)
            engine.flushSubframe()
            assertEquals(0, engine.optimizationStatistics.dsmHeadersInferred)
        }

        // 3) Unknown-NB wrap-around refusal (block 6 -> ? -> block 0 without block 0 ever received)
        run {
            val engine = OsnmaEngine(null, emptyList(), config = inferenceOnly)
            // Never deliver block 0's data bytes, so knownBlockCount(1) == null
            feedDsmBlock(engine, 1, sf0, nmaHeader, dsmId = 1, blockId = 6, blockBytes = dummyBlock)
            feedDsmBlock(engine, 1, sf1, nmaHeader, dsmId = 1, blockId = 7, blockBytes = dummyBlock, includePage1 = false)
            feedDsmBlock(engine, 2, sf1, nmaHeader, dsmId = 1, blockId = 3, blockBytes = dummyBlock)
            // In sf2, svn 1 sends confirmed header for block 0 without data pages -> blockBefore(0, null) == null
            feedDsmBlock(engine, 1, sf2, nmaHeader, dsmId = 1, blockId = 0, blockBytes = dummyBlock, pages = IntRange.EMPTY)
            engine.flushSubframe()
            assertEquals(0, engine.optimizationStatistics.dsmHeadersInferred)
        }
    }

    /**
     * A verified alert message can be completed by a held-back subframe while others still wait.
     * The alert discards the held-back subframes, which must not break the loop over them.
     */
    @Test
    fun engine_alertCompletedByBackwardInference_whileOthersAreHeldBack() {
        val nmaHeader = ((NmaStatus.OPERATIONAL.ordinal shl 6) or (1 shl 4) or
            (Cpks.NOMINAL.ordinal shl 1)).toByte()
        val payload = ByteArray(13 * 13 - 130) { 0xA5.toByte() }
        val (alert, root) = buildSyntheticPkr(npkt = 4, npkid = 0, keyOrPayload = payload)
        val engine = OsnmaEngine(
            root,
            emptyList(),
            config = OsnmaConfig.BASELINE.copy(dsmHeaderInference = true)
        )
        fun feed(svn: Int, subframe: Gst, block: Int, header: Boolean) = feedDsmBlock(
            engine, svn, subframe, nmaHeader, dsmId = 12, blockId = block,
            blockBytes = alert.copyOfRange(block * 13, (block + 1) * 13), includePage1 = header
        )
        val sf0 = Gst(1400, 0)
        val sf1 = Gst(1400, 30)
        // First subframe: every block but 5 arrives with its header, from E20 on
        for (b in 0 until 13) if (b != 5) feed(svn = 20 + b, subframe = sf0, block = b, header = true)
        // E06 sends the missing block 5 and E08 block 7 again, both without the header page
        feed(svn = 6, subframe = sf0, block = 5, header = false)
        feed(svn = 8, subframe = sf0, block = 7, header = false)
        // The next subframe tells which blocks those were: block 5 completes the alert message
        // while block 7 is still held back
        feed(svn = 6, subframe = sf1, block = 6, header = true)
        feed(svn = 8, subframe = sf1, block = 8, header = true)
        engine.flushSubframe()

        assertTrue(engine.status().alertMessage)
        // Nothing is inferred any more after the alert
        assertEquals(1, engine.optimizationStatistics.dsmHeadersInferred)
    }

    @Test
    fun engine_alertCompletedByForwardInference_stopsRemainingInference() {
        val nmaHeader = ((NmaStatus.OPERATIONAL.ordinal shl 6) or (1 shl 4) or
            (Cpks.NOMINAL.ordinal shl 1)).toByte()
        val payload = ByteArray(13 * 13 - 130) { 0x5A.toByte() }
        val (alert, root) = buildSyntheticPkr(npkt = 4, npkid = 0, keyOrPayload = payload)
        val engine = OsnmaEngine(
            root,
            emptyList(),
            config = OsnmaConfig.BASELINE.copy(dsmHeaderInference = true)
        )
        fun feed(svn: Int, subframe: Gst, block: Int, header: Boolean, pages: IntRange = 2..14) =
            feedDsmBlock(
                engine, svn, subframe, nmaHeader, dsmId = 12, blockId = block,
                blockBytes = alert.copyOfRange(block * 13, (block + 1) * 13),
                includePage1 = header, pages = pages
            )
        val sf0 = Gst(1400, 0)
        val sf1 = Gst(1400, 30)
        // sf0: every block except 5 confirmed; E04 sends block 4 and E06 sends block 6
        for (b in 0 until 13) {
            if (b == 5) continue
            val svn = when (b) {
                4 -> 4
                6 -> 6
                else -> 20 + b
            }
            feed(svn = svn, subframe = sf0, block = b, header = true)
        }
        // sf1: E04 misses page 1 and completes block 5 via forward inference; E06 also misses page 1
        // and would otherwise be forward-inferred as block 7; E01 confirms dsmId = 12
        feed(svn = 4, subframe = sf1, block = 5, header = false)
        feed(svn = 6, subframe = sf1, block = 7, header = false)
        feed(svn = 1, subframe = sf1, block = 0, header = true, pages = IntRange.EMPTY)
        engine.flushSubframe()

        assertTrue(engine.status().alertMessage)
        assertEquals(1, engine.optimizationStatistics.dsmHeadersInferred)
    }

    @Test
    fun engine_dsmPkr_headerInference_evictions_andColdStartNonEviction() {
        val nmaHeader = ((NmaStatus.OPERATIONAL.ordinal shl 6) or (1 shl 4) or
            (Cpks.NOMINAL.ordinal shl 1)).toByte()
        val pubKeySec1 = Bits.fromHex(TestVectors.PUBLIC_KEY_1)
        val (validPkr, merkleRoot) = buildSyntheticPkr(npkt = 1, npkid = 2, keyOrPayload = pubKeySec1)
        val dsmId = 12
        val sf0 = Gst(1400, 0)
        val sf1 = Gst(1400, 30)
        val inferenceOnly = OsnmaConfig.BASELINE.copy(dsmHeaderInference = true)

        fun feedAllExceptBlock5Inferred(
            engine: OsnmaEngine,
            pkrData: ByteArray,
            block5Override: ByteArray = pkrData.copyOfRange(5 * 13, 6 * 13)
        ) {
            // sf0: confirmed blocks 0..12 except block 5 (svn 5 sends block 4)
            for (b in 0 until 13) {
                if (b == 5) continue
                feedDsmBlock(
                    engine,
                    svn = b + 1,
                    subframe = sf0,
                    nmaHeader = nmaHeader,
                    dsmId = dsmId,
                    blockId = b,
                    blockBytes = pkrData.copyOfRange(b * 13, (b + 1) * 13)
                )
            }
            // sf1: svn 5 (had block 4 in sf0) misses page 1 and sends block 5; svn 1 confirms dsmId = 12
            feedDsmBlock(
                engine,
                svn = 5,
                subframe = sf1,
                nmaHeader = nmaHeader,
                dsmId = dsmId,
                blockId = 5,
                blockBytes = block5Override,
                includePage1 = false
            )
            feedDsmBlock(
                engine,
                svn = 1,
                subframe = sf1,
                nmaHeader = nmaHeader,
                dsmId = dsmId,
                blockId = 1,
                blockBytes = pkrData.copyOfRange(13, 26)
            )
            engine.flushSubframe()
        }

        // 1) Engine-level DSM-PKR header inference verifies public key against Merkle root
        run {
            val engine = OsnmaEngine(merkleRoot, emptyList(), config = inferenceOnly)
            feedAllExceptBlock5Inferred(engine, validPkr)
            assertEquals(1, engine.optimizationStatistics.dsmHeadersInferred)
            assertEquals(0, engine.optimizationStatistics.dsmBytesEvicted)
            assertEquals(1, engine.statistics.pkrVerified)
            assertEquals(0, engine.statistics.pkrFailed)
            assertEquals(2, engine.status().publicKey?.pkid)
        }

        // 2) Corrupted inferred DSM-PKR byte -> Merkle eviction (no pkrFailed), then confirmed recovery
        run {
            val events = mutableListOf<OsnmaEvent>()
            val engine = OsnmaEngine(
                merkleRoot,
                emptyList(),
                listener = object : OsnmaEngine.Listener {
                    override fun onEvent(event: OsnmaEvent) {
                        events.add(event)
                    }
                },
                config = inferenceOnly
            )
            val badBlock5 = validPkr.copyOfRange(5 * 13, 6 * 13).also {
                it[0] = (it[0].toInt() xor 0xFF).toByte()
            }
            feedAllExceptBlock5Inferred(engine, validPkr, block5Override = badBlock5)
            assertTrue(engine.optimizationStatistics.dsmBytesEvicted > 0)
            assertEquals(0, engine.statistics.pkrFailed)
            assertEquals(0, engine.statistics.pkrVerified)
            assertTrue(events.any { it.type == OsnmaEvent.Type.WARNING && it.message.contains("DSM-PKR") })
            assertFalse(events.any { it.type == OsnmaEvent.Type.ERROR })

            // Feed genuine confirmed block 5 -> verifies cleanly
            feedDsmBlock(
                engine,
                svn = 5,
                subframe = Gst(1400, 60),
                nmaHeader = nmaHeader,
                dsmId = dsmId,
                blockId = 5,
                blockBytes = validPkr.copyOfRange(5 * 13, 6 * 13)
            )
            assertEquals(1, engine.statistics.pkrVerified)
            assertEquals(0, engine.statistics.pkrFailed)
        }

        // 3) Corrupted inferred DSM-PKR Alert Message -> evicted without triggering alert or error
        run {
            val alertPayload = ByteArray(13 * 13 - 130) { 0xA5.toByte() }
            val (alertPkr, alertRoot) = buildSyntheticPkr(npkt = 4, npkid = 0, keyOrPayload = alertPayload)
            val events = mutableListOf<OsnmaEvent>()
            val engine = OsnmaEngine(
                alertRoot,
                emptyList(),
                listener = object : OsnmaEngine.Listener {
                    override fun onEvent(event: OsnmaEvent) {
                        events.add(event)
                    }
                },
                config = inferenceOnly
            )
            val badBlock5 = alertPkr.copyOfRange(5 * 13, 6 * 13).also {
                it[0] = (it[0].toInt() xor 0xFF).toByte()
            }
            feedAllExceptBlock5Inferred(engine, alertPkr, block5Override = badBlock5)
            assertTrue(engine.optimizationStatistics.dsmBytesEvicted > 0)
            assertFalse(engine.status().alertMessage)
            assertTrue(events.any { it.type == OsnmaEvent.Type.WARNING && it.message.contains("Alert Message") })
            assertFalse(events.any { it.type == OsnmaEvent.Type.ERROR })
        }

        // 4) Inferred DSM-PKR with Reserved NPKT -> evicted without error
        run {
            val (reservedPkr, _) = buildSyntheticPkr(npkt = 2, npkid = 0, keyOrPayload = pubKeySec1)
            val events = mutableListOf<OsnmaEvent>()
            val engine = OsnmaEngine(
                merkleRoot,
                emptyList(),
                listener = object : OsnmaEngine.Listener {
                    override fun onEvent(event: OsnmaEvent) {
                        events.add(event)
                    }
                },
                config = inferenceOnly
            )
            feedAllExceptBlock5Inferred(engine, reservedPkr)
            assertTrue(engine.optimizationStatistics.dsmBytesEvicted > 0)
            assertTrue(events.any { it.type == OsnmaEvent.Type.WARNING && it.message.contains("reserved NPKT") })
            assertFalse(events.any { it.type == OsnmaEvent.Type.ERROR })
        }

        // 5) Cold start when merkleTree == null -> MUST NOT evict inferred DSM-PKR bytes
        run {
            val engine = OsnmaEngine(null, emptyList(), config = inferenceOnly)
            feedAllExceptBlock5Inferred(engine, validPkr)
            assertEquals(1, engine.optimizationStatistics.dsmHeadersInferred)
            assertEquals(0, engine.optimizationStatistics.dsmBytesEvicted)
            assertEquals(0, engine.statistics.pkrFailed)
            assertEquals(0, engine.statistics.pkrVerified)
        }
    }

    @Test
    fun dsmAssembler_confirmedPrefixMutation_invalidatesVerificationAndResetsExpiryTimer() {
        val real = captureRealKroot()
        val krootBytes = real.dsmKroot
        val sigEnd = DsmKroot(krootBytes).signatureEndByte!!
        val dsmId = 1
        val t0 = Gst(1400, 0)
        val assembler = DsmAssembler()

        var completed: DsmAssembler.Completed? = null
        for (pos in 0 until sigEnd) {
            val res = assembler.write(
                dsmId,
                pos / DsmAssembler.BLOCK_BYTES,
                pos % DsmAssembler.BLOCK_BYTES,
                krootBytes[pos],
                subframe = t0,
                krootPaddingSkip = true
            )
            if (res != null) completed = res
        }
        assertNotNull(completed)
        assertTrue(assembler.markVerified(dsmId, completed!!.data.copyOf(sigEnd), completed!!.generation))

        // Unchanged confirmed repeat 2 h later keeps the verification exemption
        val t2h = t0.addSeconds(2 * DsmAssembler.KROOT_EXPIRY_SECONDS)
        assertNull(assembler.write(dsmId, 0, 0, krootBytes[0], subframe = t2h, krootPaddingSkip = true))
        assertEquals(0, assembler.expireStale(t2h.addSeconds(30)))
        assertNotNull(assembler.progress(dsmId))

        // Confirmed write mutates byte 0 to a larger 13-block edition (NB_DK = 7) with missing
        // trailing blocks -> completed() returns null, verification is invalidated, and expiry
        // restarts from t2h rather than immediately expiring from t0
        val largerNbByte0 = ((7 shl 4) or (krootBytes[0].toInt() and 0x0F)).toByte()
        assertNull(assembler.write(dsmId, 0, 0, largerNbByte0, subframe = t2h, krootPaddingSkip = true))
        assertEquals(0, assembler.expireStale(t2h.addSeconds(30)))
        assertNotNull(assembler.progress(dsmId))
        assertEquals(0, assembler.expireStale(t2h.addSeconds(DsmAssembler.KROOT_EXPIRY_SECONDS)))
        assertNotNull(assembler.progress(dsmId))
        assertEquals(1, assembler.expireStale(t2h.addSeconds(DsmAssembler.KROOT_EXPIRY_SECONDS + 30)))
        assertNull(assembler.progress(dsmId))

        // When mutated with subframe = null, firstSeenSubframe is cleared so the next expireStale
        // stamps the new clock instead of expiring immediately against the old timestamp
        val assemblerNullSf = DsmAssembler()
        var c2: DsmAssembler.Completed? = null
        for (pos in 0 until sigEnd) {
            val res = assemblerNullSf.write(
                dsmId,
                pos / DsmAssembler.BLOCK_BYTES,
                pos % DsmAssembler.BLOCK_BYTES,
                krootBytes[pos],
                subframe = t0,
                krootPaddingSkip = true
            )
            if (res != null) c2 = res
        }
        assertTrue(assemblerNullSf.markVerified(dsmId, c2!!.data.copyOf(sigEnd), c2!!.generation))
        assertNull(assemblerNullSf.write(dsmId, 0, 0, largerNbByte0, subframe = null, krootPaddingSkip = true))
        assertEquals(0, assemblerNullSf.expireStale(t2h))
        assertNotNull(assemblerNullSf.progress(dsmId))
        assertEquals(1, assemblerNullSf.expireStale(t2h.addSeconds(DsmAssembler.KROOT_EXPIRY_SECONDS + 30)))
        assertNull(assemblerNullSf.progress(dsmId))
    }

    @Test
    fun dsmAssembler_generationAndPrefixOwnershipGuard_protectsReplacedEntries() {
        val dsmId = 2
        val t0 = Gst(1400, 0)
        val assembler = DsmAssembler()

        // Build a synthetic minimal 1-byte check via export/import + generation change after expiry
        val real = captureRealKroot()
        val krootBytes = real.dsmKroot
        val sigEnd = DsmKroot(krootBytes).signatureEndByte!!
        var completedA: DsmAssembler.Completed? = null
        for (pos in 0 until sigEnd) {
            val res = assembler.write(
                dsmId,
                pos / DsmAssembler.BLOCK_BYTES,
                pos % DsmAssembler.BLOCK_BYTES,
                krootBytes[pos],
                subframe = t0,
                krootPaddingSkip = true
            )
            if (res != null) completedA = res
        }
        val genA = completedA!!.generation
        val prefixA = completedA!!.data.copyOf(sigEnd)

        // Expire entry A after >1 h and populate a new partial inferred entry B under the same ID
        val tLater = t0.addSeconds(DsmAssembler.KROOT_EXPIRY_SECONDS + 60)
        assertEquals(1, assembler.expireStale(tLater))
        assembler.write(dsmId, 0, 0, 0x55, subframe = tLater, inferred = true)
        assembler.write(dsmId, 0, 1, 0x66, subframe = tLater, inferred = true)

        // Stale snapshot A must not mark B verified, evict B's inferred bytes, or drop B's restored
        assertFalse(assembler.markVerified(dsmId, prefixA, genA))
        assertEquals("", assembler.export())
        assertEquals(0, assembler.dropInferred(dsmId, genA, prefixA))
        // Entry B still holds its 2 provisional inferred bytes and still expires after 1 h
        assertEquals(0, assembler.expireStale(tLater.addSeconds(DsmAssembler.KROOT_EXPIRY_SECONDS)))
        assertEquals(1, assembler.expireStale(tLater.addSeconds(DsmAssembler.KROOT_EXPIRY_SECONDS + 30)))
        assertNull(assembler.progress(dsmId))

        // Same check for dropRestored on a restored entry B
        val savedB = DsmAssembler().apply { write(dsmId, 0, 0, 0x77) }.export()
        assembler.import(savedB)
        assembler.dropRestored(dsmId, genA, prefixA)
        assertEquals(savedB, assembler.export())
    }

    @Test
    fun engine_pendingKroot_expiredAndReusedByInferredEntry_keepsNewEntryProvisional() {
        val real = captureRealKroot()
        val krootBytes = real.dsmKroot
        val nmaHeader = real.nmaHeader.toByte()
        val dsmId = 1
        val sf0 = Gst(1400, 0)
        val sfAfterExpiry = sf0.addSeconds(DsmAssembler.KROOT_EXPIRY_SECONDS + 60)
        val sfNext = sfAfterExpiry.addSeconds(30)

        // 1) Valid pending KROOT A expires, partial inferred B reuses dsmId -> verifying A must
        //    NOT clear B's inferred flags or make B exportable
        run {
            val engine = OsnmaEngine(
                Bits.fromHex(TestVectors.MERKLE_ROOT_1),
                initialKeys = emptyList(),
                config = OsnmaConfig()
            )
            // Feed all 8 blocks of valid KROOT A at sf0 -> stored as pendingKroot (no pubKey yet)
            for (b in 0 until 8) {
                feedDsmBlock(
                    engine,
                    svn = b + 1,
                    subframe = sf0,
                    nmaHeader = nmaHeader,
                    dsmId = dsmId,
                    blockId = b,
                    blockBytes = krootBytes.copyOfRange(b * 13, (b + 1) * 13)
                )
            }
            engine.flushSubframe()
            assertEquals(0, engine.statistics.krootVerified)

            // Past 1 h: at sfAfterExpiry, svn 1 sends confirmed header for dsmId=1 block 1 with no
            // data pages (expiring entry A when sfAfterExpiry flushes); at sfNext, svn 1 misses
            // page 1 and sends partial data bytes (inferred as block 2 of dsmId=1) while svn 2
            // confirms dsmId=1 with no data pages.
            feedDsmBlock(
                engine,
                svn = 1,
                subframe = sfAfterExpiry,
                nmaHeader = nmaHeader,
                dsmId = dsmId,
                blockId = 1,
                blockBytes = ByteArray(13),
                includePage1 = true,
                pages = IntRange.EMPTY
            )
            val partialB = ByteArray(13) { (0xA0 + it).toByte() }
            feedDsmBlock(
                engine,
                svn = 1,
                subframe = sfNext,
                nmaHeader = nmaHeader,
                dsmId = dsmId,
                blockId = 2,
                blockBytes = partialB,
                includePage1 = false,
                pages = 2..4
            )
            feedDsmBlock(
                engine,
                svn = 2,
                subframe = sfNext,
                nmaHeader = nmaHeader,
                dsmId = dsmId,
                blockId = 3,
                blockBytes = ByteArray(13),
                includePage1 = true,
                pages = IntRange.EMPTY
            )
            engine.flushSubframe()
            assertEquals(1, engine.optimizationStatistics.dsmHeadersInferred)
            assertEquals("Unverified inferred bytes B must not export before pubKey", "", engine.exportDsm())

            // Public key arrives -> retries snapshot A, verifies A, but B MUST stay provisional!
            engine.addPublicKey(TestVectors.publicKey1())
            assertEquals(1, engine.statistics.krootVerified)
            assertEquals("Partial inferred entry B must remain excluded from export", "", engine.exportDsm())
        }

        // 2) Corrupted pending KROOT A expires, partial inferred B reuses dsmId -> failing A must
        //    NOT evict B's inferred bytes
        run {
            val engine = OsnmaEngine(
                Bits.fromHex(TestVectors.MERKLE_ROOT_1),
                initialKeys = emptyList(),
                config = OsnmaConfig()
            )
            val corruptedA = krootBytes.copyOf().also { it[20] = (it[20].toInt() xor 0xFF).toByte() }
            for (b in 0 until 8) {
                feedDsmBlock(
                    engine,
                    svn = b + 1,
                    subframe = sf0,
                    nmaHeader = nmaHeader,
                    dsmId = dsmId,
                    blockId = b,
                    blockBytes = corruptedA.copyOfRange(b * 13, (b + 1) * 13)
                )
            }
            engine.flushSubframe()

            feedDsmBlock(
                engine,
                svn = 1,
                subframe = sfAfterExpiry,
                nmaHeader = nmaHeader,
                dsmId = dsmId,
                blockId = 1,
                blockBytes = ByteArray(13),
                includePage1 = true,
                pages = IntRange.EMPTY
            )
            val partialB = ByteArray(13) { (0xB0 + it).toByte() }
            feedDsmBlock(
                engine,
                svn = 1,
                subframe = sfNext,
                nmaHeader = nmaHeader,
                dsmId = dsmId,
                blockId = 2,
                blockBytes = partialB,
                includePage1 = false,
                pages = 2..4
            )
            feedDsmBlock(
                engine,
                svn = 2,
                subframe = sfNext,
                nmaHeader = nmaHeader,
                dsmId = dsmId,
                blockId = 3,
                blockBytes = ByteArray(13),
                includePage1 = true,
                pages = IntRange.EMPTY
            )
            engine.flushSubframe()
            assertEquals(1, engine.optimizationStatistics.dsmHeadersInferred)

            engine.addPublicKey(TestVectors.publicKey1())
            assertEquals(0, engine.statistics.krootVerified)
            assertEquals(1, engine.statistics.krootFailed)
            assertEquals(
                "Stale pending KROOT failure must not evict newer entry B's inferred bytes",
                0,
                engine.optimizationStatistics.dsmBytesEvicted
            )
        }
    }

    @Test
    fun engine_baselineConfig_disablesDsmExpiryForDelayedKroot() {
        val real = captureRealKroot()
        val krootBytes = real.dsmKroot
        val nmaHeader = real.nmaHeader.toByte()
        val dsmId = 1
        val sf0 = Gst(1400, 0)
        val sfAfterExpiry = sf0.addSeconds(DsmAssembler.KROOT_EXPIRY_SECONDS + 60)

        fun runDelayed(config: OsnmaConfig): OsnmaEngine {
            val engine = OsnmaEngine(
                Bits.fromHex(TestVectors.MERKLE_ROOT_1),
                listOf(TestVectors.publicKey1()),
                config = config
            )
            for (b in 0 until 7) {
                feedDsmBlock(
                    engine,
                    svn = b + 1,
                    subframe = sf0,
                    nmaHeader = nmaHeader,
                    dsmId = dsmId,
                    blockId = b,
                    blockBytes = krootBytes.copyOfRange(b * 13, (b + 1) * 13)
                )
            }
            // Final block arrives >1 h after collection started
            feedDsmBlock(
                engine,
                svn = 8,
                subframe = sfAfterExpiry,
                nmaHeader = nmaHeader,
                dsmId = dsmId,
                blockId = 7,
                blockBytes = krootBytes.copyOfRange(7 * 13, 8 * 13)
            )
            engine.flushSubframe()
            return engine
        }

        val baselineEngine = runDelayed(OsnmaConfig.BASELINE)
        assertEquals(
            "BASELINE must preserve pre-optimization behavior without DSM expiry",
            1,
            baselineEngine.statistics.krootVerified
        )

        val defaultEngine = runDelayed(OsnmaConfig())
        assertEquals(
            "Default config must expire incomplete KROOT after 1 h",
            0,
            defaultEngine.statistics.krootVerified
        )
    }

    @Test
    fun dsmAssembler_restoringOriginalPrefixAfterInvalidation_reEmitsForVerification() {
        val real = captureRealKroot()
        val krootBytes = real.dsmKroot
        val sigEnd = DsmKroot(krootBytes).signatureEndByte!!
        val dsmId = 1
        val t0 = Gst(1400, 0)
        val assembler = DsmAssembler()

        var first: DsmAssembler.Completed? = null
        for (pos in 0 until sigEnd) {
            val res = assembler.write(
                dsmId,
                pos / DsmAssembler.BLOCK_BYTES,
                pos % DsmAssembler.BLOCK_BYTES,
                krootBytes[pos],
                subframe = t0,
                krootPaddingSkip = true
            )
            if (res != null) first = res
        }
        assertNotNull(first)
        assertTrue(assembler.markVerified(dsmId, first!!.data.copyOf(sigEnd), first!!.generation))

        // Mutate byte 0 to a larger 13-block edition (incomplete) -> invalidates verification + cache
        val t2h = t0.addSeconds(2 * DsmAssembler.KROOT_EXPIRY_SECONDS)
        val largerNbByte0 = ((7 shl 4) or (krootBytes[0].toInt() and 0x0F)).toByte()
        assertNull(assembler.write(dsmId, 0, 0, largerNbByte0, subframe = t2h, krootPaddingSkip = true))

        // Restore original byte 0 -> must re-emit completion so the engine can re-verify and
        // re-exempt the entry from expiry
        val restored = assembler.write(dsmId, 0, 0, krootBytes[0], subframe = t2h, krootPaddingSkip = true)
        assertNotNull(restored)
        assertTrue(assembler.markVerified(dsmId, restored!!.data.copyOf(sigEnd), restored.generation))
        assertEquals(0, assembler.expireStale(t2h.addSeconds(DsmAssembler.KROOT_EXPIRY_SECONDS + 30)))
        assertNotNull(assembler.progress(dsmId))
    }

    @Test
    fun engine_dsmPkr_markVerified_keepsUnauthenticatedTrailingInferredBytesOutOfExport() {
        val nmaHeader = ((NmaStatus.OPERATIONAL.ordinal shl 6) or (1 shl 4) or
            (Cpks.NOMINAL.ordinal shl 1)).toByte()
        val pubKeySec1 = Bits.fromHex(TestVectors.PUBLIC_KEY_1)
        val (validPkr, merkleRoot) = buildSyntheticPkr(npkt = 1, npkid = 2, keyOrPayload = pubKeySec1)
        assertEquals(169, validPkr.size)
        assertEquals(163, DsmPkr(validPkr).merkleCoveredLength)

        val dsmId = 12
        val sf0 = Gst(1400, 0)
        val sf1 = Gst(1400, 30)
        val sf2 = Gst(1400, 60)
        val engine = OsnmaEngine(merkleRoot, emptyList(), config = OsnmaConfig())

        // sf0: confirmed blocks 0..11, plus block 12 bytes 0..6 (indices 0..6 = bytes 156..162,
        // completing the Merkle-authenticated key through byte 162).
        for (b in 0 until 12) {
            feedDsmBlock(
                engine,
                svn = b + 1,
                subframe = sf0,
                nmaHeader = nmaHeader,
                dsmId = dsmId,
                blockId = b,
                blockBytes = validPkr.copyOfRange(b * 13, (b + 1) * 13)
            )
        }
        val block12 = validPkr.copyOfRange(12 * 13, 13 * 13)
        feedDsmBlock(
            engine,
            svn = 13,
            subframe = sf0,
            nmaHeader = nmaHeader,
            dsmId = dsmId,
            blockId = 12,
            blockBytes = block12,
            includePage1 = true,
            pages = 2..8
        )

        // sf1: svn 12 (had confirmed block 11 in sf0) misses page 1 and supplies ONLY the 6
        // unauthenticated trailing padding bytes (block 12 indices 7..12 = pages 9..14).
        // svn 1 confirms dsmId = 12 in sf1 so forward inference files block 12 pages 9..14.
        feedDsmBlock(
            engine,
            svn = 12,
            subframe = sf1,
            nmaHeader = nmaHeader,
            dsmId = dsmId,
            blockId = 12,
            blockBytes = block12,
            includePage1 = false,
            pages = 9..14
        )
        feedDsmBlock(
            engine,
            svn = 1,
            subframe = sf1,
            nmaHeader = nmaHeader,
            dsmId = dsmId,
            blockId = 0,
            blockBytes = validPkr.copyOfRange(0, 13),
            includePage1 = true,
            pages = IntRange.EMPTY
        )
        engine.flushSubframe()

        assertEquals(1, engine.optimizationStatistics.dsmHeadersInferred)
        assertEquals(1, engine.statistics.pkrVerified)
        assertEquals(0, engine.statistics.pkrFailed)
        assertEquals(2, engine.status().publicKey?.pkid)

        // Export must include only the 7 confirmed/authenticated bytes of block 12 (mask 0x7f),
        // keeping the 6 unauthenticated trailing inferred bytes (indices 7..12) excluded
        val exported = engine.exportDsm()
        assertTrue(
            "Expected block 12 export mask to be 7f (bytes 0..6 only), got: $exported",
            exported.contains(",12=7f/")
        )

        // Confirmed arrival of the trailing padding bytes later must NOT double-count pkrVerified
        // and promotes block 12 to full confirmed mask (1fff)
        feedDsmBlock(
            engine,
            svn = 13,
            subframe = sf2,
            nmaHeader = nmaHeader,
            dsmId = dsmId,
            blockId = 12,
            blockBytes = block12,
            includePage1 = true,
            pages = 9..14
        )
        assertEquals(1, engine.statistics.pkrVerified)
        assertTrue(engine.exportDsm().contains(",12=1fff/"))
    }

    @Test
    fun dsmPkr_truncatedP521WithShortNbDp_rejectedWithoutCrashingAndEvictsInferred() {
        val nmaHeader = ((NmaStatus.OPERATIONAL.ordinal shl 6) or (1 shl 4) or
            (Cpks.NOMINAL.ordinal shl 1)).toByte()
        val pubKeySec1 = Bits.fromHex(TestVectors.PUBLIC_KEY_1)
        val (validPkr, merkleRoot) = buildSyntheticPkr(npkt = 1, npkid = 2, keyOrPayload = pubKeySec1)

        // Direct model check: NB_DP in 7..9 (169, 182, 195 bytes) with NPKT = 3 (P-521 needs 197)
        for (nbDp in 7..9) {
            val shortPkr = ByteArray((nbDp + 6) * 13)
            shortPkr[0] = (nbDp shl 4).toByte()
            shortPkr[129] = 0x30.toByte() // NPKT = 3 (P-521)
            val parsed = DsmPkr(shortPkr)
            assertEquals(NewPublicKeyType.P521, parsed.newPublicKeyType)
            assertNull(parsed.newPublicKey)
            assertNull(parsed.merkleLeaf)
            assertNull(parsed.merkleCoveredLength)
            assertFalse(MerkleTree(merkleRoot).verifies(parsed))
        }

        val dsmId = 12
        val sf0 = Gst(1400, 0)
        val sf1 = Gst(1400, 30)

        // 1) Confirmed malformed 13-block P-521 PKR fails cleanly without throwing
        run {
            val malformed = validPkr.copyOf().also { it[129] = 0x32.toByte() }
            val engine = OsnmaEngine(merkleRoot, emptyList(), config = OsnmaConfig())
            for (b in 0 until 13) {
                feedDsmBlock(
                    engine,
                    svn = b + 1,
                    subframe = sf0,
                    nmaHeader = nmaHeader,
                    dsmId = dsmId,
                    blockId = b,
                    blockBytes = malformed.copyOfRange(b * 13, (b + 1) * 13)
                )
            }
            assertEquals(0, engine.statistics.pkrVerified)
            assertEquals(1, engine.statistics.pkrFailed)
        }

        // 2) Mis-inferred block 9 with NPKT = 3 evicts cleanly and recovers on confirmed block 9
        run {
            val badBlock9 = validPkr.copyOfRange(9 * 13, 10 * 13).also { it[12] = 0x32.toByte() }
            val engine = OsnmaEngine(merkleRoot, emptyList(), config = OsnmaConfig())
            for (b in 0 until 13) {
                if (b == 9) continue
                feedDsmBlock(
                    engine,
                    svn = b + 1,
                    subframe = sf0,
                    nmaHeader = nmaHeader,
                    dsmId = dsmId,
                    blockId = b,
                    blockBytes = validPkr.copyOfRange(b * 13, (b + 1) * 13)
                )
            }
            // sf1: svn 9 had confirmed block 8 in sf0 -> forward inference files badBlock9 at block 9
            feedDsmBlock(
                engine,
                svn = 9,
                subframe = sf1,
                nmaHeader = nmaHeader,
                dsmId = dsmId,
                blockId = 9,
                blockBytes = badBlock9,
                includePage1 = false
            )
            feedDsmBlock(
                engine,
                svn = 1,
                subframe = sf1,
                nmaHeader = nmaHeader,
                dsmId = dsmId,
                blockId = 0,
                blockBytes = validPkr.copyOfRange(0, 13),
                includePage1 = true,
                pages = IntRange.EMPTY
            )
            engine.flushSubframe()
            assertEquals(0, engine.statistics.pkrVerified)
            assertEquals(0, engine.statistics.pkrFailed)
            assertTrue(engine.optimizationStatistics.dsmBytesEvicted > 0)

            // Confirmed valid block 9 now verifies cleanly
            feedDsmBlock(
                engine,
                svn = 10,
                subframe = sf1.addSeconds(30),
                nmaHeader = nmaHeader,
                dsmId = dsmId,
                blockId = 9,
                blockBytes = validPkr.copyOfRange(9 * 13, 10 * 13)
            )
            assertEquals(1, engine.statistics.pkrVerified)
            assertEquals(2, engine.status().publicKey?.pkid)
        }
    }

    @Test
    fun engine_krootCompletedBeforePage0OrNewHeader_verifiesWhenHeaderArrives() {
        val real = captureRealKroot()
        val krootBytes = real.dsmKroot
        val nmaHeader = real.nmaHeader.toByte()
        val dsmId = 1
        val sf0 = Gst(1400, 0)
        val sf1 = Gst(1400, 30)

        // 1) All 8 blocks (including all padding) arrive before ANY page 0 has been seen
        run {
            val engine = OsnmaEngine(
                Bits.fromHex(TestVectors.MERKLE_ROOT_1),
                listOf(TestVectors.publicKey1()),
                config = OsnmaConfig()
            )
            for (b in 0 until 8) {
                val dsmHeader = (((dsmId and 0xF) shl 4) or (b and 0xF)).toByte()
                engine.feedPage(b + 1, sf0.addSeconds(3), buildDsmPage(dsmHeader))
                for (p in 2..14) {
                    engine.feedPage(
                        b + 1,
                        sf0.addSeconds(1 + 2 * p),
                        buildDsmPage(krootBytes[b * 13 + (p - 2)])
                    )
                }
            }
            assertEquals(0, engine.statistics.krootVerified)

            // First page 0 arrives in sf1 -> already-assembled KROOT must verify immediately
            engine.feedPage(1, sf1.addSeconds(1), buildDsmPage(nmaHeader))
            assertEquals(1, engine.statistics.krootVerified)
            assertNotNull(engine.status().teslaKey)
        }

        // 2) KROOT completes while only an older NMA header H1 was seen, then H2 arrives on page 0
        run {
            val wrongHeader = (real.nmaHeader xor 0x02).toByte()
            val engine = OsnmaEngine(
                Bits.fromHex(TestVectors.MERKLE_ROOT_1),
                listOf(TestVectors.publicKey1()),
                config = OsnmaConfig()
            )
            for (b in 0 until 8) {
                feedDsmBlock(
                    engine,
                    svn = b + 1,
                    subframe = sf0,
                    nmaHeader = wrongHeader,
                    dsmId = dsmId,
                    blockId = b,
                    blockBytes = krootBytes.copyOfRange(b * 13, (b + 1) * 13)
                )
            }
            assertEquals(0, engine.statistics.krootVerified)
            assertTrue(engine.statistics.krootFailed > 0)

            // Matching NMA header arrives on page 0 of sf1 -> KROOT verifies immediately
            engine.feedPage(1, sf1.addSeconds(1), buildDsmPage(nmaHeader))
            assertEquals(1, engine.statistics.krootVerified)
            assertNotNull(engine.status().teslaKey)
        }
    }

    @Test
    fun engine_pendingKroot_survivesUnrelatedFailingAndUnknownPkidKroots() {
        val real = captureRealKroot()
        val krootBytes = real.dsmKroot
        val nmaHeader = real.nmaHeader.toByte()
        val realPkid = DsmKroot(krootBytes).publicKeyId
        assertTrue("Expected realPkid > 0 for rotation test", realPkid > 0)
        val otherKnownPkid = realPkid - 1
        val unknownPkid = (realPkid + 1) and 0xF
        val otherKnownKey = OsnmaPublicKey.fromSec1(
            otherKnownPkid,
            Bits.fromHex(TestVectors.PUBLIC_KEY_1),
            KeySource.BUILT_IN
        )!!
        val sf0 = Gst(1400, 0)
        val sf1 = Gst(1400, 30)
        val sf2 = Gst(1400, 60)

        // Start with only otherKnownKey; realPkid is not loaded yet
        val engine = OsnmaEngine(
            Bits.fromHex(TestVectors.MERKLE_ROOT_1),
            listOf(otherKnownKey),
            config = OsnmaConfig()
        )

        // Valid KROOT for realPkid arrives on dsmId = 2 -> stored as pending
        for (b in 0 until 8) {
            feedDsmBlock(
                engine,
                svn = b + 1,
                subframe = sf0,
                nmaHeader = nmaHeader,
                dsmId = 2,
                blockId = b,
                blockBytes = krootBytes.copyOfRange(b * 13, (b + 1) * 13)
            )
        }
        assertEquals(0, engine.statistics.krootVerified)

        // Unrelated dsmId = 3 with otherKnownPkid (known key!) fails ECDSA verification
        val failingOther = krootBytes.copyOf().also {
            it[0] = ((it[0].toInt() and 0xF0) or otherKnownPkid).toByte()
            it[20] = (it[20].toInt() xor 0xFF).toByte()
        }
        for (b in 0 until 8) {
            feedDsmBlock(
                engine,
                svn = b + 1,
                subframe = sf1,
                nmaHeader = nmaHeader,
                dsmId = 3,
                blockId = b,
                blockBytes = failingOther.copyOfRange(b * 13, (b + 1) * 13)
            )
        }
        assertEquals(0, engine.statistics.krootVerified)
        assertTrue(engine.statistics.krootFailed > 0)

        // Unrelated dsmId = 4 with another unknown PKID also arrives
        val bogusUnknown = krootBytes.copyOf().also {
            it[0] = ((it[0].toInt() and 0xF0) or unknownPkid).toByte()
        }
        for (b in 0 until 8) {
            feedDsmBlock(
                engine,
                svn = b + 1,
                subframe = sf2,
                nmaHeader = nmaHeader,
                dsmId = 4,
                blockId = b,
                blockBytes = bogusUnknown.copyOfRange(b * 13, (b + 1) * 13)
            )
        }

        // Now realPkid arrives -> pending dsmId = 2 must still be retained and verify immediately
        engine.addPublicKey(TestVectors.publicKey1())
        assertEquals(1, engine.statistics.krootVerified)
        assertNotNull(engine.status().teslaKey)
    }

    private fun derToRawEcdsa(der: ByteArray, coordBytes: Int): ByteArray {
        var pos = 0
        require(der[pos++].toInt() == 0x30)
        var seqLen = der[pos++].toInt() and 0xFF
        if (seqLen and 0x80 != 0) {
            val count = seqLen and 0x7F
            pos += count
        }
        fun readInt(): ByteArray {
            require(der[pos++].toInt() == 0x02)
            val len = der[pos++].toInt() and 0xFF
            val raw = der.copyOfRange(pos, pos + len)
            pos += len
            val out = ByteArray(coordBytes)
            val srcStart = maxOf(0, raw.size - coordBytes)
            val copyLen = minOf(raw.size, coordBytes)
            System.arraycopy(raw, srcStart, out, coordBytes - copyLen, copyLen)
            return out
        }
        return readInt() + readInt()
    }

    private fun buildSignedKroot(
        keyPair: KeyPair,
        nmaHeader: Byte,
        pkid: Int,
        chainId: Int,
        krootWn: Int,
        krootTowh: Int,
        krootKey: ByteArray
    ): ByteArray {
        require(krootKey.size == 16)
        val data = ByteArray(8 * DsmAssembler.BLOCK_BYTES)
        Bits.write(data, 0, 4, 2L) // NB_DK = 2 -> 8 blocks
        Bits.write(data, 4, 4, pkid.toLong())
        Bits.write(data, 8, 2, chainId.toLong())
        Bits.write(data, 12, 2, 0L) // SHA-256
        Bits.write(data, 14, 2, 0L) // HMAC-SHA-256
        Bits.write(data, 16, 4, 4L) // KS = 4 -> 128-bit key
        Bits.write(data, 20, 4, 9L) // TS = 9 -> 40-bit tag
        Bits.write(data, 24, 8, 27L) // MACLT = 27
        Bits.write(data, 36, 12, krootWn.toLong())
        Bits.write(data, 48, 8, krootTowh.toLong())
        Bits.write(data, 56, 48, 0x010203040506L)
        System.arraycopy(krootKey, 0, data, 13, krootKey.size)
        val header = NmaHeader(nmaHeader.toInt() and 0xFF)
        val signedMessage = DsmKroot(data).signedMessage(header)
        val sig = Signature.getInstance(OsnmaCrypto.Curve.P256.signatureAlgorithm).run {
            initSign(keyPair.private, SecureRandom(ByteArray(16) { (chainId + 1).toByte() }))
            update(signedMessage)
            derToRawEcdsa(sign(), OsnmaCrypto.Curve.P256.coordBytes)
        }
        System.arraycopy(sig, 0, data, 29, sig.size)
        return DsmKroot(data).withFilledPadding(header)
    }

    @Test
    fun engine_retryPendingKroot_processesChronologicallyAcrossDsmIdWrap() {
        val keyPair = KeyPairGenerator.getInstance("EC").apply {
            initialize(OsnmaCrypto.Curve.P256.spec, SecureRandom(ByteArray(16) { 7 }))
        }.generateKeyPair()
        val pkid = 2
        val pubKey = OsnmaPublicKey.fromSec1(
            pkid,
            OsnmaCrypto.compress(OsnmaCrypto.Curve.P256, keyPair.public as ECPublicKey),
            KeySource.IMPORTED
        )!!
        val header1 = ((NmaStatus.OPERATIONAL.ordinal shl 6) or (1 shl 4) or
            (Cpks.NOMINAL.ordinal shl 1)).toByte()
        val header2 = ((NmaStatus.OPERATIONAL.ordinal shl 6) or (2 shl 4) or
            (Cpks.NOMINAL.ordinal shl 1)).toByte()
        val kroot1 = buildSignedKroot(
            keyPair, header1, pkid, chainId = 1, krootWn = 1400, krootTowh = 10,
            krootKey = ByteArray(16) { 0x11 }
        )
        val kroot2 = buildSignedKroot(
            keyPair, header2, pkid, chainId = 2, krootWn = 1400, krootTowh = 11,
            krootKey = ByteArray(16) { 0x22 }
        )
        val engine = OsnmaEngine(null, emptyList(), config = OsnmaConfig())
        val sf0 = Gst(1400, 10 * 3600)
        val sf1 = Gst(1400, 11 * 3600)

        // Older chain arrives on dsmId = 11, then newer chain wraps to dsmId = 0
        for (b in 0 until 8) {
            feedDsmBlock(
                engine, svn = b + 1, subframe = sf0, nmaHeader = header1,
                dsmId = 11, blockId = b, blockBytes = kroot1.copyOfRange(b * 13, (b + 1) * 13)
            )
        }
        for (b in 0 until 8) {
            feedDsmBlock(
                engine, svn = b + 1, subframe = sf1, nmaHeader = header2,
                dsmId = 0, blockId = b, blockBytes = kroot2.copyOfRange(b * 13, (b + 1) * 13)
            )
        }
        assertEquals(0, engine.statistics.krootVerified)

        // When the public key arrives, dsmId = 11 (sf0) must run before dsmId = 0 (sf1) so the
        // newer chain and header remain active instead of moving backward to chain 1.
        engine.addPublicKey(pubKey)
        assertEquals(2, engine.statistics.krootVerified)
        assertEquals(2, engine.status().chainInForce)
        assertEquals(NmaHeader(header2.toInt() and 0xFF), engine.status().nmaHeader)
        assertEquals(2, engine.status().teslaKey?.chain?.chainId)
    }

    @Test
    fun engine_retryPendingKroot_paddingArrivalPreservesChronologicalOrder() {
        val keyPair = KeyPairGenerator.getInstance("EC").apply {
            initialize(OsnmaCrypto.Curve.P256.spec, SecureRandom(ByteArray(16) { 9 }))
        }.generateKeyPair()
        val pkid = 2
        val pubKey = OsnmaPublicKey.fromSec1(
            pkid,
            OsnmaCrypto.compress(OsnmaCrypto.Curve.P256, keyPair.public as ECPublicKey),
            KeySource.IMPORTED
        )!!
        val header1 = ((NmaStatus.OPERATIONAL.ordinal shl 6) or (1 shl 4) or
            (Cpks.NOMINAL.ordinal shl 1)).toByte()
        val header2 = ((NmaStatus.OPERATIONAL.ordinal shl 6) or (2 shl 4) or
            (Cpks.NOMINAL.ordinal shl 1)).toByte()
        val kroot1 = buildSignedKroot(
            keyPair, header1, pkid, chainId = 1, krootWn = 1400, krootTowh = 10,
            krootKey = ByteArray(16) { 0x33 }
        )
        val kroot2 = buildSignedKroot(
            keyPair, header2, pkid, chainId = 2, krootWn = 1400, krootTowh = 11,
            krootKey = ByteArray(16) { 0x44 }
        )
        val sigEnd = DsmKroot(kroot1).signatureEndByte!!
        assertEquals(93, sigEnd)
        val padPos = (sigEnd until kroot1.size).first { kroot1[it] != 0.toByte() }
        val padBlock = padPos / DsmAssembler.BLOCK_BYTES
        val padPage = (padPos % DsmAssembler.BLOCK_BYTES) + 2

        val sf0 = Gst(1400, 10 * 3600)
        val sf1 = Gst(1400, 10 * 3600 + 1800) // > 13 subframes later so header1 is pruned
        val sf2 = Gst(1400, 10 * 3600 + 1830)

        fun feedScenario(corruptLatePadding: Boolean): OsnmaEngine {
            val engine = OsnmaEngine(null, emptyList(), config = OsnmaConfig())
            // sf0: older KROOT A (dsmId = 11) completes through signature only (missing all padding)
            for (b in 0 until 7) {
                feedDsmBlock(
                    engine, svn = b + 1, subframe = sf0, nmaHeader = header1,
                    dsmId = 11, blockId = b, blockBytes = kroot1.copyOfRange(b * 13, (b + 1) * 13)
                )
            }
            feedDsmBlock(
                engine, svn = 8, subframe = sf0, nmaHeader = header1,
                dsmId = 11, blockId = 7, blockBytes = kroot1.copyOfRange(7 * 13, 8 * 13),
                pages = 2..3
            )
            // sf1: newer KROOT B (dsmId = 0) completes fully
            for (b in 0 until 8) {
                feedDsmBlock(
                    engine, svn = b + 1, subframe = sf1, nmaHeader = header2,
                    dsmId = 0, blockId = b, blockBytes = kroot2.copyOfRange(b * 13, (b + 1) * 13)
                )
            }
            // sf2: a single trailing padding byte arrives for older KROOT A
            val lateBlock = kroot1.copyOfRange(padBlock * 13, (padBlock + 1) * 13)
            if (corruptLatePadding) {
                lateBlock[padPos % DsmAssembler.BLOCK_BYTES] =
                    (lateBlock[padPos % DsmAssembler.BLOCK_BYTES].toInt() xor 0xFF).toByte()
            }
            feedDsmBlock(
                engine, svn = 9, subframe = sf2, nmaHeader = header2,
                dsmId = 11, blockId = padBlock, blockBytes = lateBlock,
                pages = padPage..padPage
            )
            assertEquals(0, engine.statistics.krootVerified)
            engine.addPublicKey(pubKey)
            return engine
        }

        // 1) Valid late padding byte updates KROOT A without bumping it past newer KROOT B
        val validEngine = feedScenario(corruptLatePadding = false)
        assertEquals(2, validEngine.statistics.krootVerified)
        assertEquals(0, validEngine.statistics.krootFailed)
        assertEquals(2, validEngine.status().chainInForce)
        assertEquals(NmaHeader(header2.toInt() and 0xFF), validEngine.status().nmaHeader)
        assertEquals(2, validEngine.status().teslaKey?.chain?.chainId)

        // 2) Corrupted late padding byte is reflected in the updated pending record and fails A
        //    while leaving newer KROOT B verified and active
        val corruptEngine = feedScenario(corruptLatePadding = true)
        assertEquals(1, corruptEngine.statistics.krootVerified)
        assertEquals(1, corruptEngine.statistics.krootFailed)
        assertEquals(2, corruptEngine.status().chainInForce)
        assertEquals(NmaHeader(header2.toInt() and 0xFF), corruptEngine.status().nmaHeader)
    }

    @Test
    fun engine_baselineConfig_preservesOriginalHeaderPendingAndRetryWindowBehavior() {
        val real = captureRealKroot()
        val krootBytes = real.dsmKroot
        val nmaHeader = real.nmaHeader.toByte()
        val sf0 = Gst(1400, 0)
        val sf1 = Gst(1400, 30)

        // 1) Page-0 header-triggered KROOT recovery stays disabled in BASELINE
        run {
            val baseline = OsnmaEngine(
                Bits.fromHex(TestVectors.MERKLE_ROOT_1),
                listOf(TestVectors.publicKey1()),
                config = OsnmaConfig.BASELINE
            )
            for (b in 0 until 8) {
                val dsmHeader = (((1 and 0xF) shl 4) or (b and 0xF)).toByte()
                baseline.feedPage(b + 1, sf0.addSeconds(3), buildDsmPage(dsmHeader))
                for (p in 2..14) {
                    baseline.feedPage(
                        b + 1,
                        sf0.addSeconds(1 + 2 * p),
                        buildDsmPage(krootBytes[b * 13 + (p - 2)])
                    )
                }
            }
            baseline.feedPage(1, sf1.addSeconds(1), buildDsmPage(nmaHeader))
            assertEquals(0, baseline.statistics.krootVerified)
        }

        // 2) Single-slot pending KROOT cleanup stays preserved in BASELINE
        run {
            val realPkid = DsmKroot(krootBytes).publicKeyId
            val otherKnownPkid = realPkid - 1
            val otherKnownKey = OsnmaPublicKey.fromSec1(
                otherKnownPkid,
                Bits.fromHex(TestVectors.PUBLIC_KEY_1),
                KeySource.BUILT_IN
            )!!
            val baseline = OsnmaEngine(
                Bits.fromHex(TestVectors.MERKLE_ROOT_1),
                listOf(otherKnownKey),
                config = OsnmaConfig.BASELINE
            )
            for (b in 0 until 8) {
                feedDsmBlock(
                    baseline, svn = b + 1, subframe = sf0, nmaHeader = nmaHeader,
                    dsmId = 2, blockId = b,
                    blockBytes = krootBytes.copyOfRange(b * 13, (b + 1) * 13)
                )
            }
            val failingOther = krootBytes.copyOf().also {
                it[0] = ((it[0].toInt() and 0xF0) or otherKnownPkid).toByte()
                it[20] = (it[20].toInt() xor 0xFF).toByte()
            }
            for (b in 0 until 8) {
                feedDsmBlock(
                    baseline, svn = b + 1, subframe = sf1, nmaHeader = nmaHeader,
                    dsmId = 3, blockId = b,
                    blockBytes = failingOther.copyOfRange(b * 13, (b + 1) * 13)
                )
            }
            baseline.addPublicKey(TestVectors.publicKey1())
            assertEquals(0, baseline.statistics.krootVerified)
        }

        // 3) Delayed public key arrival retries only [krootSf - 1, krootSf] in BASELINE,
        //    whereas optimized mode retries through lastOsnmaSubframe
        run {
            val pages = TestVectors.configuration1()
            // Find the subframe where BASELINE completes the full DSM-KROOT
            val probe = OsnmaEngine(
                Bits.fromHex(TestVectors.MERKLE_ROOT_1),
                listOf(TestVectors.publicKey1()),
                config = OsnmaConfig.BASELINE
            )
            var krootSf: Gst? = null
            for (p in pages) {
                probe.feedPage(p.svn, p.gst, p.page)
                if (probe.statistics.krootVerified > 0) {
                    krootSf = p.gst.subframe()
                    break
                }
            }
            val completionSf = requireNotNull(krootSf)
            val stopSf = completionSf.addSubframes(3)

            val baseline = OsnmaEngine(
                Bits.fromHex(TestVectors.MERKLE_ROOT_1),
                emptyList(),
                config = OsnmaConfig.BASELINE
            )
            val optimized = OsnmaEngine(
                Bits.fromHex(TestVectors.MERKLE_ROOT_1),
                emptyList(),
                config = OsnmaConfig()
            )
            for (p in pages) {
                if (p.gst.subframe() > stopSf) break
                baseline.feedPage(p.svn, p.gst, p.page)
                optimized.feedPage(p.svn, p.gst, p.page)
            }
            assertEquals(0, baseline.statistics.krootVerified)
            assertEquals(0, optimized.statistics.krootVerified)

            baseline.addPublicKey(TestVectors.publicKey1())
            optimized.addPublicKey(TestVectors.publicKey1())

            assertEquals(1, baseline.statistics.krootVerified)
            assertEquals(1, optimized.statistics.krootVerified)
            assertTrue(
                "BASELINE must not retry TESLA keys beyond the KROOT completion subframe",
                baseline.status().teslaKey!!.gstSubframe <= completionSf
            )
            assertTrue(
                "Optimized mode must retry buffered TESLA keys through lastOsnmaSubframe",
                optimized.status().teslaKey!!.gstSubframe > completionSf
            )
            assertTrue(optimized.statistics.teslaKeysVerified > baseline.statistics.teslaKeysVerified)
        }
    }

    @Test
    fun dsmAssembler_latePaddingAfterMarkVerified_acceptsValidAndReportsMismatch() {
        val real = captureRealKroot()
        val krootBytes = real.dsmKroot
        val sigEnd = DsmKroot(krootBytes).signatureEndByte!!
        val signedPrefix = krootBytes.copyOf(sigEnd)
        val expectedPadding = krootBytes.copyOfRange(sigEnd, krootBytes.size)
        val dsmId = 2
        val t0 = Gst(1400, 0)

        val assembler = DsmAssembler()
        var completed: DsmAssembler.Completed? = null
        for (pos in 0 until sigEnd) {
            val res = assembler.write(
                dsmId,
                pos / DsmAssembler.BLOCK_BYTES,
                pos % DsmAssembler.BLOCK_BYTES,
                krootBytes[pos],
                subframe = t0,
                krootPaddingSkip = true
            )
            if (res != null) completed = res
        }
        assertNotNull(completed)
        assertTrue(assembler.markVerified(dsmId, signedPrefix, completed!!.generation, expectedPadding))

        var mismatches = 0
        // Valid late padding byte (pos = sigEnd) is accepted silently without re-triggering
        assertNull(
            assembler.write(
                dsmId,
                sigEnd / DsmAssembler.BLOCK_BYTES,
                sigEnd % DsmAssembler.BLOCK_BYTES,
                krootBytes[sigEnd],
                subframe = t0.addSeconds(30),
                krootPaddingSkip = true,
                onLatePaddingMismatch = { mismatches++ }
            )
        )
        assertEquals(0, mismatches)
        val exportedAfterValid = assembler.export()

        // Corrupted late padding byte (pos = sigEnd + 1) invokes mismatch callback and is NOT stored
        val badPos = sigEnd + 1
        val badByte = (krootBytes[badPos].toInt() xor 0xFF).toByte()
        assertNull(
            assembler.write(
                dsmId,
                badPos / DsmAssembler.BLOCK_BYTES,
                badPos % DsmAssembler.BLOCK_BYTES,
                badByte,
                subframe = t0.addSeconds(60),
                krootPaddingSkip = true,
                onLatePaddingMismatch = { mismatches++ }
            )
        )
        assertEquals(1, mismatches)
        assertEquals(
            "Corrupted late padding byte must not pollute exported DSM bytes",
            exportedAfterValid,
            assembler.export()
        )

        // Confirmed mutation inside signedPrefix clears verifiedSigned and verifiedPadding
        assertNull(
            assembler.write(
                dsmId,
                0,
                0,
                (krootBytes[0].toInt() xor 0x10).toByte(),
                subframe = t0.addSeconds(90),
                krootPaddingSkip = true,
                onLatePaddingMismatch = { mismatches++ }
            )
        )
        assertEquals(1, mismatches)
    }

    @Test
    fun engine_krootPaddingSkip_latePaddingMismatchEmitsWarningWithoutInvalidatingKroot() {
        val real = captureRealKroot()
        val krootBytes = real.dsmKroot
        val nmaHeader = real.nmaHeader.toByte()
        val sigEnd = DsmKroot(krootBytes).signatureEndByte!!
        assertEquals(93, sigEnd)
        val dsmId = 1
        val sf0 = Gst(1400, 0)
        val sf1 = Gst(1400, 30)
        val sf2 = Gst(1400, 60)

        val warnings = ArrayList<OsnmaEvent>()
        val engine = OsnmaEngine(
            Bits.fromHex(TestVectors.MERKLE_ROOT_1),
            listOf(TestVectors.publicKey1()),
            listener = object : OsnmaEngine.Listener {
                override fun onEvent(event: OsnmaEvent) {
                    if (event.type == OsnmaEvent.Type.WARNING) warnings.add(event)
                }
            },
            config = OsnmaConfig()
        )

        // Feed bytes 0..92 only (blocks 0..6 full, block 7 pages 2..3) -> verifies early
        for (b in 0 until 7) {
            feedDsmBlock(
                engine, svn = b + 1, subframe = sf0, nmaHeader = nmaHeader,
                dsmId = dsmId, blockId = b, blockBytes = krootBytes.copyOfRange(b * 13, (b + 1) * 13)
            )
        }
        val block7 = krootBytes.copyOfRange(7 * 13, 8 * 13)
        feedDsmBlock(
            engine, svn = 8, subframe = sf0, nmaHeader = nmaHeader,
            dsmId = dsmId, blockId = 7, blockBytes = block7, pages = 2..3
        )
        assertEquals(1, engine.statistics.krootVerified)
        assertEquals(1, engine.optimizationStatistics.krootVerifiedWithoutPadding)
        assertTrue(warnings.isEmpty())

        // Valid late padding byte (block 7 index 2 = page 4) -> no warning, no duplicate verify
        feedDsmBlock(
            engine, svn = 8, subframe = sf1, nmaHeader = nmaHeader,
            dsmId = dsmId, blockId = 7, blockBytes = block7, pages = 4..4
        )
        assertEquals(1, engine.statistics.krootVerified)
        assertEquals(0, engine.statistics.krootFailed)
        assertTrue(warnings.isEmpty())
        val exportBeforeBadPad = engine.exportDsm()

        // Corrupted late padding byte (block 7 index 3 = page 5) -> warning emitted, KROOT stays valid
        val badBlock7 = block7.copyOf().also { it[3] = (it[3].toInt() xor 0xFF).toByte() }
        feedDsmBlock(
            engine, svn = 8, subframe = sf2, nmaHeader = nmaHeader,
            dsmId = dsmId, blockId = 7, blockBytes = badBlock7, pages = 5..5
        )
        assertEquals(1, engine.statistics.krootVerified)
        assertEquals(0, engine.statistics.krootFailed)
        assertNotNull(engine.status().teslaKey)
        assertTrue(
            "Expected late DSM-KROOT padding mismatch warning, got: $warnings",
            warnings.any { it.message.contains("padding mismatch", ignoreCase = true) }
        )
        assertEquals(exportBeforeBadPad, engine.exportDsm())
    }

    @Test
    fun dsmAssembler_exportImport_persistsFirstSeenSubframeAndBackwardCompat() {
        val t0 = Gst(1400, 3600)
        val exporter = DsmAssembler()
        exporter.write(2, 0, 1, 0x11, subframe = t0)
        exporter.write(12, 0, 1, 0x22, subframe = t0)
        val saved = exporter.export()
        assertTrue("Expected persisted firstSeenSubframe in export: $saved", saved.contains("2@1400.3600:"))
        assertTrue("Expected persisted firstSeenSubframe in export: $saved", saved.contains("12@1400.3600:"))

        // Round-trip preserves firstSeenSubframe identically
        val restored = DsmAssembler()
        restored.import(saved)
        assertEquals(saved, restored.export())

        // Persisted age is enforced immediately without granting a fresh 1 h window on restart
        assertEquals(0, restored.expireStale(t0.addSeconds(DsmAssembler.KROOT_EXPIRY_SECONDS)))
        assertNotNull(restored.progress(2))
        assertEquals(1, restored.expireStale(t0.addSeconds(DsmAssembler.KROOT_EXPIRY_SECONDS + 30)))
        assertNull(restored.progress(2))
        assertNotNull(restored.progress(12))

        // PKR still expires at 13 h from persisted t0, making export() empty
        assertEquals(1, restored.expireStale(t0.addSeconds(DsmAssembler.PKR_EXPIRY_SECONDS + 30)))
        assertNull(restored.progress(12))
        assertEquals("", restored.export())

        // Legacy untimestamped export string remains backward compatible
        val legacy = DsmAssembler()
        legacy.import("2:0=2/00110000000000000000000000")
        assertNotNull(legacy.progress(2))
        assertEquals("2:0=2/00110000000000000000000000", legacy.export())

        // Malformed timestamp is rejected safely (entries cleared)
        val bad = DsmAssembler()
        bad.import("2@bad:0=2/00110000000000000000000000")
        assertEquals("", bad.export())
    }

    @Test
    fun engine_dsmExpiry_persistedAcrossRestartAndExportBecomesEmpty() {
        val real = captureRealKroot()
        val krootBytes = real.dsmKroot
        val nmaHeader = real.nmaHeader.toByte()
        val dsmId = 1
        val t0 = Gst(1400, 0)

        // Session 1: collect blocks 0..3 at t0 (incomplete) and export
        val session1 = OsnmaEngine(
            Bits.fromHex(TestVectors.MERKLE_ROOT_1),
            listOf(TestVectors.publicKey1()),
            config = OsnmaConfig()
        )
        for (b in 0 until 4) {
            feedDsmBlock(
                session1, svn = b + 1, subframe = t0, nmaHeader = nmaHeader,
                dsmId = dsmId, blockId = b, blockBytes = krootBytes.copyOfRange(b * 13, (b + 1) * 13)
            )
        }
        val saved = session1.exportDsm()
        assertTrue(saved.startsWith("1@1400.0:"))

        // Session 2a: restart 30 min later (within 1 h) -> restored blocks survive and KROOT completes
        val session2a = OsnmaEngine(
            Bits.fromHex(TestVectors.MERKLE_ROOT_1),
            listOf(TestVectors.publicKey1()),
            storedDsm = saved,
            config = OsnmaConfig()
        )
        val t30m = t0.addSeconds(1800)
        for (b in 4 until 8) {
            feedDsmBlock(
                session2a, svn = b + 1, subframe = t30m, nmaHeader = nmaHeader,
                dsmId = dsmId, blockId = b, blockBytes = krootBytes.copyOfRange(b * 13, (b + 1) * 13)
            )
        }
        assertEquals(1, session2a.statistics.krootVerified)

        // Session 2b: restart 61 min later (> 1 h) -> restored partial KROOT expires and exportDsm() is empty
        val session2b = OsnmaEngine(
            Bits.fromHex(TestVectors.MERKLE_ROOT_1),
            listOf(TestVectors.publicKey1()),
            storedDsm = saved,
            config = OsnmaConfig()
        )
        val t61m = t0.addSeconds(DsmAssembler.KROOT_EXPIRY_SECONDS + 60)
        // Only page 0 arrives and subframe flushes -> expireStale drops expired restored KROOT
        session2b.feedPage(1, t61m.addSeconds(1), buildDsmPage(nmaHeader))
        session2b.flushSubframe()
        assertEquals("", session2b.exportDsm())
        assertNull(session2b.status().krootProgress)
    }

    @Test
    fun engine_dsmExpiry_restoredCompleteSignedPrefixExpiresBeforeFirstPage0Recovery() {
        val real = captureRealKroot()
        val krootBytes = real.dsmKroot
        val nmaHeader = real.nmaHeader.toByte()
        val dsmId = 1
        val t0 = Gst(1400, 0)
        val sigEnd = DsmKroot.signatureEndByte(krootBytes)!!
        assertTrue(sigEnd < krootBytes.size)

        // Export an unverified KROOT with all signed-prefix bytes present (missing trailing padding)
        val assembler = DsmAssembler()
        for (pos in 0 until sigEnd) {
            assembler.write(dsmId, pos / DsmAssembler.BLOCK_BYTES, pos % DsmAssembler.BLOCK_BYTES, krootBytes[pos], subframe = t0)
        }
        val saved = assembler.export()
        assertTrue(saved.startsWith("1@1400.0:"))

        // Expired (> 1 h): very first page 0 must expire the restored KROOT before recheck()
        val expiredSession = OsnmaEngine(
            Bits.fromHex(TestVectors.MERKLE_ROOT_1),
            listOf(TestVectors.publicKey1()),
            storedDsm = saved,
            config = OsnmaConfig()
        )
        val t61m = t0.addSeconds(DsmAssembler.KROOT_EXPIRY_SECONDS + 60)
        expiredSession.feedPage(1, t61m.addSeconds(1), buildDsmPage(nmaHeader))
        assertEquals(0, expiredSession.statistics.krootVerified)
        assertEquals(0, expiredSession.statistics.krootFailed)
        assertEquals("", expiredSession.exportDsm())
        assertNull(expiredSession.status().teslaKey)

        // Control (within 1 h): very first page 0 still recovers and verifies the restored KROOT
        val freshSession = OsnmaEngine(
            Bits.fromHex(TestVectors.MERKLE_ROOT_1),
            listOf(TestVectors.publicKey1()),
            storedDsm = saved,
            config = OsnmaConfig()
        )
        val t30m = t0.addSeconds(1800)
        freshSession.feedPage(1, t30m.addSeconds(1), buildDsmPage(nmaHeader))
        assertEquals(1, freshSession.statistics.krootVerified)
        assertEquals(0, freshSession.statistics.krootFailed)
        assertNotNull(freshSession.status().teslaKey)
    }

    @Test
    fun dsmAssembler_inferredWriteAfterMarkVerified_ignoredWithoutWarningOrMutation() {
        val real = captureRealKroot()
        val krootBytes = real.dsmKroot
        val sigEnd = DsmKroot(krootBytes).signatureEndByte!!
        val signedPrefix = krootBytes.copyOf(sigEnd)
        val expectedPadding = krootBytes.copyOfRange(sigEnd, krootBytes.size)
        val dsmId = 1
        val t0 = Gst(1400, 0)

        val assembler = DsmAssembler()
        var completed: DsmAssembler.Completed? = null
        for (pos in 0 until sigEnd) {
            val res = assembler.write(
                dsmId,
                pos / DsmAssembler.BLOCK_BYTES,
                pos % DsmAssembler.BLOCK_BYTES,
                krootBytes[pos],
                subframe = t0,
                krootPaddingSkip = true
            )
            if (res != null) completed = res
        }
        assertNotNull(completed)
        assertTrue(assembler.markVerified(dsmId, signedPrefix, completed!!.generation, expectedPadding))
        val fillBefore = assembler.blockFill(dsmId, 8)
        val exportBefore = assembler.export()

        var mismatches = 0
        // Mis-inferred mismatching trailing padding byte must not fire warning or store anything
        assertNull(
            assembler.write(
                dsmId,
                sigEnd / DsmAssembler.BLOCK_BYTES,
                sigEnd % DsmAssembler.BLOCK_BYTES,
                (krootBytes[sigEnd].toInt() xor 0xFF).toByte(),
                subframe = t0.addSeconds(30),
                inferred = true,
                krootPaddingSkip = true,
                onLatePaddingMismatch = { mismatches++ }
            )
        )
        assertEquals(0, mismatches)
        assertEquals(fillBefore, assembler.blockFill(dsmId, 8))
        assertEquals(exportBefore, assembler.export())

        // Inferred matching trailing padding byte is also skipped once entry is verified
        val matchPos = sigEnd + 1
        assertNull(
            assembler.write(
                dsmId,
                matchPos / DsmAssembler.BLOCK_BYTES,
                matchPos % DsmAssembler.BLOCK_BYTES,
                krootBytes[matchPos],
                subframe = t0.addSeconds(30),
                inferred = true,
                krootPaddingSkip = true,
                onLatePaddingMismatch = { mismatches++ }
            )
        )
        assertEquals(0, mismatches)
        assertEquals(fillBefore, assembler.blockFill(dsmId, 8))
        assertEquals(exportBefore, assembler.export())

        // Confirmed mismatching trailing padding byte still triggers mismatch callback
        assertNull(
            assembler.write(
                dsmId,
                sigEnd / DsmAssembler.BLOCK_BYTES,
                sigEnd % DsmAssembler.BLOCK_BYTES,
                (krootBytes[sigEnd].toInt() xor 0xFF).toByte(),
                subframe = t0.addSeconds(60),
                inferred = false,
                krootPaddingSkip = true,
                onLatePaddingMismatch = { mismatches++ }
            )
        )
        assertEquals(1, mismatches)
        assertEquals(exportBefore, assembler.export())
    }

    @Test
    fun dsmAssembler_dropRestoredAndDropInferred_resetWindowOnlyWhenEmpty() {
        val t0 = Gst(1400, 0)
        val t55m = t0.addSeconds(DsmAssembler.KROOT_EXPIRY_SECONDS - 300)
        val t61m = t0.addSeconds(DsmAssembler.KROOT_EXPIRY_SECONDS + 60)

        // Build a restored snapshot anchored at t0
        val saved = DsmAssembler().apply {
            write(1, 0, 1, 0x11, subframe = t0)
        }.export()
        assertTrue(saved.startsWith("1@1400.0:"))

        // 1) Restored-only entry cleared by dropRestored(): fresh byte before old deadline starts
        //    a new collection window and survives an expiry sweep just after the old 1 h deadline
        val restoredOnly = DsmAssembler().apply { import(saved) }
        restoredOnly.dropRestored(1)
        assertNull(restoredOnly.progress(1))
        restoredOnly.write(1, 0, 2, 0x22, subframe = t55m)
        assertEquals(0, restoredOnly.expireStale(t61m))
        assertNotNull(restoredOnly.progress(1))
        assertTrue(restoredOnly.export().startsWith("1@${t55m.wn}.${t55m.tow}:"))
        // Fresh window still expires 1 h after t55m
        assertEquals(1, restoredOnly.expireStale(t55m.addSeconds(DsmAssembler.KROOT_EXPIRY_SECONDS + 30)))
        assertEquals("", restoredOnly.export())

        // 2) Mixed restored + live entry: dropRestored() preserves the remaining live byte AND the
        //    original t0 deadline so it expires just after the old 1 h limit
        val mixed = DsmAssembler().apply { import(saved) }
        mixed.write(1, 0, 2, 0x22, subframe = t55m)
        mixed.dropRestored(1)
        assertNotNull(mixed.progress(1))
        assertTrue(mixed.export().startsWith("1@1400.0:"))
        assertEquals(1, mixed.expireStale(t61m))
        assertNull(mixed.progress(1))
        assertEquals("", mixed.export())

        // 3) Inferred-only entry cleared by dropInferred() also removes the empty entry so the
        //    next confirmed write starts a fresh collection window
        val inferredOnly = DsmAssembler()
        inferredOnly.write(2, 0, 1, 0x33, subframe = t0, inferred = true)
        assertEquals(1, inferredOnly.dropInferred(2))
        assertNull(inferredOnly.progress(2))
        inferredOnly.write(2, 0, 2, 0x44, subframe = t55m)
        assertEquals(0, inferredOnly.expireStale(t61m))
        assertTrue(inferredOnly.export().startsWith("2@${t55m.wn}.${t55m.tow}:"))
    }
}
