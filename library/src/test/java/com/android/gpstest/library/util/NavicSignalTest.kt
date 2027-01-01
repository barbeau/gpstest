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

import android.location.GnssStatus
import android.os.Build
import com.android.gpstest.library.model.GnssType
import com.android.gpstest.library.model.SatelliteStatus
import com.android.gpstest.library.util.CarrierFreqUtils.CF_UNKNOWN
import com.android.gpstest.library.util.FormatUtils.toLog
import com.android.gpstest.library.util.SatelliteUtil.toSatelliteGroup
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for NavIC (IRNSS) L1/L5/S signal detection per ISRO NavIC L1 SPS ICD v1.0, ISRO IRNSS
 * SPS ICD v1.1, and RINEX v4.01 Table 16: MediaTek HAL L5/L1 codeType disambiguation (#889), new
 * NVS-series satellite SVIDs (including NVS-01..NVS-03 and extended L1 PRNs 1..64), effective
 * carrier frequency sorting, duplicate-CF satellite counting, and diagnostic formatting.
 */
class NavicSignalTest {

    @Test
    fun irnssStandardFrequenciesAndExpandedIcdPrnsTrackWithoutHardcodedSvidLimit() {
        // Verify 1st-gen IRNSS (1..9), 2nd-gen NVS (10 = NVS-01, 11 = NVS-02, 12 = NVS-03..14),
        // and expanded ISRO NavIC L1 SPS ICD v1.0 PRNs (15..64) all resolve L1, L5, and S cleanly.
        val svids = listOf(1, 9, 10, 11, 12, 14, 15, 32, 63, 64)
        for (svid in svids) {
            val l1 = irnssStatus(svid = svid, cfHz = 1575420000.0, codeType = "X")
            val l5 = irnssStatus(svid = svid, cfHz = 1176450000.0, codeType = "A")
            val sBand = irnssStatus(svid = svid, cfHz = 2492028000.0, codeType = "A")

            for (sdkInt in listOf(
                Build.VERSION_CODES.O,
                Build.VERSION_CODES.BAKLAVA,
                Build.VERSION_CODES.CINNAMON_BUN,
            )) {
                assertEquals("L1", CarrierFreqUtils.getCarrierFrequencyLabel(l1, sdkInt))
                assertEquals("L5", CarrierFreqUtils.getCarrierFrequencyLabel(l5, sdkInt))
                assertEquals("S", CarrierFreqUtils.getCarrierFrequencyLabel(sBand, sdkInt))
            }

            val group = listOf(l1, l5, sBand).toSatelliteGroup(Build.VERSION_CODES.CINNAMON_BUN)
            assertEquals(1, group.satellites.size)
            assertEquals(setOf("L1", "L5", "S"), group.satellites["$svid IRNSS"]?.status?.keys)
            assertTrue(group.satelliteMetadata.duplicateCarrierStatuses.isEmpty())
            assertTrue(group.satelliteMetadata.isDualFrequencyPerSatInView)
            assertTrue(group.satelliteMetadata.isNonPrimaryCarrierFreqInView)
        }
    }

    @Test
    fun irnssRinex401Table16L1OnlyCodeTypesDisambiguateHalMisreported1176MhzOnApi37Plus() {
        // MediaTek MT6686 HAL (#889) reports 1176.45 MHz for both L5 and L1 channels of NavIC ID 10.
        // Per RINEX v4.01 Table 16 & ISRO NavIC L1 SPS ICD v1.0, code types "D" (L1 Data) and "P"
        // (L1 Pilot) exist exclusively on NavIC L1 (1575.42 MHz).
        val floatConverted1176Mhz = MathUtils.toMhz(1176450000f.toDouble())
        for (l1Code in listOf("D", "P")) {
            assertEquals("L1", CarrierFreqUtils.getIrnssCf(1176.45, l1Code))
            assertEquals("L1", CarrierFreqUtils.getIrnssCf(floatConverted1176Mhz, l1Code))
            // Out-of-band and S-band frequencies are not falsely mapped to L1
            assertEquals("S", CarrierFreqUtils.getIrnssCf(2492.028, l1Code))
            assertEquals(CF_UNKNOWN, CarrierFreqUtils.getIrnssCf(999.0, l1Code))

            val id10L5 = irnssStatus(svid = 10, cfHz = 1176450000.0, codeType = "A")
            val id10MisreportedL1 = irnssStatus(svid = 10, cfHz = 1176450000.0, codeType = l1Code)

            // API 37+: disambiguates L1 from L5 without mutating raw carrierFrequencyHz or CSV log
            assertEquals(
                "L5",
                CarrierFreqUtils.getCarrierFrequencyLabel(id10L5, Build.VERSION_CODES.CINNAMON_BUN),
            )
            assertEquals(
                "L1",
                CarrierFreqUtils.getCarrierFrequencyLabel(
                    id10MisreportedL1,
                    Build.VERSION_CODES.CINNAMON_BUN,
                ),
            )
            assertEquals(1176450000.0, id10MisreportedL1.carrierFrequencyHz, 0.0)
            assertTrue(id10MisreportedL1.toLog(1234L, 2, 1).contains(",7,10,1176450000,"))

            // Effective carrier frequency returns nominal 1575.42 MHz on API 37+, raw Hz pre-API-37
            assertEquals(
                1575420000.0,
                CarrierFreqUtils.getEffectiveCarrierFrequencyHz(
                    id10MisreportedL1,
                    Build.VERSION_CODES.CINNAMON_BUN,
                ),
                0.0,
            )
            assertEquals(
                1176450000.0,
                CarrierFreqUtils.getEffectiveCarrierFrequencyHz(
                    id10MisreportedL1,
                    Build.VERSION_CODES.BAKLAVA,
                ),
                0.0,
            )

            val api37Group =
                listOf(id10L5, id10MisreportedL1).toSatelliteGroup(Build.VERSION_CODES.CINNAMON_BUN)
            assertEquals(1, api37Group.satellites.size)
            assertEquals(setOf("L1", "L5"), api37Group.satellites["10 IRNSS"]?.status?.keys)
            assertEquals(setOf("L1", "L5"), api37Group.satelliteMetadata.supportedGnssCfs)
            assertTrue(api37Group.satelliteMetadata.duplicateCarrierStatuses.isEmpty())
            assertTrue(api37Group.satelliteMetadata.isDualFrequencyPerSatInView)
            assertTrue(api37Group.satelliteMetadata.isDualFrequencyPerSatInUse)

            // Pre-API-37: GnssStatus has no codeType, so both remain L5 and second is duplicate
            val api36Group =
                listOf(id10L5, id10MisreportedL1).toSatelliteGroup(Build.VERSION_CODES.BAKLAVA)
            assertEquals(setOf("L5"), api36Group.satelliteMetadata.supportedGnssCfs)
            assertEquals(1, api36Group.satelliteMetadata.duplicateCarrierStatuses.size)
            assertTrue(api36Group.satelliteMetadata.duplicateCarrierStatuses.containsKey("10 IRNSS L5"))
        }

        // RINEX v4.01 Table 16 L5 codes ("A", "B", "C", standalone "X") and unknown codes stay L5
        for (nonL1OnlyCode in listOf(null, "", "UNKNOWN", "A", "B", "C", "X")) {
            assertEquals(
                "Expected L5 for standalone 1176.45 MHz with codeType=$nonL1OnlyCode",
                "L5",
                CarrierFreqUtils.getIrnssCf(1176.45, nonL1OnlyCode),
            )
        }
    }

    @Test
    fun irnssSiblingCodeTypeXAlongsideL5OnSameSvidDisambiguatesToL1InEitherOrder() {
        // Verify both (A then X) and (X then A) orderings, plus standalone "X" staying L5,
        // plus an SVID that already reports explicit 1575.42 MHz L1 keeping its 1176.45 MHz "X" as L5.
        val reader = FakeGnssStatusReader(
            listOf(
                // SVID 10: A then X -> L5, L1
                RawSignal(svid = 10, constellation = GnssStatus.CONSTELLATION_IRNSS, cfHz = 1176450000f, codeType = "A"),
                RawSignal(svid = 10, constellation = GnssStatus.CONSTELLATION_IRNSS, cfHz = 1176450000f, codeType = "X"),
                // SVID 12 (NVS-03): X then A -> L1, L5
                RawSignal(svid = 12, constellation = GnssStatus.CONSTELLATION_IRNSS, cfHz = 1176450000f, codeType = "X"),
                RawSignal(svid = 12, constellation = GnssStatus.CONSTELLATION_IRNSS, cfHz = 1176450000f, codeType = "A"),
                // SVID 2: standalone 1176.45 MHz with "X" (no sibling L5 A/B/C) -> stays L5
                RawSignal(svid = 2, constellation = GnssStatus.CONSTELLATION_IRNSS, cfHz = 1176450000f, codeType = "X"),
                // SVID 11: already has explicit 1575.42 MHz L1 ("X"), so 1176.45 MHz "X" is not promoted to L1
                RawSignal(svid = 11, constellation = GnssStatus.CONSTELLATION_IRNSS, cfHz = 1575420000f, codeType = "X"),
                RawSignal(svid = 11, constellation = GnssStatus.CONSTELLATION_IRNSS, cfHz = 1176450000f, codeType = "A"),
                RawSignal(svid = 11, constellation = GnssStatus.CONSTELLATION_IRNSS, cfHz = 1176450000f, codeType = "X"),
            )
        )

        val api37Statuses = SatelliteUtil.toSatelliteStatus(reader, Build.VERSION_CODES.CINNAMON_BUN)
        assertEquals("L5", CarrierFreqUtils.getCarrierFrequencyLabel(api37Statuses[0], Build.VERSION_CODES.CINNAMON_BUN))
        assertEquals("L1", CarrierFreqUtils.getCarrierFrequencyLabel(api37Statuses[1], Build.VERSION_CODES.CINNAMON_BUN))
        assertEquals("L1", CarrierFreqUtils.getCarrierFrequencyLabel(api37Statuses[2], Build.VERSION_CODES.CINNAMON_BUN))
        assertEquals("L5", CarrierFreqUtils.getCarrierFrequencyLabel(api37Statuses[3], Build.VERSION_CODES.CINNAMON_BUN))
        assertEquals("L5", CarrierFreqUtils.getCarrierFrequencyLabel(api37Statuses[4], Build.VERSION_CODES.CINNAMON_BUN))
        assertEquals("L1", CarrierFreqUtils.getCarrierFrequencyLabel(api37Statuses[5], Build.VERSION_CODES.CINNAMON_BUN))
        assertEquals("L5", CarrierFreqUtils.getCarrierFrequencyLabel(api37Statuses[6], Build.VERSION_CODES.CINNAMON_BUN))
        assertEquals("L5", CarrierFreqUtils.getCarrierFrequencyLabel(api37Statuses[7], Build.VERSION_CODES.CINNAMON_BUN))

        // Raw HAL values remain untouched for CSV Status logging
        assertEquals(1176450000f.toDouble(), api37Statuses[1].carrierFrequencyHz, 0.0)
        assertEquals("X", api37Statuses[1].codeType)
        assertEquals(
            1575420000.0,
            CarrierFreqUtils.getEffectiveCarrierFrequencyHz(
                api37Statuses[1],
                Build.VERSION_CODES.CINNAMON_BUN,
            ),
            0.0,
        )

        // SatelliteStatus primary constructor includes isDisambiguatedIrnssL1 in equals/hashCode/copy
        val notDisambiguatedCopy = api37Statuses[1].copy(isDisambiguatedIrnssL1 = false)
        assertNotEquals(api37Statuses[1], notDisambiguatedCopy)
        assertNotEquals(api37Statuses[1].hashCode(), notDisambiguatedCopy.hashCode())
        assertTrue(api37Statuses[1].copy().isDisambiguatedIrnssL1)
    }

    @Test
    fun effectiveCarrierFrequencyHandlesNoCfAndPreservesTrue157542MhzOffset() {
        val noCf = irnssStatus(svid = 10, cfHz = 1176450000.0, codeType = "D").apply {
            hasCarrierFrequency = false
        }
        assertEquals(0.0, CarrierFreqUtils.getEffectiveCarrierFrequencyHz(noCf, Build.VERSION_CODES.CINNAMON_BUN), 0.0)

        // Real 1575.42 MHz signal with small float/Doppler offset keeps its exact reported Hz
        val realL1WithOffset = irnssStatus(svid = 10, cfHz = 1575420032.0, codeType = "X")
        assertEquals(
            1575420032.0,
            CarrierFreqUtils.getEffectiveCarrierFrequencyHz(
                realL1WithOffset,
                Build.VERSION_CODES.CINNAMON_BUN,
            ),
            0.0,
        )
    }

    @Test
    fun duplicateCarrierFrequenciesDoNotUndercountNumSatsInViewOrNumSatsUsed() {
        val firstNotInViewNotUsed = irnssStatus(
            svid = 10,
            cfHz = 1176450000.0,
            cn0DbHz = SatelliteStatus.NO_DATA,
            usedInFix = false,
            codeType = null,
        )
        val secondInViewAndUsed = irnssStatus(
            svid = 10,
            cfHz = 1176450000.0,
            cn0DbHz = 34.5f,
            usedInFix = true,
            codeType = null,
        )

        for (sdkInt in listOf(
            Build.VERSION_CODES.N,
            Build.VERSION_CODES.BAKLAVA,
            Build.VERSION_CODES.CINNAMON_BUN,
        )) {
            val meta = listOf(firstNotInViewNotUsed, secondInViewAndUsed)
                .toSatelliteGroup(sdkInt)
                .satelliteMetadata
            assertEquals("numSatsTotal on API $sdkInt", 1, meta.numSatsTotal)
            assertEquals("numSatsInView on API $sdkInt", 1, meta.numSatsInView)
            assertEquals("numSatsUsed on API $sdkInt", 1, meta.numSatsUsed)
            assertEquals("numSignalsTotal on API $sdkInt", 2, meta.numSignalsTotal)
            assertEquals("numSignalsInView on API $sdkInt", 1, meta.numSignalsInView)
            assertEquals("numSignalsUsed on API $sdkInt", 1, meta.numSignalsUsed)
            assertEquals("duplicateCarrierStatuses on API $sdkInt", 1, meta.duplicateCarrierStatuses.size)
            assertFalse(meta.isDualFrequencyPerSatInView)
            assertFalse(meta.isDualFrequencyPerSatInUse)
        }
    }

    @Test
    fun formatCarrierFrequencyDiagnosticsIsSortedAndLocaleIndependent() {
        val previousLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)

            val dupIrnss = irnssStatus(svid = 10, cfHz = 1176450000.0, codeType = "A")
            val dupGps = SatelliteStatus(
                svid = 3,
                gnssType = GnssType.NAVSTAR,
                cn0DbHz = 30f,
                hasAlmanac = true,
                hasEphemeris = true,
                usedInFix = true,
                elevationDegrees = 40f,
                azimuthDegrees = 100f,
                hasCarrierFrequency = true,
                carrierFrequencyHz = 1575420000.0,
                hasCodeType = true,
                codeType = "C",
            )
            val map = linkedMapOf(
                "3 NAVSTAR L1" to dupGps,
                "10 IRNSS L5" to dupIrnss,
            )

            assertEquals(
                "10 IRNSS L5 (1176.450 MHz, code=A), 3 GPS L1 (1575.420 MHz, code=C)",
                SatelliteUtil.formatCarrierFrequencyDiagnostics(
                    map,
                    Build.VERSION_CODES.CINNAMON_BUN,
                ),
            )
            assertEquals(
                "10 IRNSS L5 (1176.450 MHz), 3 GPS L1 (1575.420 MHz)",
                SatelliteUtil.formatCarrierFrequencyDiagnostics(map, Build.VERSION_CODES.BAKLAVA),
            )
            assertEquals(
                "",
                SatelliteUtil.formatCarrierFrequencyDiagnostics(
                    emptyMap(),
                    Build.VERSION_CODES.CINNAMON_BUN,
                ),
            )
        } finally {
            Locale.setDefault(previousLocale)
        }
    }

    private fun irnssStatus(
        svid: Int,
        cfHz: Double,
        cn0DbHz: Float = 33.0f,
        usedInFix: Boolean = true,
        codeType: String? = null,
    ): SatelliteStatus {
        return SatelliteStatus(
            svid = svid,
            gnssType = GnssType.IRNSS,
            cn0DbHz = cn0DbHz,
            hasAlmanac = true,
            hasEphemeris = true,
            usedInFix = usedInFix,
            elevationDegrees = 52f,
            azimuthDegrees = 165f,
            hasCarrierFrequency = true,
            carrierFrequencyHz = cfHz,
            hasCodeType = codeType != null,
            codeType = codeType,
        )
    }

    private data class RawSignal(
        val svid: Int,
        val constellation: Int,
        val cfHz: Float,
        val codeType: String?,
    )

    private class FakeGnssStatusReader(private val signals: List<RawSignal>) : GnssStatusReader {
        override val satelliteCount: Int get() = signals.size
        override fun getSvid(index: Int): Int = signals[index].svid
        override fun getConstellationType(index: Int): Int = signals[index].constellation
        override fun getCn0DbHz(index: Int): Float = 32f
        override fun hasAlmanacData(index: Int): Boolean = true
        override fun hasEphemerisData(index: Int): Boolean = true
        override fun usedInFix(index: Int): Boolean = true
        override fun getElevationDegrees(index: Int): Float = 45f
        override fun getAzimuthDegrees(index: Int): Float = 180f
        override fun hasCarrierFrequencyHz(index: Int): Boolean = true
        override fun getCarrierFrequencyHz(index: Int): Float = signals[index].cfHz
        override fun hasBasebandCn0DbHz(index: Int): Boolean = false
        override fun getBasebandCn0DbHz(index: Int): Float = 0f
        override fun hasCodeType(index: Int): Boolean = signals[index].codeType != null
        override fun getCodeType(index: Int): String = signals[index].codeType!!
    }
}
