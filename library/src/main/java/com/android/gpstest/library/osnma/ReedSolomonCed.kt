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

/**
 * Arithmetic over GF(2^8) with primitive polynomial 0x11D (x^8 + x^4 + x^3 + x^2 + 1) and
 * generator alpha = 2, as specified by the Galileo OS SIS ICD Annex B for I/NAV Reed-Solomon CED
 * recovery.
 *
 * Polynomials are represented low-degree first: `poly[k]` is the coefficient of x^k.
 */
internal object Gf256 {

    private const val PRIMITIVE_POLY = 0x11D

    /** Antilogarithm table: `exp[i] = alpha^(i mod 255)` for `i in 0 until 512`. */
    val exp = IntArray(512)

    /** Discrete logarithm table: `log[alpha^i] = i` for non-zero elements, `log[0] = -1`. */
    val log = IntArray(256)

    init {
        log.fill(-1)
        var x = 1
        for (i in 0 until 255) {
            exp[i] = x
            log[x] = i
            x = x shl 1
            if (x and 0x100 != 0) {
                x = x xor PRIMITIVE_POLY
            }
        }
        for (i in 255 until 512) {
            exp[i] = exp[i - 255]
        }
    }

    fun mul(a: Int, b: Int): Int {
        val aa = a and 0xFF
        val bb = b and 0xFF
        if (aa == 0 || bb == 0) return 0
        return exp[log[aa] + log[bb]]
    }

    fun div(a: Int, b: Int): Int {
        val aa = a and 0xFF
        val bb = b and 0xFF
        require(bb != 0) { "Division by zero in GF(2^8)" }
        if (aa == 0) return 0
        return exp[log[aa] + 255 - log[bb]]
    }

    /** Evaluates `sum_{k} poly[k] * x^k` (low-degree first) at [x]. */
    fun polyEval(poly: IntArray, x: Int): Int {
        val xx = x and 0xFF
        var acc = 0
        for (i in poly.size - 1 downTo 0) {
            acc = mul(acc, xx) xor (poly[i] and 0xFF)
        }
        return acc
    }

    /** Multiplies two polynomials [a] and [b] over GF(2^8). */
    fun polyMul(a: IntArray, b: IntArray): IntArray {
        if (a.isEmpty() || b.isEmpty()) return IntArray(0)
        val result = IntArray(a.size + b.size - 1)
        for (i in a.indices) {
            val ai = a[i] and 0xFF
            if (ai == 0) continue
            for (j in b.indices) {
                val bj = b[j] and 0xFF
                if (bj == 0) continue
                result[i + j] = result[i + j] xor mul(ai, bj)
            }
        }
        return result
    }
}

/**
 * Erasure-only decoder for Galileo's shortened Reed-Solomon RS(255, 195) -> (118, 58) code using
 * Forney's algorithm.
 *
 * Codewords have length 118 in standard polynomial order (`c[0] * x^117 + ... + c[117]`), i.e.
 * after reversing the Galileo 58-byte information and 60-byte parity halves independently.
 */
internal object Rs255_195ErasureDecoder {

    const val NSYM = 60
    const val FCR = 1
    const val INFO_BYTES = 58
    const val PARITY_BYTES = 60
    const val CODEWORD_BYTES = INFO_BYTES + PARITY_BYTES

    private fun syndrome(codeword: ByteArray, index: Int): Int {
        val root = Gf256.exp[index + FCR]
        var acc = 0
        for (i in 0 until CODEWORD_BYTES) {
            acc = Gf256.mul(acc, root) xor (codeword[i].toInt() and 0xFF)
        }
        return acc
    }

    /** Returns true iff [codeword] has length 118 and all 60 syndromes equal zero. */
    fun verifySyndromes(codeword: ByteArray): Boolean {
        if (codeword.size != CODEWORD_BYTES) return false
        for (j in 0 until NSYM) {
            if (syndrome(codeword, j) != 0) return false
        }
        return true
    }

    /**
     * Decodes [codeword] (length 118, standard polynomial order) given known [erasurePositions]
     * in `0 until 118`.
     *
     * Returns the recovered 118-byte codeword, or null if input dimensions/positions are invalid,
     * there are more than [NSYM] unique erasures, or un-erased errors remain after correction.
     */
    fun decode(codeword: ByteArray, erasurePositions: IntArray): ByteArray? {
        if (codeword.size != CODEWORD_BYTES) return null

        val seen = BooleanArray(CODEWORD_BYTES)
        val unique = IntArray(erasurePositions.size)
        var erasureCount = 0
        for (pos in erasurePositions) {
            if (pos !in 0 until CODEWORD_BYTES) return null
            if (!seen[pos]) {
                seen[pos] = true
                unique[erasureCount++] = pos
            }
        }
        if (erasureCount > NSYM) return null

        val erasures = if (erasureCount == unique.size) unique else unique.copyOf(erasureCount)
        val out = codeword.copyOf()
        for (e in erasures) {
            out[e] = 0
        }

        val syndromes = computeSyndromes(out)
        var allZero = true
        for (s in syndromes) {
            if (s != 0) {
                allZero = false
                break
            }
        }
        if (allZero) return out
        if (erasures.isEmpty()) return null

        // Build erasure locator polynomial Lambda(x) = prod_{e} (1 + x * X_e), low-degree first
        var lambda = intArrayOf(1)
        val factor = IntArray(2)
        factor[0] = 1
        for (e in erasures) {
            factor[1] = Gf256.exp[CODEWORD_BYTES - 1 - e]
            lambda = Gf256.polyMul(lambda, factor)
        }

        // Error evaluator polynomial Omega(x) = (S(x) * Lambda(x)) mod x^NSYM
        val prod = Gf256.polyMul(syndromes, lambda)
        val omega = IntArray(NSYM) { i -> if (i < prod.size) prod[i] else 0 }

        // Formal derivative Lambda'(x) over GF(2^8): odd k -> deriv[k - 1] = lambda[k], even k -> 0
        val deriv = IntArray(lambda.size - 1)
        var k = 1
        while (k < lambda.size) {
            deriv[k - 1] = lambda[k]
            k += 2
        }

        // Forney formula with FCR = 1: E_e = Omega(X_e^-1) / Lambda'(X_e^-1)
        for (e in erasures) {
            val power = CODEWORD_BYTES - 1 - e
            val xInv = Gf256.exp[(255 - power) % 255]
            val num = Gf256.polyEval(omega, xInv)
            val den = Gf256.polyEval(deriv, xInv)
            if (den == 0) return null
            val errVal = Gf256.div(num, den)
            out[e] = ((out[e].toInt() and 0xFF) xor errVal).toByte()
        }

        if (!verifySyndromes(out)) return null
        return out
    }

    private fun computeSyndromes(codeword: ByteArray): IntArray =
        IntArray(NSYM) { j -> syndrome(codeword, j) }
}

/**
 * Per-satellite buffer that collects Galileo I/NAV CED words (WT 1-4) and Reed-Solomon CED
 * parity words (WT 17-20) and recovers missing WT 1-4 words as soon as any 4 words from the same
 * IODnav epoch have been received.
 *
 * See Galileo OS SIS ICD Annex B (Reed-Solomon Clock and Ephemeris Data).
 */
internal class ReedSolomonCedStore {

    private class SatBuffer {
        var firstUpdateGst: Gst? = null
        var fullIod: Int? = null
        var iod2Lsb: Int? = null
        /** Bitmask of rsWords (bits 0..3) not yet validated against [fullIod] */
        var preFullIodRsMask: Int = 0
        /** Bitmask of rsWords (bits 0..3) validated by a successful decode for [fullIod] */
        var verifiedRsMask: Int = 0
        /** Directly received CED words (WT 1..4) and their latest reception timestamps */
        val cedWords: Array<ByteArray?> = arrayOfNulls(4)
        val cedGst: Array<Gst?> = arrayOfNulls(4)
        /** Directly received RS parity words (WT 17..20) and their latest reception timestamps */
        val rsWords: Array<ByteArray?> = arrayOfNulls(4)
        val rsGst: Array<Gst?> = arrayOfNulls(4)
        /** Latest subframe where WT 1..4 was directly received or RS-recovered for this epoch */
        val cedFreshSubframe: Array<Gst?> = arrayOfNulls(4)

        fun reset(newFullIod: Int? = null, newIod2Lsb: Int? = null, gst: Gst? = null) {
            firstUpdateGst = gst
            preFullIodRsMask = 0
            verifiedRsMask = 0
            if (newFullIod != null) {
                fullIod = newFullIod
                iod2Lsb = newFullIod and 0x3
            } else {
                fullIod = null
                iod2Lsb = newIod2Lsb
            }
            cedWords.fill(null)
            cedGst.fill(null)
            rsWords.fill(null)
            rsGst.fill(null)
            cedFreshSubframe.fill(null)
        }

        fun oldestRetainedGst(): Gst? {
            var oldest: Gst? = null
            for (g in cedGst) {
                if (g != null && (oldest == null || g < oldest)) oldest = g
            }
            for (g in rsGst) {
                if (g != null && (oldest == null || g < oldest)) oldest = g
            }
            return oldest
        }
    }

    private val buffers = HashMap<Int, SatBuffer>()

    class RecoveredWord(val wordType: Int, val word: ByteArray, val subframe: Gst)

    /**
     * Feeds a 16-byte (128-bit) Galileo I/NAV word from satellite [svn] at [gst].
     *
     * Only word types 1..4 and 17..20 are processed; all other word types or malformed sizes are
     * ignored and return an empty list. When at least 4 words from the same IOD epoch are
     * available and at least one CED word (WT 1..4) is missing, attempts RS erasure decoding and
     * returns the recovered `(wt, word)` pairs for WT 1..4. Once an epoch has been recovered, a
     * subsequent fresh sufficient group (at least 4 newly received words in subframes strictly
     * newer than a CED word's last direct or recovered subframe) re-decodes and refreshes the
     * stale CED words so OSNMA COP checks stay satisfied without extending stale inputs.
     */
    fun feed(svn: Int, gst: Gst, word: ByteArray): List<Pair<Int, ByteArray>> =
        feedRecovered(svn, gst, word).map { it.wordType to it.word }

    /**
     * Like [feed], but includes the effective subframe of each recovered word: the oldest subframe
     * among the received input words used to decode it, so callers enforce the same COP age
     * semantics as directly received words.
     */
    fun feedRecovered(svn: Int, gst: Gst, word: ByteArray): List<RecoveredWord> {
        if (word.size != WORD_BYTES) return emptyList()
        val wt = Bits.readInt(word, 0, 6)
        val isCed = wt in 1..4
        val isRs = wt in 17..20
        if (!isCed && !isRs) return emptyList()

        val buf = buffers.getOrPut(svn) { SatBuffer() }
        val firstGst = buf.firstUpdateGst
        if (firstGst != null &&
            (gst < firstGst || gst.totalSeconds - firstGst.totalSeconds > MAX_GAP_SECONDS)
        ) {
            buf.reset()
        }

        val currentSf = gst.subframe()
        if (isCed) {
            val fullIod = Bits.readInt(word, 6, 10)
            val iod2 = fullIod and 0x3
            if (buf.iod2Lsb != iod2) {
                buf.reset(newFullIod = fullIod, gst = gst)
            } else if (buf.fullIod != null && buf.fullIod != fullIod) {
                // Full IOD changed while sharing the same 2-LSB iod2: discard old CED words and
                // RS words already verified for (or strictly older than) the old epoch, but retain
                // unverified same-iod2 parity words with their original timestamps as candidates to
                // validate against the incoming CED word (or evict if validation fails).
                var newestOldCedSf: Gst? = null
                for (g in buf.cedGst) {
                    if (g != null) {
                        val sf = g.subframe()
                        if (newestOldCedSf == null || sf > newestOldCedSf) newestOldCedSf = sf
                    }
                }
                buf.cedWords.fill(null)
                buf.cedGst.fill(null)
                buf.cedFreshSubframe.fill(null)
                var candidateMask = 0
                for (i in 0 until 4) {
                    if (buf.rsWords[i] != null) {
                        val olderThanOldCed = newestOldCedSf != null &&
                            buf.rsGst[i]!!.subframe() < newestOldCedSf
                        if ((buf.verifiedRsMask and (1 shl i)) != 0 || olderThanOldCed) {
                            buf.rsWords[i] = null
                            buf.rsGst[i] = null
                        } else {
                            candidateMask = candidateMask or (1 shl i)
                        }
                    }
                }
                buf.fullIod = fullIod
                buf.preFullIodRsMask = candidateMask
                buf.verifiedRsMask = 0
            } else if (buf.fullIod == null && buf.iod2Lsb == iod2) {
                buf.fullIod = fullIod
            }
            val idx = wt - 1
            buf.cedWords[idx] = word.copyOf()
            buf.cedGst[idx] = gst
            buf.cedFreshSubframe[idx] = currentSf
            buf.firstUpdateGst = buf.oldestRetainedGst()
        } else {
            val iod2 = Bits.readInt(word, 14, 2)
            if (buf.iod2Lsb != iod2) {
                buf.reset(newIod2Lsb = iod2, gst = gst)
            }
            val rsIdx = wt - 17
            val bit = 1 shl rsIdx
            buf.rsWords[rsIdx] = word.copyOf()
            buf.rsGst[rsIdx] = gst
            buf.firstUpdateGst = buf.oldestRetainedGst()
            // Overwriting a parity slot clears prior-epoch verification until re-validated
            buf.verifiedRsMask = buf.verifiedRsMask and bit.inv()
            if (buf.fullIod == null) {
                buf.preFullIodRsMask = buf.preFullIodRsMask or bit
            } else {
                buf.preFullIodRsMask = buf.preFullIodRsMask and bit.inv()
            }
        }

        val receivedSfs = ArrayList<Gst>(8)
        for (g in buf.cedGst) if (g != null) receivedSfs.add(g.subframe())
        for (g in buf.rsGst) if (g != null) receivedSfs.add(g.subframe())
        if (receivedSfs.size < 4) return emptyList()

        var hasUnrecoveredCed = false
        for (sf in buf.cedFreshSubframe) {
            if (sf == null) {
                hasUnrecoveredCed = true
                break
            }
        }

        val minSubframe: Gst? = if (hasUnrecoveredCed) {
            null
        } else {
            receivedSfs.sortDescending()
            val fourthNewestSf = receivedSfs[3]
            var needsRefresh = false
            for (sf in buf.cedFreshSubframe) {
                if (sf != null && sf < fourthNewestSf) {
                    needsRefresh = true
                    break
                }
            }
            if (!needsRefresh) return emptyList()
            fourthNewestSf
        }

        var recovered = decodeAndRecover(buf, minSubframe)
        if (recovered.isEmpty() && minSubframe == null && buf.fullIod != null) {
            if (buf.preFullIodRsMask != 0) {
                // If >4 words are present and include older unverified parity alongside a fresher
                // 4-word subset (e.g. a leftover old-epoch RS word from a direct-CED epoch), retry
                // the fresher subset before discarding candidate RS words.
                if (isCed && receivedSfs.size > 4) {
                    receivedSfs.sortDescending()
                    val fourthNewestSf = receivedSfs[3]
                    if (receivedSfs.last() < fourthNewestSf) {
                        recovered = decodeAndRecover(buf, minSubframe = fourthNewestSf)
                    }
                }
                if (recovered.isEmpty()) {
                    // Unverified RS words collected before fullIod was known may belong to an
                    // earlier epoch sharing the same 2-LSB iod2. Drop them while keeping the
                    // newer CED words (and any post-fullIod RS words) and preserving the oldest
                    // retained reception time so the 1800-second age guard still applies.
                    for (i in 0 until 4) {
                        if ((buf.preFullIodRsMask and (1 shl i)) != 0) {
                            buf.rsWords[i] = null
                            buf.rsGst[i] = null
                        }
                    }
                    buf.preFullIodRsMask = 0
                    buf.firstUpdateGst = buf.oldestRetainedGst()
                }
            } else if (!isCed) {
                // If incomplete CED words from an earlier epoch remain buffered while all 4 RS
                // parity words have arrived in strictly newer subframes (same 2-LSB iod2), retry
                // decoding from the fresh parity-only group so recovery is not stalled.
                var oldestRsSf: Gst? = null
                var allRsPresent = true
                for (g in buf.rsGst) {
                    if (g == null) {
                        allRsPresent = false
                        break
                    }
                    val sf = g.subframe()
                    if (oldestRsSf == null || sf < oldestRsSf) oldestRsSf = sf
                }
                if (allRsPresent && oldestRsSf != null) {
                    var newestCedSf: Gst? = null
                    for (g in buf.cedGst) {
                        if (g != null) {
                            val sf = g.subframe()
                            if (newestCedSf == null || sf > newestCedSf) newestCedSf = sf
                        }
                    }
                    if (newestCedSf == null || oldestRsSf > newestCedSf) {
                        recovered = decodeAndRecover(buf, minSubframe = oldestRsSf)
                    }
                }
            }
        }
        return recovered
    }

    private fun decodeAndRecover(
        buf: SatBuffer,
        minSubframe: Gst?
    ): List<RecoveredWord> {
        val iod2Lsb = buf.iod2Lsb ?: return emptyList()
        val includeCed = BooleanArray(4) { i ->
            buf.cedWords[i] != null &&
                (minSubframe == null || buf.cedGst[i]!!.subframe() >= minSubframe)
        }
        val includeRs = BooleanArray(4) { i ->
            buf.rsWords[i] != null &&
                (minSubframe == null || buf.rsGst[i]!!.subframe() >= minSubframe)
        }
        var oldestUsedSf: Gst? = null
        for (i in 0 until 4) {
            if (includeCed[i]) {
                val sf = buf.cedGst[i]!!.subframe()
                if (oldestUsedSf == null || sf < oldestUsedSf) oldestUsedSf = sf
            }
            if (includeRs[i]) {
                val sf = buf.rsGst[i]!!.subframe()
                if (oldestUsedSf == null || sf < oldestUsedSf) oldestUsedSf = sf
            }
        }
        val effectiveSf = oldestUsedSf ?: return emptyList()
        val codeVectorGal = ByteArray(Rs255_195ErasureDecoder.CODEWORD_BYTES)

        // Pack 58-byte information vector (bytes 0..57)
        if (includeCed[0]) {
            val w1 = buf.cedWords[0]!!
            System.arraycopy(w1, 0, codeVectorGal, 0, WORD_BYTES)
            Bits.copy(w1, 14, codeVectorGal, 6, 2)
            Bits.copy(w1, 6, codeVectorGal, 8, 8)
        } else {
            codeVectorGal[0] = ((1 shl 2) or iod2Lsb).toByte()
        }
        for (i in 0 until 3) {
            if (includeCed[i + 1]) {
                val w = buf.cedWords[i + 1]!!
                System.arraycopy(w, 2, codeVectorGal, 16 + 14 * i, 14)
            }
        }

        // Pack 60-byte parity vector (bytes 58..117)
        for (i in 0 until 4) {
            if (includeRs[i]) {
                val w = buf.rsWords[i]!!
                val base = Rs255_195ErasureDecoder.INFO_BYTES + 15 * i
                codeVectorGal[base] = Bits.readInt(w, 6, 8).toByte()
                System.arraycopy(w, 2, codeVectorGal, base + 1, 14)
            }
        }

        // Collect erasure positions in Galileo order and swap to standard RS polynomial order
        val erasuresGal = collectErasurePositions(includeCed, includeRs)
        val codeVectorStd = swapCodeVectorFormat(codeVectorGal)
        val erasuresStd = IntArray(erasuresGal.size) { i -> swapErasurePosition(erasuresGal[i]) }

        val decodedStd = Rs255_195ErasureDecoder.decode(codeVectorStd, erasuresStd)
            ?: return emptyList()
        val decodedGal = swapCodeVectorFormat(decodedStd)

        // Extract recovered WT 1..4, IODnav, and WT 17..20
        if (Bits.readInt(decodedGal, 0, 6) != 1) return emptyList()
        val recoveredIod2 = Bits.readInt(decodedGal, 6, 2)
        val recoveredIod8Msb = Bits.readInt(decodedGal, 8, 8)
        val recoveredFullIod = (recoveredIod8Msb shl 2) or recoveredIod2

        // IOD sanity checks before mutating buffer. A fully validated parity-only group (all 4
        // RS words, no CED words) may establish a new fullIod sharing the same 2-LSB iod2.
        if (recoveredIod2 != iod2Lsb) return emptyList()
        val anyCedIncluded = includeCed.any { it }
        val allRsIncluded = includeRs.all { it }
        val parityOnlyEpochSwitch = !anyCedIncluded && allRsIncluded &&
            buf.fullIod != null && buf.fullIod != recoveredFullIod
        if (buf.fullIod != null && buf.fullIod != recoveredFullIod && !parityOnlyEpochSwitch) {
            return emptyList()
        }

        val decodedCedWords = Array(4) { ByteArray(WORD_BYTES) }
        // WT 1
        System.arraycopy(decodedGal, 0, decodedCedWords[0], 0, WORD_BYTES)
        Bits.write(decodedCedWords[0], 6, 10, recoveredFullIod.toLong())
        // WT 2, 3, 4
        for (i in 0 until 3) {
            val w = decodedCedWords[i + 1]
            Bits.write(w, 0, 6, (i + 2).toLong())
            Bits.write(w, 6, 10, recoveredFullIod.toLong())
            System.arraycopy(decodedGal, 16 + 14 * i, w, 2, 14)
        }

        // WT 17, 18, 19, 20
        val decodedRsWords = Array(4) { ByteArray(WORD_BYTES) }
        for (i in 0 until 4) {
            val w = decodedRsWords[i]
            val base = Rs255_195ErasureDecoder.INFO_BYTES + 15 * i
            Bits.write(w, 0, 6, (i + 17).toLong())
            Bits.write(w, 6, 8, (decodedGal[base].toInt() and 0xFF).toLong())
            Bits.write(w, 14, 2, recoveredIod2.toLong())
            System.arraycopy(decodedGal, base + 1, w, 2, 14)
        }

        // Word-by-word sanity checks against all included received words before mutating buffer
        for (i in 0 until 4) {
            if (includeCed[i] && !buf.cedWords[i]!!.contentEquals(decodedCedWords[i])) {
                return emptyList()
            }
        }
        for (i in 0 until 4) {
            if (includeRs[i] && !buf.rsWords[i]!!.contentEquals(decodedRsWords[i])) {
                return emptyList()
            }
        }

        // When a validated parity-only group transitions to a new epoch sharing iod2, drop stale
        // retained words from the prior epoch before recording the new fullIod and emitting WT 1-4.
        if (parityOnlyEpochSwitch) {
            buf.cedWords.fill(null)
            buf.cedGst.fill(null)
            buf.cedFreshSubframe.fill(null)
            buf.verifiedRsMask = 0
            for (i in 0 until 4) {
                if (!includeRs[i]) {
                    buf.rsWords[i] = null
                    buf.rsGst[i] = null
                }
            }
            buf.firstUpdateGst = buf.oldestRetainedGst()
        } else if (buf.preFullIodRsMask != 0) {
            // Drop any unverified candidate RS words excluded from this successful decode (e.g. an
            // older stale parity word bypassed by a fresher subset) so they cannot linger.
            var dropped = false
            for (i in 0 until 4) {
                if ((buf.preFullIodRsMask and (1 shl i)) != 0 && !includeRs[i]) {
                    buf.rsWords[i] = null
                    buf.rsGst[i] = null
                    dropped = true
                }
            }
            if (dropped) {
                buf.firstUpdateGst = buf.oldestRetainedGst()
            }
        }

        // Record epoch IOD, mark included RS words as verified for this epoch, and emit newly
        // recovered or refreshed CED words without writing decoded words into cedWords/rsWords.
        buf.fullIod = recoveredFullIod
        buf.preFullIodRsMask = 0
        for (i in 0 until 4) {
            if (includeRs[i]) {
                buf.verifiedRsMask = buf.verifiedRsMask or (1 shl i)
            }
        }
        val emitted = ArrayList<RecoveredWord>(4)
        for (i in 0 until 4) {
            val lastSf = buf.cedFreshSubframe[i]
            val shouldEmit = if (minSubframe == null) {
                lastSf == null
            } else {
                lastSf == null || lastSf < minSubframe
            }
            if (shouldEmit) {
                buf.cedFreshSubframe[i] = effectiveSf
                emitted.add(RecoveredWord(i + 1, decodedCedWords[i].copyOf(), effectiveSf))
            }
        }
        return emitted
    }

    private fun collectErasurePositions(
        includeCed: BooleanArray,
        includeRs: BooleanArray
    ): IntArray {
        val positions = IntArray(Rs255_195ErasureDecoder.CODEWORD_BYTES)
        var count = 0
        for (i in 0 until 4) {
            if (!includeCed[i]) {
                if (i == 0) {
                    // Byte 0 is always known: 0b000001 || iod2Lsb
                    for (p in 1..15) positions[count++] = p
                } else {
                    val start = 16 + 14 * (i - 1)
                    for (p in start until start + 14) positions[count++] = p
                }
            }
        }
        for (i in 0 until 4) {
            if (!includeRs[i]) {
                val start = Rs255_195ErasureDecoder.INFO_BYTES + 15 * i
                for (p in start until start + 15) positions[count++] = p
            }
        }
        return positions.copyOf(count)
    }

    companion object {
        private const val WORD_BYTES = 16
        private const val MAX_GAP_SECONDS = 1800L

        /**
         * Reverses the 58-byte information half and 60-byte parity half independently to convert
         * between Galileo ICD byte ordering and standard RS polynomial ordering.
         */
        internal fun swapCodeVectorFormat(codeVector: ByteArray): ByteArray {
            require(codeVector.size == Rs255_195ErasureDecoder.CODEWORD_BYTES)
            val out = ByteArray(Rs255_195ErasureDecoder.CODEWORD_BYTES)
            for (i in 0 until Rs255_195ErasureDecoder.INFO_BYTES) {
                out[i] = codeVector[Rs255_195ErasureDecoder.INFO_BYTES - 1 - i]
            }
            for (i in 0 until Rs255_195ErasureDecoder.PARITY_BYTES) {
                out[Rs255_195ErasureDecoder.INFO_BYTES + i] =
                    codeVector[Rs255_195ErasureDecoder.CODEWORD_BYTES - 1 - i]
            }
            return out
        }

        /** Maps an erasure index between Galileo ICD order and standard RS polynomial order. */
        internal fun swapErasurePosition(index: Int): Int =
            if (index <= 57) 57 - index else 117 - index + 58
    }
}
