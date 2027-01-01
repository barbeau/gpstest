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
import com.android.gpstest.library.model.SbasType
import com.android.gpstest.library.util.CarrierFreqUtils.CF_UNKNOWN
import com.android.gpstest.library.util.CarrierFreqUtils.CF_UNSUPPORTED
import com.android.gpstest.library.util.SatelliteUtil.toSatelliteGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for GPS/QZSS L1 vs L1C signal disambiguation (#690) and Android API level handling
 * across API 24..37+.
 */
class CarrierFreqCodeTypeTest {

    private val l1cCodeTypes = listOf("L", "S", "X")
    private val nonL1cCodeTypes = listOf(
        null,
        "",
        "UNKNOWN",
        "C",
        "P",
        "W",
        "Y",
        "M",
        "N",
        "D",
        "I",
        "Q",
        "A",
        "B",
        "E",
        "Z",
        "l",
        "s",
        "x",
    )

    @Test
    fun navstar157542MhzDisambiguatesL1cFromL1() {
        val floatConvertedL1Mhz = MathUtils.toMhz(1575420000f.toDouble())

        for (codeType in l1cCodeTypes) {
            assertEquals("L1C", CarrierFreqUtils.getNavstarCF(1575.42, codeType))
            assertEquals("L1C", CarrierFreqUtils.getNavstarCF(floatConvertedL1Mhz, codeType))
            assertEquals("L1C", CarrierFreqUtils.getNavstarCF(1574.43, codeType))
            assertEquals("L1C", CarrierFreqUtils.getNavstarCF(1576.41, codeType))
        }

        for (codeType in nonL1cCodeTypes) {
            assertEquals(
                "Expected L1 for GPS 1575.42 MHz with codeType=$codeType",
                "L1",
                CarrierFreqUtils.getNavstarCF(1575.42, codeType),
            )
            assertEquals(
                "Expected L1 for float-converted GPS L1 with codeType=$codeType",
                "L1",
                CarrierFreqUtils.getNavstarCF(floatConvertedL1Mhz, codeType),
            )
        }

        // Single-argument overload remains L1
        assertEquals("L1", CarrierFreqUtils.getNavstarCF(1575.42))
    }

    @Test
    fun qzss157542MhzDisambiguatesL1cFromL1() {
        val floatConvertedL1Mhz = MathUtils.toMhz(1575420000f.toDouble())

        for (codeType in l1cCodeTypes) {
            assertEquals("L1C", CarrierFreqUtils.getQzssCf(1575.42, codeType))
            assertEquals("L1C", CarrierFreqUtils.getQzssCf(floatConvertedL1Mhz, codeType))
        }

        for (codeType in nonL1cCodeTypes.filterNot { it == "Z" || it == "B" }) {
            assertEquals(
                "Expected L1 for QZSS 1575.42 MHz with codeType=$codeType",
                "L1",
                CarrierFreqUtils.getQzssCf(1575.42, codeType),
            )
            assertEquals(
                "Expected L1 for float-converted QZSS L1 with codeType=$codeType",
                "L1",
                CarrierFreqUtils.getQzssCf(floatConvertedL1Mhz, codeType),
            )
        }
        // Per RINEX v4.01 Table 14, "Z" is QZSS L1S/L1-SAIF and "B" is QZSS L1Sb
        assertEquals("L1S", CarrierFreqUtils.getQzssCf(1575.42, "Z"))
        assertEquals("L1Sb", CarrierFreqUtils.getQzssCf(1575.42, "B"))

        // Single-argument overload remains L1
        assertEquals("L1", CarrierFreqUtils.getQzssCf(1575.42))
    }

    @Test
    fun nonL1BandsIgnoreSharedRinexCodeTypes() {
        // RINEX 4.00 also uses "L", "S", and "X" on GPS/QZSS L2C, L5 (X), and QZSS L6.
        // Verify those frequencies continue returning their own band labels instead of "L1C".
        for (codeType in listOf("L", "S", "X", "C", null)) {
            assertEquals("L2", CarrierFreqUtils.getNavstarCF(1227.6, codeType))
            assertEquals("L3", CarrierFreqUtils.getNavstarCF(1381.05, codeType))
            assertEquals("L4", CarrierFreqUtils.getNavstarCF(1379.913, codeType))
            assertEquals("L5", CarrierFreqUtils.getNavstarCF(1176.45, codeType))
            assertEquals(CF_UNKNOWN, CarrierFreqUtils.getNavstarCF(999.0, codeType))

            assertEquals("L2", CarrierFreqUtils.getQzssCf(1227.6, codeType))
            assertEquals("L5", CarrierFreqUtils.getQzssCf(1176.45, codeType))
            assertEquals("L6", CarrierFreqUtils.getQzssCf(1278.75, codeType))
            assertEquals(CF_UNKNOWN, CarrierFreqUtils.getQzssCf(999.0, codeType))
        }
    }

    @Test
    fun apiLevelSupportThresholdsMatchAndroidSdkHistory() {
        // Pre-Android 8.0 (API 24-25): neither carrier frequency nor GnssStatus codeType supported
        for (sdkInt in listOf(Build.VERSION_CODES.N, Build.VERSION_CODES.N_MR1)) {
            assertFalse("CF should be unsupported on API $sdkInt", SatelliteUtils.isCfSupported(sdkInt))
            assertFalse(
                "CodeType should be unsupported on API $sdkInt",
                SatelliteUtils.isCodeTypeSupported(sdkInt),
            )
        }

        // Android 8.0..16 (API 26..36): carrier frequency supported, GnssStatus codeType unsupported
        for (sdkInt in Build.VERSION_CODES.O..Build.VERSION_CODES.BAKLAVA) {
            assertTrue("CF should be supported on API $sdkInt", SatelliteUtils.isCfSupported(sdkInt))
            assertFalse(
                "CodeType should be unsupported on API $sdkInt",
                SatelliteUtils.isCodeTypeSupported(sdkInt),
            )
        }

        // Android 17+ (API 37+): both carrier frequency and GnssStatus codeType supported
        for (sdkInt in listOf(Build.VERSION_CODES.CINNAMON_BUN, Build.VERSION_CODES.CINNAMON_BUN + 1)) {
            assertTrue("CF should be supported on API $sdkInt", SatelliteUtils.isCfSupported(sdkInt))
            assertTrue(
                "CodeType should be supported on API $sdkInt",
                SatelliteUtils.isCodeTypeSupported(sdkInt),
            )
        }
    }

    @Test
    fun getCarrierFrequencyLabelAndStatusKeyAcrossAllAndroidApiLevels() {
        val gpsL1cPilot = statusWithCfAndCode(1, GnssType.NAVSTAR, 1575420000.0, "L")
        val gpsL1cData = statusWithCfAndCode(4, GnssType.NAVSTAR, 1575420000.0, "S")
        val gpsL1cCombined = statusWithCfAndCode(18, GnssType.NAVSTAR, 1575420000.0, "X")
        val gpsL1Ca = statusWithCfAndCode(1, GnssType.NAVSTAR, 1575420000.0, "C")
        val gpsL1UnknownCode = statusWithCfAndCode(1, GnssType.NAVSTAR, 1575420000.0, "UNKNOWN")
        val gpsL1HasCodeFalse = statusWithCfAndCode(1, GnssType.NAVSTAR, 1575420000.0, "L").apply {
            hasCodeType = false
        }
        val gpsNoCf = statusWithCfAndCode(1, GnssType.NAVSTAR, 1575420000.0, "L").apply {
            hasCarrierFrequency = false
        }
        val qzssL1c = statusWithCfAndCode(193, GnssType.QZSS, 1575420000.0, "L")
        val qzssL1Ca = statusWithCfAndCode(193, GnssType.QZSS, 1575420000.0, "C")
        val galileoE1 = statusWithCfAndCode(7, GnssType.GALILEO, 1575420000.0, "X")
        val beidouB1c = statusWithCfAndCode(19, GnssType.BEIDOU, 1575420000.0, "X")
        val irnssL1 = statusWithCfAndCode(1, GnssType.IRNSS, 1575420000.0, "X")
        val waasL1 = statusWithCfAndCode(131, GnssType.SBAS, 1575420000.0, "C").apply {
            sbasType = SbasType.WAAS
        }

        // API 24-25 (Android 7.0-7.1): CF unsupported -> always "unsupported"
        for (sdkInt in listOf(Build.VERSION_CODES.N, Build.VERSION_CODES.N_MR1)) {
            assertEquals(CF_UNSUPPORTED, CarrierFreqUtils.getCarrierFrequencyLabel(gpsL1cPilot, sdkInt))
            assertEquals(CF_UNSUPPORTED, CarrierFreqUtils.getCarrierFrequencyLabel(gpsL1Ca, sdkInt))
            assertEquals(CF_UNSUPPORTED, CarrierFreqUtils.getCarrierFrequencyLabel(qzssL1c, sdkInt))
            assertEquals("1 NAVSTAR unsupported", SatelliteUtils.createGnssStatusKey(gpsL1cPilot, sdkInt))
            assertEquals("131 SBAS WAAS unsupported", SatelliteUtils.createGnssStatusKey(waasL1, sdkInt))
        }

        // API 26-36 (Android 8.0-16): CF supported, GnssStatus codeType not yet in platform -> "L1"
        for (sdkInt in listOf(
            Build.VERSION_CODES.O,
            Build.VERSION_CODES.P,
            Build.VERSION_CODES.Q,
            Build.VERSION_CODES.R,
            Build.VERSION_CODES.S,
            Build.VERSION_CODES.TIRAMISU,
            Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
            Build.VERSION_CODES.VANILLA_ICE_CREAM,
            Build.VERSION_CODES.BAKLAVA,
        )) {
            assertEquals("L1", CarrierFreqUtils.getCarrierFrequencyLabel(gpsL1cPilot, sdkInt))
            assertEquals("L1", CarrierFreqUtils.getCarrierFrequencyLabel(gpsL1cData, sdkInt))
            assertEquals("L1", CarrierFreqUtils.getCarrierFrequencyLabel(gpsL1cCombined, sdkInt))
            assertEquals("L1", CarrierFreqUtils.getCarrierFrequencyLabel(gpsL1Ca, sdkInt))
            assertEquals("L1", CarrierFreqUtils.getCarrierFrequencyLabel(qzssL1c, sdkInt))
            assertEquals("1 NAVSTAR L1", SatelliteUtils.createGnssStatusKey(gpsL1cPilot, sdkInt))
            assertEquals("193 QZSS L1", SatelliteUtils.createGnssStatusKey(qzssL1c, sdkInt))
        }

        // API 37+ (Android 17+): both CF and GnssStatus codeType supported -> "L1C" vs "L1"
        for (sdkInt in listOf(Build.VERSION_CODES.CINNAMON_BUN, Build.VERSION_CODES.CINNAMON_BUN + 1)) {
            assertEquals("L1C", CarrierFreqUtils.getCarrierFrequencyLabel(gpsL1cPilot, sdkInt))
            assertEquals("L1C", CarrierFreqUtils.getCarrierFrequencyLabel(gpsL1cData, sdkInt))
            assertEquals("L1C", CarrierFreqUtils.getCarrierFrequencyLabel(gpsL1cCombined, sdkInt))
            assertEquals("L1", CarrierFreqUtils.getCarrierFrequencyLabel(gpsL1Ca, sdkInt))
            assertEquals("L1", CarrierFreqUtils.getCarrierFrequencyLabel(gpsL1UnknownCode, sdkInt))
            assertEquals("L1", CarrierFreqUtils.getCarrierFrequencyLabel(gpsL1HasCodeFalse, sdkInt))
            assertEquals(CF_UNSUPPORTED, CarrierFreqUtils.getCarrierFrequencyLabel(gpsNoCf, sdkInt))

            assertEquals("L1C", CarrierFreqUtils.getCarrierFrequencyLabel(qzssL1c, sdkInt))
            assertEquals("L1", CarrierFreqUtils.getCarrierFrequencyLabel(qzssL1Ca, sdkInt))

            // Other constellations at 1575.42 MHz remain unchanged
            assertEquals("E1", CarrierFreqUtils.getCarrierFrequencyLabel(galileoE1, sdkInt))
            assertEquals("B1C", CarrierFreqUtils.getCarrierFrequencyLabel(beidouB1c, sdkInt))
            assertEquals("L1", CarrierFreqUtils.getCarrierFrequencyLabel(irnssL1, sdkInt))
            assertEquals("L1", CarrierFreqUtils.getCarrierFrequencyLabel(waasL1, sdkInt))

            // Status keys distinguish L1 vs L1C
            assertEquals("1 NAVSTAR L1C", SatelliteUtils.createGnssStatusKey(gpsL1cPilot, sdkInt))
            assertEquals("1 NAVSTAR L1", SatelliteUtils.createGnssStatusKey(gpsL1Ca, sdkInt))
            assertEquals("193 QZSS L1C", SatelliteUtils.createGnssStatusKey(qzssL1c, sdkInt))
            assertEquals("131 SBAS WAAS L1", SatelliteUtils.createGnssStatusKey(waasL1, sdkInt))
        }
    }

    @Test
    fun toSatelliteStatusEnforcesStrictApiBoundariesWithoutCallingNewerPlatformMethods() {
        val rawSignals = listOf(
            FakeRawSignal(
                svid = 1,
                constellationType = GnssStatus.CONSTELLATION_GPS,
                cn0DbHz = 33.5f,
                hasCarrierFrequency = true,
                carrierFrequencyHz = 1575420000f,
                hasBasebandCn0DbHz = true,
                basebandCn0DbHz = 29.0f,
                hasCodeType = true,
                codeType = "C",
            ),
            FakeRawSignal(
                svid = 1,
                constellationType = GnssStatus.CONSTELLATION_GPS,
                cn0DbHz = 31.2f,
                hasCarrierFrequency = true,
                carrierFrequencyHz = 1575420000f,
                hasBasebandCn0DbHz = true,
                basebandCn0DbHz = 27.4f,
                hasCodeType = true,
                codeType = "L",
            ),
            FakeRawSignal(
                svid = 193,
                constellationType = GnssStatus.CONSTELLATION_QZSS,
                cn0DbHz = 34.0f,
                hasCarrierFrequency = true,
                carrierFrequencyHz = 1575420000f,
                hasBasebandCn0DbHz = false,
                basebandCn0DbHz = 0f,
                hasCodeType = false,
                codeType = "L",
            ),
            FakeRawSignal(
                svid = 131,
                constellationType = GnssStatus.CONSTELLATION_SBAS,
                cn0DbHz = 28.0f,
                hasCarrierFrequency = true,
                carrierFrequencyHz = 1575420000f,
                hasBasebandCn0DbHz = true,
                basebandCn0DbHz = 24.0f,
                hasCodeType = true,
                codeType = "C",
            ),
        )

        // API 24 & 25: must never invoke API 26+, API 30+, or API 37+ accessors
        for (sdkInt in listOf(Build.VERSION_CODES.N, Build.VERSION_CODES.N_MR1)) {
            val statuses = SatelliteUtil.toSatelliteStatus(
                StrictApiLevelGnssStatusReader(sdkInt, rawSignals),
                sdkInt,
            )
            assertEquals(4, statuses.size)
            for (s in statuses) {
                assertFalse(s.hasCarrierFrequency)
                assertEquals(0.0, s.carrierFrequencyHz, 0.0)
                assertFalse(s.hasBasebandCn0DbHz)
                assertFalse(s.hasCodeType)
                assertNull(s.codeType)
            }
            assertEquals(SbasType.WAAS, statuses[3].sbasType)
        }

        // API 26..29: populates carrierFrequency, must never invoke API 30+ or API 37+ accessors
        for (sdkInt in listOf(Build.VERSION_CODES.O, Build.VERSION_CODES.Q)) {
            val statuses = SatelliteUtil.toSatelliteStatus(
                StrictApiLevelGnssStatusReader(sdkInt, rawSignals),
                sdkInt,
            )
            assertEquals(4, statuses.size)
            for (s in statuses) {
                assertTrue(s.hasCarrierFrequency)
                assertEquals(1575420000f.toDouble(), s.carrierFrequencyHz, 0.0)
                assertFalse(s.hasBasebandCn0DbHz)
                assertFalse(s.hasCodeType)
                assertNull(s.codeType)
            }
        }

        // API 30..36: populates carrierFrequency and basebandCn0DbHz, must never invoke API 37+ accessors
        for (sdkInt in listOf(
            Build.VERSION_CODES.R,
            Build.VERSION_CODES.TIRAMISU,
            Build.VERSION_CODES.BAKLAVA,
        )) {
            val statuses = SatelliteUtil.toSatelliteStatus(
                StrictApiLevelGnssStatusReader(sdkInt, rawSignals),
                sdkInt,
            )
            assertEquals(4, statuses.size)
            assertTrue(statuses[0].hasBasebandCn0DbHz)
            assertEquals(29.0f, statuses[0].basebandCn0DbHz, 0.0f)
            assertFalse(statuses[2].hasBasebandCn0DbHz)
            for (s in statuses) {
                assertFalse(s.hasCodeType)
                assertNull(s.codeType)
            }
        }

        // API 37 (Android 17): populates codeType when hasCodeType(i) is true, skips getCodeType when false
        val api37Statuses = SatelliteUtil.toSatelliteStatus(
            StrictApiLevelGnssStatusReader(Build.VERSION_CODES.CINNAMON_BUN, rawSignals),
            Build.VERSION_CODES.CINNAMON_BUN,
        )
        assertEquals(4, api37Statuses.size)

        assertTrue(api37Statuses[0].hasCodeType)
        assertEquals("C", api37Statuses[0].codeType)
        assertEquals(
            "L1",
            CarrierFreqUtils.getCarrierFrequencyLabel(api37Statuses[0], Build.VERSION_CODES.CINNAMON_BUN),
        )

        assertTrue(api37Statuses[1].hasCodeType)
        assertEquals("L", api37Statuses[1].codeType)
        assertEquals(
            "L1C",
            CarrierFreqUtils.getCarrierFrequencyLabel(api37Statuses[1], Build.VERSION_CODES.CINNAMON_BUN),
        )

        // Signal 2 had hasCodeType = false -> getCodeType(2) must not be called and label falls back to "L1"
        assertFalse(api37Statuses[2].hasCodeType)
        assertNull(api37Statuses[2].codeType)
        assertEquals(
            "L1",
            CarrierFreqUtils.getCarrierFrequencyLabel(api37Statuses[2], Build.VERSION_CODES.CINNAMON_BUN),
        )

        assertEquals(SbasType.WAAS, api37Statuses[3].sbasType)
        assertTrue(api37Statuses[3].hasCodeType)
        assertEquals("C", api37Statuses[3].codeType)
    }

    @Test
    fun toSatelliteGroupHandlesSameSatelliteL1AndL1cAcrossApiLevels() {
        val gpsL1 = statusWithCfAndCode(1, GnssType.NAVSTAR, 1575420000.0, "C", usedInFix = true)
        val gpsL1c = statusWithCfAndCode(1, GnssType.NAVSTAR, 1575420000.0, "L", usedInFix = true)

        // API 24: CF unsupported -> 1 sat, second signal treated as duplicate "1 NAVSTAR unsupported"
        val api24Group = listOf(gpsL1, gpsL1c).toSatelliteGroup(Build.VERSION_CODES.N)
        assertEquals(1, api24Group.satellites.size)
        assertTrue(api24Group.satelliteMetadata.supportedGnssCfs.isEmpty())
        assertEquals(1, api24Group.satelliteMetadata.duplicateCarrierStatuses.size)
        assertTrue(api24Group.satelliteMetadata.duplicateCarrierStatuses.containsKey("1 NAVSTAR unsupported"))
        assertFalse(api24Group.satelliteMetadata.isDualFrequencyPerSatInView)
        assertFalse(api24Group.satelliteMetadata.isNonPrimaryCarrierFreqInView)

        // API 36: CF supported, codeType unsupported -> both resolve to "L1", second is duplicate
        val api36Group = listOf(gpsL1, gpsL1c).toSatelliteGroup(Build.VERSION_CODES.BAKLAVA)
        assertEquals(1, api36Group.satellites.size)
        assertEquals(setOf("L1"), api36Group.satelliteMetadata.supportedGnssCfs)
        assertEquals(1, api36Group.satelliteMetadata.duplicateCarrierStatuses.size)
        assertTrue(api36Group.satelliteMetadata.duplicateCarrierStatuses.containsKey("1 NAVSTAR L1"))
        assertFalse(api36Group.satelliteMetadata.isDualFrequencyPerSatInView)
        assertFalse(api36Group.satelliteMetadata.isNonPrimaryCarrierFreqInView)

        // API 37: codeType supported -> 1 satellite with both "L1" and "L1C", no duplicates,
        // and isNonPrimaryCarrierFreqInView stays false because both are primary 1575.42 MHz signals
        val api37Group = listOf(gpsL1, gpsL1c).toSatelliteGroup(Build.VERSION_CODES.CINNAMON_BUN)
        assertEquals(1, api37Group.satellites.size)
        assertEquals(setOf("L1", "L1C"), api37Group.satellites["1 NAVSTAR"]?.status?.keys)
        assertEquals(setOf("L1", "L1C"), api37Group.satelliteMetadata.supportedGnssCfs)
        assertTrue(api37Group.satelliteMetadata.duplicateCarrierStatuses.isEmpty())
        assertEquals(1, api37Group.satelliteMetadata.numSatsInView)
        assertEquals(1, api37Group.satelliteMetadata.numSatsUsed)
        assertEquals(1, api37Group.satelliteMetadata.numSatsTotal)
        assertEquals(2, api37Group.satelliteMetadata.numSignalsInView)
        assertEquals(2, api37Group.satelliteMetadata.numSignalsUsed)
        assertEquals(2, api37Group.satelliteMetadata.numSignalsTotal)
        assertTrue(api37Group.satelliteMetadata.isDualFrequencyPerSatInView)
        assertTrue(api37Group.satelliteMetadata.isDualFrequencyPerSatInUse)
        assertFalse(api37Group.satelliteMetadata.isNonPrimaryCarrierFreqInView)
        assertFalse(api37Group.satelliteMetadata.isNonPrimaryCarrierFreqInUse)

        // Adding L5 on the same satellite flips isNonPrimaryCarrierFreqInView / InUse to true
        val gpsL5 = statusWithCfAndCode(1, GnssType.NAVSTAR, 1176450000.0, "X", usedInFix = true)
        val api37TripleGroup = listOf(gpsL1, gpsL1c, gpsL5).toSatelliteGroup(Build.VERSION_CODES.CINNAMON_BUN)
        assertEquals(1, api37TripleGroup.satellites.size)
        assertEquals(setOf("L1", "L1C", "L5"), api37TripleGroup.satellites["1 NAVSTAR"]?.status?.keys)
        assertEquals(setOf("L1", "L1C", "L5"), api37TripleGroup.satelliteMetadata.supportedGnssCfs)
        assertTrue(api37TripleGroup.satelliteMetadata.duplicateCarrierStatuses.isEmpty())
        assertTrue(api37TripleGroup.satelliteMetadata.isDualFrequencyPerSatInView)
        assertTrue(api37TripleGroup.satelliteMetadata.isNonPrimaryCarrierFreqInView)
        assertTrue(api37TripleGroup.satelliteMetadata.isNonPrimaryCarrierFreqInUse)

        // QZSS L1 + L1C on API 37 also groups cleanly under one satellite with zero duplicates
        val qzssL1 = statusWithCfAndCode(193, GnssType.QZSS, 1575420000.0, "C", usedInFix = true)
        val qzssL1c = statusWithCfAndCode(193, GnssType.QZSS, 1575420000.0, "X", usedInFix = false)
        val qzssGroup = listOf(qzssL1, qzssL1c).toSatelliteGroup(Build.VERSION_CODES.CINNAMON_BUN)
        assertEquals(1, qzssGroup.satellites.size)
        assertEquals(setOf("L1", "L1C"), qzssGroup.satellites["193 QZSS"]?.status?.keys)
        assertTrue(qzssGroup.satelliteMetadata.duplicateCarrierStatuses.isEmpty())
        assertFalse(qzssGroup.satelliteMetadata.isNonPrimaryCarrierFreqInView)
    }

    @Test
    fun isPrimaryCarrierRecognizesL1cAndHandlesNullSafely() {
        assertTrue(CarrierFreqUtils.isPrimaryCarrier("L1"))
        assertTrue(CarrierFreqUtils.isPrimaryCarrier("L1C"))
        assertTrue(CarrierFreqUtils.isPrimaryCarrier("E1"))
        assertTrue(CarrierFreqUtils.isPrimaryCarrier("G1a"))
        assertTrue(CarrierFreqUtils.isPrimaryCarrier("B1I"))
        assertTrue(CarrierFreqUtils.isPrimaryCarrier("B1C"))

        assertFalse(CarrierFreqUtils.isPrimaryCarrier("L1-C"))
        assertFalse(CarrierFreqUtils.isPrimaryCarrier("L2"))
        assertFalse(CarrierFreqUtils.isPrimaryCarrier("L3"))
        assertFalse(CarrierFreqUtils.isPrimaryCarrier("L4"))
        assertFalse(CarrierFreqUtils.isPrimaryCarrier("L5"))
        assertFalse(CarrierFreqUtils.isPrimaryCarrier("L6"))
        assertFalse(CarrierFreqUtils.isPrimaryCarrier("E5"))
        assertFalse(CarrierFreqUtils.isPrimaryCarrier("E5a"))
        assertFalse(CarrierFreqUtils.isPrimaryCarrier("E5b"))
        assertFalse(CarrierFreqUtils.isPrimaryCarrier("E6"))
        assertFalse(CarrierFreqUtils.isPrimaryCarrier("B2a"))
        assertFalse(CarrierFreqUtils.isPrimaryCarrier("B2b"))
        assertFalse(CarrierFreqUtils.isPrimaryCarrier("B3I"))
        assertFalse(CarrierFreqUtils.isPrimaryCarrier("S"))
        assertFalse(CarrierFreqUtils.isPrimaryCarrier(CF_UNKNOWN))
        assertFalse(CarrierFreqUtils.isPrimaryCarrier(CF_UNSUPPORTED))
        assertFalse(CarrierFreqUtils.isPrimaryCarrier(null))
    }

    @Test
    fun satelliteStatusEqualityAndCopyIncludeCodeTypeAndCarrierFields() {
        val via8ArgAndSetters = SatelliteStatus(
            1,
            GnssType.NAVSTAR,
            32f,
            true,
            true,
            true,
            45f,
            180f,
        ).apply {
            hasCarrierFrequency = true
            carrierFrequencyHz = 1575420000.0
            hasBasebandCn0DbHz = true
            basebandCn0DbHz = 28f
            hasCodeType = true
            codeType = "C"
        }

        val viaFullConstructor = SatelliteStatus(
            svid = 1,
            gnssType = GnssType.NAVSTAR,
            cn0DbHz = 32f,
            hasAlmanac = true,
            hasEphemeris = true,
            usedInFix = true,
            elevationDegrees = 45f,
            azimuthDegrees = 180f,
            sbasType = SbasType.UNKNOWN,
            hasCarrierFrequency = true,
            carrierFrequencyHz = 1575420000.0,
            hasBasebandCn0DbHz = true,
            basebandCn0DbHz = 28f,
            hasCodeType = true,
            codeType = "C",
        )

        assertEquals(viaFullConstructor, via8ArgAndSetters)
        assertEquals(viaFullConstructor.hashCode(), via8ArgAndSetters.hashCode())

        // Verify @JvmOverloads preserves the 8-argument Java constructor signature
        val eightArgCtor = SatelliteStatus::class.java.getConstructor(
            Int::class.javaPrimitiveType,
            GnssType::class.java,
            Float::class.javaPrimitiveType,
            Boolean::class.javaPrimitiveType,
            Boolean::class.javaPrimitiveType,
            Boolean::class.javaPrimitiveType,
            Float::class.javaPrimitiveType,
            Float::class.javaPrimitiveType,
        )
        val viaJava8Arg = eightArgCtor.newInstance(1, GnssType.NAVSTAR, 32f, true, true, true, 45f, 180f)
        assertFalse(viaJava8Arg.hasCodeType)
        assertNull(viaJava8Arg.codeType)

        // Code-type-only updates must produce unequal SatelliteStatus and List<SatelliteStatus>
        // instances so Compose status rows recompose from "L1" to "L1C" immediately
        val l1cCopy = viaFullConstructor.copy(codeType = "L")
        assertNotEquals(viaFullConstructor, l1cCopy)
        assertNotEquals(listOf(viaFullConstructor), listOf(l1cCopy))
        assertNotEquals(viaFullConstructor.hashCode(), l1cCopy.hashCode())
        assertEquals("L", l1cCopy.codeType)
        assertTrue(l1cCopy.hasCodeType)

        assertNotEquals(viaFullConstructor, viaFullConstructor.copy(hasCodeType = false))
        assertNotEquals(viaFullConstructor, viaFullConstructor.copy(hasCarrierFrequency = false))
        assertNotEquals(viaFullConstructor, viaFullConstructor.copy(carrierFrequencyHz = 1176450000.0))
        assertNotEquals(viaFullConstructor, viaFullConstructor.copy(hasBasebandCn0DbHz = false))
        assertNotEquals(viaFullConstructor, viaFullConstructor.copy(basebandCn0DbHz = 25f))
        assertNotEquals(viaFullConstructor, viaFullConstructor.copy(sbasType = SbasType.WAAS))
    }

    private fun statusWithCfAndCode(
        svid: Int,
        gnssType: GnssType,
        carrierFrequencyHz: Double,
        codeType: String?,
        usedInFix: Boolean = true,
    ): SatelliteStatus {
        return SatelliteStatus(
            svid = svid,
            gnssType = gnssType,
            cn0DbHz = 32f,
            hasAlmanac = true,
            hasEphemeris = true,
            usedInFix = usedInFix,
            elevationDegrees = 45f,
            azimuthDegrees = 180f,
        ).apply {
            hasCarrierFrequency = true
            this.carrierFrequencyHz = carrierFrequencyHz
            if (codeType != null) {
                hasCodeType = true
                this.codeType = codeType
            }
        }
    }

    private data class FakeRawSignal(
        val svid: Int,
        val constellationType: Int,
        val cn0DbHz: Float,
        val hasAlmanac: Boolean = true,
        val hasEphemeris: Boolean = true,
        val usedInFix: Boolean = true,
        val elevationDegrees: Float = 45f,
        val azimuthDegrees: Float = 120f,
        val hasCarrierFrequency: Boolean,
        val carrierFrequencyHz: Float,
        val hasBasebandCn0DbHz: Boolean,
        val basebandCn0DbHz: Float,
        val hasCodeType: Boolean,
        val codeType: String,
    )

    /**
     * Fake [GnssStatusReader] that simulates the exact method table of Android's [GnssStatus] at
     * [deviceSdkInt], throwing [NoSuchMethodError] if any API newer than [deviceSdkInt] is invoked
     * and [IllegalStateException] if a value getter is called when its `has*` check is false.
     */
    private class StrictApiLevelGnssStatusReader(
        private val deviceSdkInt: Int,
        private val signals: List<FakeRawSignal>,
    ) : GnssStatusReader {
        override val satelliteCount: Int
            get() = signals.size

        override fun getSvid(index: Int): Int = signals[index].svid
        override fun getConstellationType(index: Int): Int = signals[index].constellationType
        override fun getCn0DbHz(index: Int): Float = signals[index].cn0DbHz
        override fun hasAlmanacData(index: Int): Boolean = signals[index].hasAlmanac
        override fun hasEphemerisData(index: Int): Boolean = signals[index].hasEphemeris
        override fun usedInFix(index: Int): Boolean = signals[index].usedInFix
        override fun getElevationDegrees(index: Int): Float = signals[index].elevationDegrees
        override fun getAzimuthDegrees(index: Int): Float = signals[index].azimuthDegrees

        override fun hasCarrierFrequencyHz(index: Int): Boolean {
            requireApi(Build.VERSION_CODES.O, "hasCarrierFrequencyHz")
            return signals[index].hasCarrierFrequency
        }

        override fun getCarrierFrequencyHz(index: Int): Float {
            requireApi(Build.VERSION_CODES.O, "getCarrierFrequencyHz")
            check(signals[index].hasCarrierFrequency) { "getCarrierFrequencyHz called without hasCarrierFrequencyHz" }
            return signals[index].carrierFrequencyHz
        }

        override fun hasBasebandCn0DbHz(index: Int): Boolean {
            requireApi(Build.VERSION_CODES.R, "hasBasebandCn0DbHz")
            return signals[index].hasBasebandCn0DbHz
        }

        override fun getBasebandCn0DbHz(index: Int): Float {
            requireApi(Build.VERSION_CODES.R, "getBasebandCn0DbHz")
            check(signals[index].hasBasebandCn0DbHz) { "getBasebandCn0DbHz called without hasBasebandCn0DbHz" }
            return signals[index].basebandCn0DbHz
        }

        override fun hasCodeType(index: Int): Boolean {
            requireApi(Build.VERSION_CODES.CINNAMON_BUN, "hasCodeType")
            return signals[index].hasCodeType
        }

        override fun getCodeType(index: Int): String {
            requireApi(Build.VERSION_CODES.CINNAMON_BUN, "getCodeType")
            check(signals[index].hasCodeType) { "getCodeType called without hasCodeType" }
            return signals[index].codeType
        }

        private fun requireApi(minApi: Int, methodName: String) {
            if (deviceSdkInt < minApi) {
                throw NoSuchMethodError(
                    "GnssStatus.$methodName does not exist on API $deviceSdkInt (requires API $minApi)"
                )
            }
        }
    }
}
