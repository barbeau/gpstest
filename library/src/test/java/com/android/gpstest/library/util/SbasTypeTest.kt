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
package com.android.gpstest.library.util

import com.android.gpstest.library.model.SbasType
import com.android.gpstest.library.util.SatelliteUtil.toSbasType
import org.junit.Assert.assertEquals
import org.junit.Test

/** The SBAS PRNs (gps.gov L1 C/A PRN Code Assignments, January 2026) */
class SbasTypeTest {

    private val prns = mapOf(
        SbasType.EGNOS to setOf(121, 123, 136, 150),
        SbasType.WAAS to setOf(131, 133, 135, 138),
        SbasType.GAGAN to setOf(127, 128, 132),
        SbasType.MSAS to setOf(129, 137, 139),
        SbasType.SDCM to setOf(125, 140, 141),
        SbasType.SNAS to setOf(130, 143, 144),
        SbasType.SOUTHPAN to setOf(122, 124),
        SbasType.KASS to setOf(134, 142),
        SbasType.PAK_SBAS to setOf(145),
        SbasType.ANGA to setOf(120, 147),
        SbasType.A_SBAS to setOf(148),
        SbasType.UK_SBAS to setOf(158)
    )

    @Test
    fun toSbasType_everyPrn() {
        // All other PRNs of the SBAS range are reserved or unallocated
        for (prn in 119..159) {
            val expected = prns.entries.firstOrNull { prn in it.value }?.key ?: SbasType.UNKNOWN
            assertEquals("PRN $prn", expected, prn.toSbasType())
        }
    }

    /** A satellite with a known system must not end up with an unknown band */
    @Test
    fun getSbasCf_everyAssignedPrn() {
        for ((system, list) in prns) for (prn in list) {
            val bands = if (system == SbasType.SNAS) listOf("B1C", "B2a") else listOf("L1", "L5")
            assertEquals("PRN $prn", bands[0], CarrierFreqUtils.getSbasCf(prn, 1575.42))
            assertEquals("PRN $prn", bands[1], CarrierFreqUtils.getSbasCf(prn, 1176.45))
        }
    }
}
