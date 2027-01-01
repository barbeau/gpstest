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
package com.android.gpstest.library.capabilities

import android.location.GnssNavigationMessage
import android.location.GnssStatus
import com.android.gpstest.library.model.GnssType
import com.android.gpstest.library.model.SatelliteStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Signal labels of the GNSS capabilities screen */
class SeenCapabilitiesTest {

    @Test
    fun signalKeysRoundTrip() {
        val key = SeenCapabilities.signalKey(GnssType.GALILEO, "E5a")
        assertEquals("GALILEO:E5a", key)
        assertEquals(GnssType.GALILEO to "E5a", SeenCapabilities.parseSignalKey(key))
        assertNull(SeenCapabilities.parseSignalKey("nonsense"))
        assertNull(SeenCapabilities.parseSignalKey("PLUTO:L1"))
    }

    /** A tracked signal of [type] and [svid] at [mhz] */
    private fun sat(type: GnssType, svid: Int, mhz: Double) =
        SatelliteStatus(svid, type, 30f, false, false, false, 45f, 180f).apply {
            hasCarrierFrequency = true
            carrierFrequencyHz = mhz * 1e6
        }

    @Test
    fun hardwareNameIsReadable() {
        // Qualcomm: parts separated by semicolons, one at the end (Samsung S25 Ultra)
        assertEquals(
            "qcom, MPSS.DE.7.0-02170.5-PAKALA_GEN_PACK-1",
            SeenCapabilities.hardwareName("qcom;MPSS.DE.7.0-02170.5-PAKALA_GEN_PACK-1;")
        )
        // Broadcom (Pixel 8 Pro): unchanged
        assertEquals(
            "Broadcom, BCM4776, GLL ver. 154.20.24 680200",
            SeenCapabilities.hardwareName("Broadcom, BCM4776, GLL ver. 154.20.24 680200")
        )
        assertNull(SeenCapabilities.hardwareName(null))
        assertNull(SeenCapabilities.hardwareName(" ; "))
    }

    @Test
    fun seenBandsMatchTheDeclaredOnes() {
        assertEquals("L1", SeenCapabilities.seenBand(sat(GnssType.NAVSTAR, 5, 1575.42)))
        // SBAS by frequency, as declared: the BeiDou SBAS GEO (SVID 130) at 1575.42 MHz is L1, not B1C
        assertEquals("L1", SeenCapabilities.seenBand(sat(GnssType.SBAS, 130, 1575.42)))
        // A GEO CarrierFreqUtils doesn't list still gets its band
        assertEquals("L5", SeenCapabilities.seenBand(sat(GnssType.SBAS, 199, 1176.45)))
        // No carrier frequency: no band
        assertNull(SeenCapabilities.seenBand(sat(GnssType.NAVSTAR, 5, 1575.42).apply { hasCarrierFrequency = false }))
    }

    @Test
    fun declaredSignalsGetTheUsualBandNames() {
        assertEquals(
            GnssType.NAVSTAR to "L1",
            SeenCapabilities.declaredSignal(GnssStatus.CONSTELLATION_GPS, 1575.42e6)
        )
        assertEquals(
            GnssType.GALILEO to "E5a",
            SeenCapabilities.declaredSignal(GnssStatus.CONSTELLATION_GALILEO, 1176.45e6)
        )
        assertEquals(
            GnssType.SBAS to "L1",
            SeenCapabilities.declaredSignal(GnssStatus.CONSTELLATION_SBAS, 1575.42e6)
        )
        // A frequency the system doesn't use
        assertNull(SeenCapabilities.declaredSignal(GnssStatus.CONSTELLATION_GPS, 1000e6))
        // Unknown constellation
        assertNull(SeenCapabilities.declaredSignal(GnssStatus.CONSTELLATION_UNKNOWN, 1575.42e6))
    }

    @Test
    fun navicDisambiguatedL1SignalsResolveInSeenAndDeclaredCapabilities() {
        // Misreported 1176.45 MHz NavIC L1 Data ("D") / Pilot ("P") resolve to L1, while L5 SPS ("A")
        // and L5 RS B+C ("X") at 1176.45 MHz remain L5 per RINEX v4.01 Table 16
        val navicL1Data = sat(GnssType.IRNSS, 10, 1176.45).apply {
            hasCodeType = true
            codeType = "D"
        }
        val navicL1Pilot = sat(GnssType.IRNSS, 10, 1176.45).apply {
            hasCodeType = true
            codeType = "P"
        }
        val navicL5Sps = sat(GnssType.IRNSS, 10, 1176.45).apply {
            hasCodeType = true
            codeType = "A"
        }
        val navicL5RsBc = sat(GnssType.IRNSS, 10, 1176.45).apply {
            hasCodeType = true
            codeType = "X"
        }
        assertEquals("L1", SeenCapabilities.seenBand(navicL1Data))
        assertEquals("L1", SeenCapabilities.seenBand(navicL1Pilot))
        assertEquals("L5", SeenCapabilities.seenBand(navicL5Sps))
        assertEquals("L5", SeenCapabilities.seenBand(navicL5RsBc))

        assertEquals(
            GnssType.IRNSS to "L1",
            SeenCapabilities.declaredSignal(GnssStatus.CONSTELLATION_IRNSS, 1176.45e6, "D")
        )
        assertEquals(
            GnssType.IRNSS to "L1",
            SeenCapabilities.declaredSignal(GnssStatus.CONSTELLATION_IRNSS, 1176.45e6, "P")
        )
        assertEquals(
            GnssType.IRNSS to "L5",
            SeenCapabilities.declaredSignal(GnssStatus.CONSTELLATION_IRNSS, 1176.45e6, "X")
        )
    }

    @Test
    fun navigationMessageNames() {
        assertEquals("Galileo I/NAV", SeenCapabilities.navTypeName(GnssNavigationMessage.TYPE_GAL_I))
        assertEquals("IRNSS L5", SeenCapabilities.navTypeName(GnssNavigationMessage.TYPE_IRN_L5))
        assertEquals("IRNSS L1", SeenCapabilities.navTypeName(GnssNavigationMessage.TYPE_IRN_L1))
        assertEquals("0x7F01", SeenCapabilities.navTypeName(0x7F01))
    }

    @Test
    fun navigationMessagesByBand() {
        assertEquals(
            listOf(GnssNavigationMessage.TYPE_GPS_L1CA, GnssNavigationMessage.TYPE_GPS_CNAV2),
            SeenCapabilities.navTypesForBand(GnssType.NAVSTAR, "L1")
        )
        assertEquals(
            listOf(GnssNavigationMessage.TYPE_GAL_F),
            SeenCapabilities.navTypesForBand(GnssType.GALILEO, "E5a")
        )
        assertEquals(
            listOf(GnssNavigationMessage.TYPE_BDS_D1, GnssNavigationMessage.TYPE_BDS_D2),
            SeenCapabilities.navTypesForBand(GnssType.BEIDOU, "B1I")
        )
        assertEquals(
            listOf(GnssNavigationMessage.TYPE_IRN_L5CA, GnssNavigationMessage.TYPE_IRN_L5),
            SeenCapabilities.navTypesForBand(GnssType.IRNSS, "L5")
        )
        assertEquals(
            listOf(GnssNavigationMessage.TYPE_IRN_L1),
            SeenCapabilities.navTypesForBand(GnssType.IRNSS, "L1")
        )
        // No Android type for it
        assertEquals(emptyList<Int>(), SeenCapabilities.navTypesForBand(GnssType.GALILEO, "E6"))
    }
}
