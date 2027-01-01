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

/** Verified tag bits for one version of a satellite's data, and who sent the tags */
internal class AuthRecord(val data: ByteArray, var bits: Int, var lastGst: Gst) {
    val by = sortedSetOf<Int>()
}

/**
 * What's verified of a satellite's data, for each of its last versions. When a satellite
 * changes to new data, tags for the previous version still arrive for a while (Slow MAC tags
 * for more than 5 minutes). They mustn't undo what's verified of the new version.
 */
internal class AuthRecords {
    // The one verified last at the end
    private val records = ArrayList<AuthRecord>()

    val latest: AuthRecord? get() = records.lastOrNull()

    fun of(data: ByteArray): AuthRecord? = records.firstOrNull { it.data.contentEquals(data) }

    /**
     * The record to show for a satellite that sends [current] (null if it isn't complete): that of
     * this version, even if the last tag was for an earlier one. Without a tag for it yet, the one
     * verified last.
     */
    fun toShow(current: ByteArray?): AuthRecord? = current?.let { of(it) } ?: latest

    fun add(data: ByteArray, bits: Int, gst: Gst, by: Int) {
        val record = of(data)?.also {
            records.remove(it)
            it.bits += bits
            if (gst > it.lastGst) it.lastGst = gst
        } ?: AuthRecord(data, bits, gst)
        record.by += by
        records += record
        if (records.size > MAX_VERSIONS) records.removeAt(0)
    }

    fun clear() = records.clear()

    private companion object {
        const val MAX_VERSIONS = 3
    }
}
