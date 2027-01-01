/*
 * Copyright (C) 2026 Sean J. Barbeau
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

import android.os.Build
import com.android.gpstest.library.model.GnssType
import com.android.gpstest.library.model.SatelliteStatus
import com.android.gpstest.library.util.CarrierFreqUtils.CF_UNKNOWN
import com.android.gpstest.library.util.SatelliteUtil.toSatelliteGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests verifying Japanese QZSS carrier frequencies and RINEX v4.01 Table 14 signal code types
 * (`L1`, `L1C`, `L1S`, `L1Sb`, `L2`, `L5`, `L5S`, `L6`) across Android API levels.
 */
class QzssRinexSignalTest {

    @Test
    fun qzss157542MhzDisambiguatesL1AndL1cAndL1sAndL1Sb() {
        assertEquals("L1", CarrierFreqUtils.getQzssCf(1575.42, "C")) // L1 C/A
        assertEquals("L1", CarrierFreqUtils.getQzssCf(1575.42, "E")) // L1 C/B
        assertEquals("L1", CarrierFreqUtils.getQzssCf(1575.42, null))
        assertEquals("L1", CarrierFreqUtils.getQzssCf(1575.42, "UNKNOWN"))

        for (code in listOf("S", "L", "X")) {
            assertEquals("L1C", CarrierFreqUtils.getQzssCf(1575.42, code))
        }
        assertEquals("L1S", CarrierFreqUtils.getQzssCf(1575.42, "Z")) // L1S / L1-SAIF
        assertEquals("L1Sb", CarrierFreqUtils.getQzssCf(1575.42, "B")) // L1Sb

        assertTrue(CarrierFreqUtils.isPrimaryCarrier("L1S"))
        assertTrue(CarrierFreqUtils.isPrimaryCarrier("L1Sb"))

        // QZS-3 GEO broadcasting L1 C/A, L1C, L1S, and L1Sb at 1575.42 MHz simultaneously
        val qzsL1Ca = qzssStatus(svid = 199, cfHz = 1575420000.0, codeType = "C")
        val qzsL1c = qzssStatus(svid = 199, cfHz = 1575420000.0, codeType = "L")
        val qzsL1s = qzssStatus(svid = 199, cfHz = 1575420000.0, codeType = "Z")
        val qzsL1Sb = qzssStatus(svid = 199, cfHz = 1575420000.0, codeType = "B")

        // Pre-API-37: all map to "L1"
        assertEquals("L1", CarrierFreqUtils.getCarrierFrequencyLabel(qzsL1s, Build.VERSION_CODES.BAKLAVA))
        assertEquals("L1", CarrierFreqUtils.getCarrierFrequencyLabel(qzsL1Sb, Build.VERSION_CODES.BAKLAVA))

        // API 37+: all four coexist cleanly without duplicate collisions, and
        // isNonPrimaryCarrierFreqInView stays false because all four are 1575.42 MHz primary signals
        val api37Group =
            listOf(qzsL1Ca, qzsL1c, qzsL1s, qzsL1Sb).toSatelliteGroup(Build.VERSION_CODES.CINNAMON_BUN)
        assertEquals(
            setOf("L1", "L1C", "L1S", "L1Sb"),
            api37Group.satellites["199 QZSS"]?.status?.keys,
        )
        assertTrue(api37Group.satelliteMetadata.duplicateCarrierStatuses.isEmpty())
        assertFalse(api37Group.satelliteMetadata.isNonPrimaryCarrierFreqInView)
    }

    @Test
    fun qzss117645MhzDisambiguatesBlockIiL5sFromL5() {
        // Block I+II L5: I, Q, X (and absent/UNKNOWN); Block II L5S: D, P, Z
        for (code in listOf(null, "", "UNKNOWN", "I", "Q", "X")) {
            assertEquals("L5", CarrierFreqUtils.getQzssCf(1176.45, code))
        }
        for (code in listOf("D", "P", "Z")) {
            assertEquals("L5S", CarrierFreqUtils.getQzssCf(1176.45, code))
        }
        assertEquals("L5", CarrierFreqUtils.getQzssCf(1176.45))
        assertFalse(CarrierFreqUtils.isPrimaryCarrier("L5"))
        assertFalse(CarrierFreqUtils.isPrimaryCarrier("L5S"))

        val qzsL5 = qzssStatus(svid = 194, cfHz = 1176450000.0, codeType = "X")
        val qzsL5s = qzssStatus(svid = 194, cfHz = 1176450000.0, codeType = "Z")

        assertEquals("L5", CarrierFreqUtils.getCarrierFrequencyLabel(qzsL5s, Build.VERSION_CODES.BAKLAVA))
        assertEquals("L5S", CarrierFreqUtils.getCarrierFrequencyLabel(qzsL5s, Build.VERSION_CODES.CINNAMON_BUN))

        val api37Group = listOf(qzsL5, qzsL5s).toSatelliteGroup(Build.VERSION_CODES.CINNAMON_BUN)
        assertEquals(setOf("L5", "L5S"), api37Group.satellites["194 QZSS"]?.status?.keys)
        assertTrue(api37Group.satelliteMetadata.duplicateCarrierStatuses.isEmpty())
        assertTrue(api37Group.satelliteMetadata.isNonPrimaryCarrierFreqInView)
    }

    @Test
    fun qzssL2AndL6BandsRemainConsistentAcrossRinex401Codes() {
        for (code in listOf(null, "S", "L", "X")) {
            assertEquals("L2", CarrierFreqUtils.getQzssCf(1227.6, code))
        }
        for (code in listOf(null, "S", "L", "X", "E", "Z")) {
            assertEquals("L6", CarrierFreqUtils.getQzssCf(1278.75, code))
            assertEquals(CF_UNKNOWN, CarrierFreqUtils.getQzssCf(999.0, code))
        }
    }

    private fun qzssStatus(svid: Int, cfHz: Double, codeType: String?): SatelliteStatus {
        return SatelliteStatus(
            svid = svid,
            gnssType = GnssType.QZSS,
            cn0DbHz = 33f,
            hasAlmanac = true,
            hasEphemeris = true,
            usedInFix = true,
            elevationDegrees = 62f,
            azimuthDegrees = 170f,
            hasCarrierFrequency = true,
            carrierFrequencyHz = cfHz,
            hasCodeType = codeType != null,
            codeType = codeType,
        )
    }
}
