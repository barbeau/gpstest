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
 * Stores the OSNMA field of every page received, by satellite and subframe, so that the HKROOT and
 * MACK messages can be used even when some pages are missing.
 *
 * Each page carries 8 HKROOT bits and 32 MACK bits (ICD section 2). Instead of waiting for all 15
 * pages of a subframe, the engine uses whatever parts of the messages have arrived: the DSM bytes
 * of any satellite, the TESLA key from the pages of any satellite (all transmit the same key in a
 * subframe) and each tag as soon as its own pages are there. Everything assembled this way is
 * still verified cryptographically, so mixing up parts can only make a check fail.
 */
internal class PageStore(private val depthSubframes: Int = 13) {

    companion object {
        /**
         * How long after its end a subframe still counts as in progress (see [inProgress]):
         * pages of different satellites arrive a few seconds apart at most, so a last page
         * delivered later than this is taken as missing
         */
        const val ENDED_ALLOWANCE_SECONDS = 10
    }

    class SubframePages(val svn: Int, val gstSubframe: Gst) {
        val hkroot = ByteArray(SubframeLayout.HKROOT_BYTES)
        val mack = ByteArray(SubframeLayout.MACK_BYTES)
        /** Bit i set if page i of the subframe was received */
        var mask = 0
        val complete: Boolean get() = mask == SubframeLayout.ALL_PAGES
        fun has(page: Int) = mask and (1 shl page) != 0

        /** True if all pages carrying MACK bits [start, start + length) were received */
        fun hasMackBits(start: Int, length: Int): Boolean {
            if (length <= 0) return true
            for (page in start / 32..(start + length - 1) / 32) if (!has(page)) return false
            return true
        }
    }

    private val bySubframe = LinkedHashMap<Gst, HashMap<Int, SubframePages>>()

    /** Pages that arrived but couldn't be used, per subframe and satellite (bit per page) */
    private val unusable = HashMap<Gst, HashMap<Int, Int>>()

    /** NMA header (HKROOT byte 0) per subframe; the same for all satellites */
    private val headers = HashMap<Gst, Int>()

    private var first: Gst? = null

    /** (Satellite, subframe) pairs with OSNMA data, not counting the first, partial subframe */
    var started = 0L
        private set

    /** Pairs completed (all 15 pages), all subframes */
    var completed = 0L
        private set

    /** Pairs completed in the first subframe */
    var firstCompleted = 0L
        private set

    /**
     * Pairs counted in [started] that aren't complete yet and whose remaining pages may still
     * arrive, so they aren't missing pages (yet): the ones of a subframe that hasn't ended at
     * least [ENDED_ALLOWANCE_SECONDS] before [now].
     *
     * [now] is the newest page time reached by at least two satellites (OsnmaEngine.confirmedTime),
     * from any page, also pages without OSNMA data, which are never stored here: going by the
     * newest stored subframe instead, pairs could stay in progress forever while only such pages
     * arrive. Two satellites, so that one misplaced page can't end subframes early. The allowance covers last pages that
     * arrive after another satellite's first page of the next subframe. Pairs of the first,
     * partial subframe aren't in [started], so they aren't counted here either.
     */
    fun inProgress(now: Gst?): Long {
        val first = first ?: return 0
        var count = 0L
        for ((subframe, satellites) in bySubframe) {
            if (subframe == first) continue
            val ended = subframe.addSubframes(1).addSeconds(ENDED_ALLOWANCE_SECONDS)
            if (now == null || now < ended) count += satellites.values.count { !it.complete }
        }
        return count
    }

    class Stored(val pages: SubframePages, val page: Int, val newlyComplete: Boolean)

    /** A page of [svn] arrived around [gst] but couldn't be used (see [view]) */
    fun markUnusable(svn: Int, gst: Gst) {
        val subframe = gst.subframe()
        val map = unusable.getOrPut(subframe) { HashMap() }
        map[svn] = (map[svn] ?: 0) or (1 shl SubframeLayout.pageOf(gst))
        prune(subframe)
    }

    fun store(svn: Int, gst: Gst, osnma: ByteArray): Stored {
        val subframe = gst.subframe()
        val page = SubframeLayout.pageOf(gst)
        if (first == null) first = subframe
        val map = bySubframe.getOrPut(subframe) { HashMap() }
        val pages = map.getOrPut(svn) {
            if (subframe != first) started++
            SubframePages(svn, subframe)
        }
        val wasComplete = pages.complete
        pages.hkroot[page] = osnma[0]
        System.arraycopy(osnma, 1, pages.mack, page * 4, 4)
        pages.mask = pages.mask or (1 shl page)
        if (page == 0) headers[subframe] = osnma[0].toInt() and 0xFF
        val newlyComplete = !wasComplete && pages.complete
        if (newlyComplete) {
            completed++
            if (subframe == first) firstCompleted++
        }
        prune(subframe)
        return Stored(pages, page, newlyComplete)
    }

    private fun prune(latest: Gst) {
        val oldest = latest.addSubframes(-depthSubframes)
        val it = bySubframe.keys.iterator()
        while (it.hasNext()) {
            val k = it.next()
            if (k < oldest) {
                it.remove()
                headers.remove(k)
            }
        }
        unusable.keys.removeAll { it < oldest }
    }

    fun get(svn: Int, gstSubframe: Gst): SubframePages? = bySubframe[gstSubframe]?.get(svn)

    /**
     * The pages received in the subframe of [now], per satellite sending OSNMA in it or in the
     * previous one (so a satellite doesn't vanish while the first pages of a subframe are still
     * to come). For a satellite that wasn't received in the previous subframe, the pages before
     * its first one in this subframe are before tracking, not missing.
     */
    fun view(now: Gst): SubframePageView {
        val subframe = now.subframe()
        val current = bySubframe[subframe]
        val previous = bySubframe[subframe.addSubframes(-1)]
        val currentUnusable = unusable[subframe]
        val svns = ((current?.keys ?: emptySet()) + (previous?.keys ?: emptySet()) +
                (currentUnusable?.keys ?: emptySet())).sorted()
        return SubframePageView(
            subframe = subframe,
            currentPage = SubframeLayout.pageOf(now),
            satellites = svns.map { svn ->
                val mask = current?.get(svn)?.mask ?: 0
                val trackedFrom = when {
                    previous?.containsKey(svn) == true -> 0
                    mask == 0 -> SubframeLayout.PAGES
                    else -> Integer.numberOfTrailingZeros(mask)
                }
                // A page that arrived, even unusable, means the satellite was being received
                val unusableMask = currentUnusable?.get(svn) ?: 0
                val from = if (unusableMask != 0) {
                    minOf(trackedFrom, Integer.numberOfTrailingZeros(unusableMask))
                } else {
                    trackedFrom
                }
                SatellitePageView(svn, mask, from, unusableMask)
            }
        )
    }

    fun subframe(gstSubframe: Gst): Collection<SubframePages> =
        bySubframe[gstSubframe]?.values ?: emptyList()

    fun header(gstSubframe: Gst): NmaHeader? = headers[gstSubframe]?.let { NmaHeader(it) }

    /** Distinct NMA headers seen recently, newest first */
    fun recentHeaders(): List<NmaHeader> =
        headers.entries
            .sortedByDescending { it.key }
            .map { it.value }
            .distinct()
            .map { NmaHeader(it) }

    fun clear() {
        bySubframe.clear()
        headers.clear()
        unusable.clear()
    }
}

internal object SubframeLayout {
    const val PAGES = 15
    const val HKROOT_BYTES = 15
    const val MACK_BYTES = 60
    const val ALL_PAGES = (1 shl PAGES) - 1

    /** Page (0-14) of the page starting at [gst] within its subframe */
    fun pageOf(gst: Gst): Int = (gst.tow / 2) % PAGES
}

/**
 * Collects DSM-KROOT and DSM-PKR messages byte by byte (ICD section 3.2). All satellites broadcast
 * the same DSMs, so each byte of a DSM block needs to be received only once, from any satellite and
 * any repetition. A block's ID comes from the DSM header (HKROOT byte 1, page 1), so the bytes of a
 * satellite's subframe are only used once its page 1 has been received.
 */
internal class DsmAssembler {

    private var nextGeneration = 1L

    private class Entry(val generation: Long) {
        val blocks = arrayOfNulls<ByteArray>(MAX_BLOCKS)
        val masks = IntArray(MAX_BLOCKS)
        /** Bytes restored from an earlier session and not received again since */
        val restoredMasks = IntArray(MAX_BLOCKS)
        /** Bytes filed under an inferred DSM header and not confirmed since */
        val inferredMasks = IntArray(MAX_BLOCKS)
        var firstSeenSubframe: Gst? = null
        var lastProcessed: ByteArray? = null
        var lastProcessedPaddingMask: Int = 0
        var verifiedSigned: ByteArray? = null
        /** Canonical trailing padding bytes (`sigEnd until totalBytes`) for a verified KROOT */
        var verifiedPadding: ByteArray? = null
    }

    private val entries = HashMap<Int, Entry>()

    class Completed(
        val id: Int,
        val isPkr: Boolean,
        val data: ByteArray,
        val receivedPaddingMask: Int = -1,
        val hasMissingPadding: Boolean = false,
        val generation: Long = 0L
    )

    /**
     * Removes unverified DSM entries whose age exceeds the Receiver Guidelines timeout
     * (1 h for DSM-KROOT, 13 h for DSM-PKR). Restored entries without a start time are stamped
     * with [latestSubframe] so abandoned entries still expire.
     */
    fun expireStale(latestSubframe: Gst): Int {
        var removed = 0
        val it = entries.entries.iterator()
        while (it.hasNext()) {
            val (dsmId, entry) = it.next()
            if (entry.verifiedSigned != null) continue
            val firstSeen = entry.firstSeenSubframe
            if (firstSeen == null) {
                entry.firstSeenSubframe = latestSubframe
                continue
            }
            val limit = if (dsmId >= 12) PKR_EXPIRY_SECONDS else KROOT_EXPIRY_SECONDS
            if (latestSubframe.totalSeconds - firstSeen.totalSeconds > limit) {
                it.remove()
                removed++
            }
        }
        return removed
    }

    /** Writes byte [index] (0-12) of block [blockId] of DSM [dsmId] */
    fun write(
        dsmId: Int,
        blockId: Int,
        index: Int,
        value: Byte,
        subframe: Gst? = null,
        inferred: Boolean = false,
        krootPaddingSkip: Boolean = false,
        onLatePaddingMismatch: (() -> Unit)? = null
    ): Completed? {
        if (subframe != null) expireStale(subframe)
        val entry = entries.getOrPut(dsmId) { Entry(nextGeneration++) }
        if (entry.firstSeenSubframe == null && subframe != null) {
            entry.firstSeenSubframe = subframe
        }
        val bit = 1 shl index
        val verified = entry.verifiedSigned
        if (inferred && verified != null) {
            return null
        }
        // Both live-confirmed and restored bytes are protected against unconfirmed inferred writes
        val protected = (entry.masks[blockId] and bit) != 0 &&
            (entry.inferredMasks[blockId] and bit) == 0
        if (inferred && protected) {
            return completed(dsmId, entry, krootPaddingSkip)
        }
        val block = entry.blocks[blockId]
            ?: ByteArray(BLOCK_BYTES).also { entry.blocks[blockId] = it }
        val pos = blockId * BLOCK_BYTES + index
        if (verified != null && pos < verified.size &&
            verified[pos] != value
        ) {
            entry.verifiedSigned = null
            entry.verifiedPadding = null
            entry.lastProcessed = null
            entry.lastProcessedPaddingMask = 0
            entry.firstSeenSubframe = subframe
        } else if (verified != null && pos >= verified.size) {
            val expectedPad = entry.verifiedPadding
            val padIdx = pos - verified.size
            if (expectedPad != null && padIdx in expectedPad.indices &&
                expectedPad[padIdx] != value
            ) {
                // Late trailing padding byte arrived after early verification and does not match
                // the canonical ICD Eq. 7 padding: report mismatch without corrupting stored bytes
                // or invalidating the already ECDSA-verified prefix.
                onLatePaddingMismatch?.invoke()
                return null
            }
        }
        block[index] = value
        entry.masks[blockId] = entry.masks[blockId] or bit
        if (inferred) {
            entry.inferredMasks[blockId] = entry.inferredMasks[blockId] or bit
        } else {
            entry.inferredMasks[blockId] = entry.inferredMasks[blockId] and bit.inv()
            entry.restoredMasks[blockId] = entry.restoredMasks[blockId] and bit.inv()
        }
        return completed(dsmId, entry, krootPaddingSkip)
    }

    /** Re-checks whether [dsmId] is complete (e.g. after evicting inferred trailing padding) */
    fun recheck(dsmId: Int, krootPaddingSkip: Boolean): Completed? {
        val entry = entries[dsmId] ?: return null
        return completed(dsmId, entry, krootPaddingSkip)
    }

    /** Clears the completion dedup cache so [recheck] or a future write can re-emit [dsmId] */
    fun clearLastProcessed(dsmId: Int, generation: Long? = null) {
        val entry = entries[dsmId] ?: return
        if (generation != null && entry.generation != generation) return
        entry.lastProcessed = null
        entry.lastProcessedPaddingMask = 0
    }

    private fun hasPrefix(entry: Entry, prefix: ByteArray): Boolean {
        if (prefix.size > MAX_BLOCKS * BLOCK_BYTES) return false
        for (pos in prefix.indices) {
            val b = pos / BLOCK_BYTES
            val idx = pos % BLOCK_BYTES
            if ((entry.masks[b] and (1 shl idx)) == 0) return false
            if (entry.blocks[b]!![idx] != prefix[pos]) return false
        }
        return true
    }

    private fun ownsEntry(
        entry: Entry,
        generation: Long?,
        expectedPrefix: ByteArray?
    ): Boolean {
        if (generation != null && entry.generation != generation) return false
        if (expectedPrefix != null && !hasPrefix(entry, expectedPrefix)) return false
        return true
    }

    private fun completed(dsmId: Int, entry: Entry, krootPaddingSkip: Boolean): Completed? {
        if (entry.masks[0] and 1 == 0) return null
        val isPkr = dsmId >= 12
        val n = blockCount(dsmId, entry) ?: return null
        val totalBytes = n * BLOCK_BYTES
        val sigEnd = if (!isPkr && krootPaddingSkip && entry.masks[0] == FULL_BLOCK) {
            DsmKroot.signatureEndByte(entry.blocks[0]!!) ?: totalBytes
        } else {
            totalBytes
        }
        for (pos in 0 until sigEnd) {
            if ((entry.masks[pos / BLOCK_BYTES] and (1 shl (pos % BLOCK_BYTES))) == 0) return null
        }
        val verified = entry.verifiedSigned
        if (verified != null && verified.size <= sigEnd && hasPrefix(entry, verified)) {
            return null
        }
        val data = ByteArray(totalBytes)
        for (b in 0 until n) {
            val mask = entry.masks[b]
            if (mask == 0) continue
            val block = entry.blocks[b]!!
            if (mask == FULL_BLOCK) {
                System.arraycopy(block, 0, data, b * BLOCK_BYTES, BLOCK_BYTES)
            } else {
                for (i in 0 until BLOCK_BYTES) {
                    if ((mask and (1 shl i)) != 0) {
                        data[b * BLOCK_BYTES + i] = block[i]
                    }
                }
            }
        }
        val receivedPaddingMask: Int
        val hasMissingPadding: Boolean
        if (!isPkr && sigEnd < totalBytes) {
            val paddingLen = totalBytes - sigEnd
            var padMask = 0
            for (i in 0 until paddingLen) {
                val pos = sigEnd + i
                if ((entry.masks[pos / BLOCK_BYTES] and (1 shl (pos % BLOCK_BYTES))) != 0) {
                    padMask = padMask or (1 shl i)
                }
            }
            val fullPadMask = (1 shl paddingLen) - 1
            receivedPaddingMask = padMask
            hasMissingPadding = padMask != fullPadMask
        } else {
            receivedPaddingMask = -1
            hasMissingPadding = false
        }
        if (entry.lastProcessed?.contentEquals(data) == true &&
            entry.lastProcessedPaddingMask == receivedPaddingMask
        ) {
            return null
        }
        entry.lastProcessed = data
        entry.lastProcessedPaddingMask = receivedPaddingMask
        return Completed(
            id = dsmId,
            isPkr = isPkr,
            data = data,
            receivedPaddingMask = receivedPaddingMask,
            hasMissingPadding = hasMissingPadding,
            generation = entry.generation
        )
    }

    /**
     * Records the verified signed prefix so arriving trailing padding does not re-trigger, and
     * clears inferred flags on the cryptographically verified bytes. When [expectedPadding] is
     * provided (DSM-KROOT canonical padding), trailing padding bytes arriving later are checked
     * against it in [write]. Does nothing if the entry was replaced (different [generation]) or
     * its assembled bytes no longer match [signedBytes].
     */
    fun markVerified(
        dsmId: Int,
        signedBytes: ByteArray,
        generation: Long? = null,
        expectedPadding: ByteArray? = null
    ): Boolean {
        val entry = entries[dsmId] ?: return false
        if (!ownsEntry(entry, generation, signedBytes)) return false
        entry.verifiedSigned = signedBytes.copyOf()
        entry.verifiedPadding = expectedPadding?.copyOf()
        for (pos in signedBytes.indices) {
            val b = pos / BLOCK_BYTES
            val bit = 1 shl (pos % BLOCK_BYTES)
            entry.inferredMasks[b] = entry.inferredMasks[b] and bit.inv()
        }
        return true
    }

    /**
     * Removes all bytes filed under an inferred DSM header, returning how many bytes were dropped.
     * When [generation] or [expectedPrefix] is supplied, skips eviction if the entry no longer
     * belongs to that snapshot.
     */
    fun dropInferred(
        dsmId: Int,
        generation: Long? = null,
        expectedPrefix: ByteArray? = null
    ): Int {
        val entry = entries[dsmId] ?: return 0
        if (!ownsEntry(entry, generation, expectedPrefix)) return 0
        var evicted = 0
        for (b in 0 until MAX_BLOCKS) {
            val toDrop = entry.masks[b] and entry.inferredMasks[b]
            if (toDrop != 0) {
                evicted += Integer.bitCount(toDrop)
                entry.masks[b] = entry.masks[b] and toDrop.inv()
            }
            entry.inferredMasks[b] = 0
        }
        if (evicted > 0) {
            if (entry.masks.all { it == 0 }) {
                entries.remove(dsmId)
                return evicted
            }
            entry.lastProcessed = null
            entry.lastProcessedPaddingMask = 0
            entry.verifiedSigned = null
            entry.verifiedPadding = null
        }
        return evicted
    }

    /** Known total block count of [dsmId] from block 0, or null if not yet known */
    fun knownBlockCount(dsmId: Int): Int? = entries[dsmId]?.let { blockCount(dsmId, it) }

    /** Fraction of the blocks of [dsmId] received, for display; null if unknown */
    fun progress(dsmId: Int): Pair<Int, Int>? {
        val entry = entries[dsmId] ?: return null
        val full = entry.masks.count { it == FULL_BLOCK }
        return full to (blockCount(dsmId, entry) ?: 0)
    }

    /**
     * Number of blocks of the DSM from the NB field in block 0, or null if block 0's first byte
     * wasn't received yet or NB is a reserved value (DSM-KROOT: 1-8, DSM-PKR: 7-10, plus 6)
     */
    private fun blockCount(dsmId: Int, entry: Entry): Int? {
        if (entry.masks[0] and 1 == 0) return null
        val nb = (entry.blocks[0]!![0].toInt() ushr 4) and 0xF
        val valid = if (dsmId >= 12) nb in 7..10 else nb in 1..8
        return if (valid) nb + 6 else null
    }

    /**
     * How much of each block of DSM [dsmId] was received (0 to 1), by block position, and whether
     * the number of blocks is known (from block 0); until then [assumedBlocks] are assumed. Null
     * if nothing of it was received.
     */
    fun blockFill(dsmId: Int, assumedBlocks: Int): Pair<List<Float>, Boolean>? {
        val entry = entries[dsmId] ?: return null
        val total = progress(dsmId)?.second?.takeIf { it > 0 }
        val received = (0 until MAX_BLOCKS).filter { entry.masks[it] != 0 }
        val count = total ?: maxOf(assumedBlocks, (received.maxOrNull() ?: -1) + 1)
        val fill = (0 until count).map { Integer.bitCount(entry.masks[it]) / BLOCK_BYTES.toFloat() }
        return fill to (total != null)
    }

    fun clear() = entries.clear()

    /**
     * Called when the assembled DSM [dsmId] failed verification: drops the bytes restored from an
     * earlier session that haven't been received again, since they may be outdated. Bytes
     * received in this session are kept; wrong ones get overwritten as pages keep coming.
     * When [generation] or [expectedPrefix] is supplied, does nothing if the entry no longer
     * belongs to that snapshot.
     */
    fun dropRestored(
        dsmId: Int,
        generation: Long? = null,
        expectedPrefix: ByteArray? = null
    ) {
        val entry = entries[dsmId] ?: return
        if (!ownsEntry(entry, generation, expectedPrefix)) return
        for (b in 0 until MAX_BLOCKS) {
            entry.masks[b] = entry.masks[b] and entry.restoredMasks[b].inv()
            entry.restoredMasks[b] = 0
        }
        if (entry.masks.all { it == 0 }) {
            entries.remove(dsmId)
            return
        }
        entry.lastProcessed = null
        entry.lastProcessedPaddingMask = 0
        entry.verifiedSigned = null
        entry.verifiedPadding = null
    }

    /**
     * Collected bytes as text, to continue collecting in a later session. Format: entries
     * separated by ';', each "dsmId[@wn.tow]:blockId=maskHex/bytesHex,..." where the optional
     * `@wn.tow` records [Entry.firstSeenSubframe] so 1 h (KROOT) / 13 h (PKR) expiry persists
     * across restarts. Excludes unverified inferred bytes so they are not persisted across
     * sessions.
     */
    fun export(): String = entries.entries.sortedBy { it.key }.mapNotNull { (id, e) ->
        val blocks = (0 until MAX_BLOCKS).mapNotNull { b ->
            val exportMask = e.masks[b] and e.inferredMasks[b].inv()
            if (exportMask == 0) {
                null
            } else {
                val bytes = e.blocks[b]!!.copyOf()
                for (i in 0 until BLOCK_BYTES) {
                    if ((exportMask and (1 shl i)) == 0) bytes[i] = 0
                }
                "$b=${Integer.toHexString(exportMask)}/${Bits.toHex(bytes)}"
            }
        }.joinToString(",")
        if (blocks.isEmpty()) {
            null
        } else {
            val header = e.firstSeenSubframe?.let { "$id@${it.wn}.${it.tow}" } ?: "$id"
            "$header:$blocks"
        }
    }.joinToString(";")

    /** Restores bytes saved with [export]; invalid text is ignored */
    fun import(text: String) {
        try {
            for (part in text.split(';')) {
                if (part.isBlank()) continue
                val header = part.substringBefore(':')
                val id = header.substringBefore('@').toInt()
                if (id !in 0 until MAX_BLOCKS) continue
                val entry = Entry(nextGeneration++)
                if ('@' in header) {
                    val gstParts = header.substringAfter('@').split('.')
                    require(gstParts.size == 2)
                    val wn = gstParts[0].toInt()
                    val tow = gstParts[1].toInt()
                    require(wn >= 0 && tow in 0 until Gst.SECS_IN_WEEK)
                    entry.firstSeenSubframe = Gst(wn, tow)
                }
                var importedAny = false
                for (block in part.substringAfter(':').split(',')) {
                    if (block.isBlank()) continue
                    val blockId = block.substringBefore('=').toInt()
                    val mask = block.substringAfter('=').substringBefore('/').toInt(16)
                    val bytes = Bits.fromHex(block.substringAfter('/'))
                    if (blockId !in 0 until MAX_BLOCKS || bytes.size != BLOCK_BYTES) continue
                    entry.blocks[blockId] = bytes
                    entry.masks[blockId] = mask and FULL_BLOCK
                    entry.restoredMasks[blockId] = mask and FULL_BLOCK
                    importedAny = true
                }
                if (importedAny) entries[id] = entry
            }
        } catch (e: Exception) {
            entries.clear()
        }
    }

    companion object {
        const val MAX_BLOCKS = 16
        const val BLOCK_BYTES = 13
        private const val FULL_BLOCK = (1 shl BLOCK_BYTES) - 1
        const val KROOT_EXPIRY_SECONDS = 3600L
        const val PKR_EXPIRY_SECONDS = 13 * 3600L
        const val MIN_KROOT_BLOCKS = 7
        const val MIN_PKR_BLOCKS = 13

        /** Block a satellite sends after [blockId], or null if it cannot be determined */
        fun blockAfter(blockId: Int, numBlocks: Int?, isPkr: Boolean): Int? {
            if (numBlocks == null) {
                val minBlocks = if (isPkr) MIN_PKR_BLOCKS else MIN_KROOT_BLOCKS
                return if (blockId in 0 until minBlocks - 1) blockId + 1 else null
            }
            if (blockId !in 0 until numBlocks) return null
            return if (blockId == numBlocks - 1) 0 else blockId + 1
        }

        /** Block a satellite sent before [blockId], or null if it cannot be determined */
        fun blockBefore(blockId: Int, numBlocks: Int?): Int? {
            if (numBlocks != null && blockId !in 0 until numBlocks) return null
            if (blockId > 0) return blockId - 1
            if (blockId == 0) return numBlocks?.let { it - 1 }
            return null
        }
    }
}

/** Navigation data authenticated by one of the ADKDs, assembled for a given subframe */
internal class NavData(val bits: ByteArray, val lengthBits: Int, val maxAge: Int)

/**
 * Stores the I/NAV words received from each satellite, by subframe, so that the navigation data
 * authenticated by a tag (data as of the subframe before the tag) can be rebuilt later.
 */
internal class NavDataStore(private val depthSubframes: Int = 30) {

    private class Entry(val subframe: Gst, val word: ByteArray, val direct: Boolean = true)

    // svn -> word type -> receptions, oldest first
    private val words = HashMap<Int, HashMap<Int, ArrayDeque<Entry>>>()
    // svn -> (subframe, IODnav) of the latest directly received CED word (WT 1..4)
    private val lastDirectCedIod = HashMap<Int, Pair<Gst, Int>>()

    fun feed(svn: Int, gstSubframe: Gst, word: ByteArray, direct: Boolean = true): Boolean {
        val type = Bits.readInt(word, 0, 6)
        if (type !in STORED_TYPES) return false
        val byType = words.getOrPut(svn) { HashMap() }
        val list = byType.getOrPut(type) { ArrayDeque() }
        val last = list.lastOrNull()
        if (last != null) {
            if (!direct && gstSubframe < last.subframe) return false
            if (last.subframe == gstSubframe) {
                if (!direct && last.direct) return false
                list.removeLast()
            }
        }
        list.addLast(Entry(gstSubframe, word.copyOf(), direct))
        if (direct && type in 1..4) {
            val directIod = Bits.readInt(word, 6, 10)
            val prev = lastDirectCedIod[svn]
            if (prev == null || gstSubframe >= prev.first) {
                lastDirectCedIod[svn] = gstSubframe to directIod
            }
            // Evict same-subframe RS-recovered CED words from a different IOD so an earlier
            // parity-only recovery in this subframe cannot mix with or displace direct receptions.
            for (otherType in 1..4) {
                if (otherType == type) continue
                val otherList = byType[otherType] ?: continue
                val otherLast = otherList.lastOrNull() ?: continue
                if (otherLast.subframe == gstSubframe && !otherLast.direct &&
                    Bits.readInt(otherLast.word, 6, 10) != directIod
                ) {
                    otherList.removeLast()
                }
            }
        }
        val oldest = gstSubframe.addSubframes(-depthSubframes)
        while (list.isNotEmpty() && list.first().subframe < oldest) list.removeFirst()
        return true
    }

    /**
     * Returns the 10-bit IODnav of the latest directly received CED word (WT 1..4) in [subframe],
     * or null if no direct CED word has been stored for [svn] in [subframe].
     */
    fun directCedIod(svn: Int, subframe: Gst): Int? {
        lastDirectCedIod[svn]?.takeIf { it.first == subframe }?.let { return it.second }
        val byType = words[svn] ?: return null
        for (type in 1..4) {
            val entry = byType[type]?.lastOrNull { it.subframe == subframe && it.direct }
            if (entry != null) return Bits.readInt(entry.word, 6, 10)
        }
        return null
    }

    private fun latest(svn: Int, type: Int, subframe: Gst): Entry? =
        words[svn]?.get(type)?.lastOrNull { it.subframe <= subframe }

    private fun assemble(
        svn: Int,
        subframe: Gst,
        parts: List<Part>,
        lengthBits: Int
    ): NavData? {
        val out = ByteArray((lengthBits + 7) / 8)
        var maxAge = 0
        for (p in parts) {
            val e = latest(svn, p.type, subframe) ?: return null
            Bits.copy(e.word, p.from, out, p.to, p.length)
            maxAge = maxOf(maxAge, subframe.subframesSince(e.subframe))
        }
        return NavData(out, lengthBits, maxAge)
    }

    private class Part(val type: Int, val from: Int, val to: Int, val length: Int)

    /** ADKD 0 / 12: ephemeris, clock and status from word types 1 to 5 (549 bits) */
    fun cedAndStatus(svn: Int, subframe: Gst): NavData? =
        assemble(svn, subframe, CED_PARTS, CED_BITS)

    /** ADKD 4: timing parameters from word types 6 and 10 (141 bits) */
    fun timing(svn: Int, subframe: Gst): NavData? =
        assemble(svn, subframe, TIMING_PARTS, TIMING_BITS)

    fun clear() {
        words.clear()
        lastDirectCedIod.clear()
    }

    companion object {
        const val CED_BITS = 549
        const val TIMING_BITS = 141
        private val STORED_TYPES = setOf(1, 2, 3, 4, 5, 6, 10)
        private val CED_PARTS = listOf(
            Part(1, 6, 0, 120),
            Part(2, 6, 120, 120),
            Part(3, 6, 240, 122),
            Part(4, 6, 362, 120),
            Part(5, 6, 482, 67)
        )
        private val TIMING_PARTS = listOf(
            Part(6, 6, 0, 99),
            Part(10, 86, 99, 42)
        )
    }
}
