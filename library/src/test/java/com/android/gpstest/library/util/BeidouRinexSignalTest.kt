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
import com.android.gpstest.library.model.SbasType
import com.android.gpstest.library.model.SignalError
import com.android.gpstest.library.util.CarrierFreqUtils.CF_UNKNOWN
import com.android.gpstest.library.util.SatelliteUtil.toSatelliteGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests verifying BeiDou (BDS) carrier frequencies and RINEX v4.01 Table 15 signal code types
 * across Android API levels.
 */
class BeidouRinexSignalTest {

    @Test
    fun beidouWidebandB2At1191795MhzReturnsB2() {
        // BDS-3 wideband B2 (B2a+B2b) at 1191.795 MHz (RINEX v4.01 Table 15: C8D, C8P, C8X)
        assertEquals("B2", CarrierFreqUtils.getBeidoucCf(1191.795))
        assertEquals("B2", CarrierFreqUtils.getBeidoucCf(MathUtils.toMhz(1191795000f.toDouble())))
        for (code in listOf(null, "", "UNKNOWN", "D", "P", "X")) {
            assertEquals("B2", CarrierFreqUtils.getBeidoucCf(1191.795, code))
        }

        val bdsB2 = bdsStatus(svid = 25, cfHz = 1191795000.0, codeType = "X")
        for (sdkInt in listOf(
            Build.VERSION_CODES.O,
            Build.VERSION_CODES.BAKLAVA,
            Build.VERSION_CODES.CINNAMON_BUN,
        )) {
            assertEquals("B2", CarrierFreqUtils.getCarrierFrequencyLabel(bdsB2, sdkInt))
        }
        assertFalse(CarrierFreqUtils.isPrimaryCarrier("B2"))
    }

    @Test
    fun beidou157542MhzDisambiguatesB1aFromB1c() {
        // B1A: S (Data), L (Pilot), Z (Data+Pilot); B1C: D (Data), P (Pilot), X (Data+Pilot)
        for (code in listOf("S", "L", "Z")) {
            assertEquals("B1A", CarrierFreqUtils.getBeidoucCf(1575.42, code))
        }
        for (code in listOf(null, "", "UNKNOWN", "D", "P", "X")) {
            assertEquals("B1C", CarrierFreqUtils.getBeidoucCf(1575.42, code))
        }
        assertEquals("B1C", CarrierFreqUtils.getBeidoucCf(1575.42))
        assertTrue(CarrierFreqUtils.isPrimaryCarrier("B1A"))

        val b1c = bdsStatus(svid = 19, cfHz = 1575420000.0, codeType = "X")
        val b1a = bdsStatus(svid = 19, cfHz = 1575420000.0, codeType = "Z")

        // Pre-API-37: both return "B1C"
        assertEquals("B1C", CarrierFreqUtils.getCarrierFrequencyLabel(b1a, Build.VERSION_CODES.BAKLAVA))

        // API 37+: disambiguates B1C and B1A on the same satellite without collision,
        // and keeps isNonPrimaryCarrierFreqInView false since both are 1575.42 MHz primary carriers
        val api37Group = listOf(b1c, b1a).toSatelliteGroup(Build.VERSION_CODES.CINNAMON_BUN)
        assertEquals(setOf("B1C", "B1A"), api37Group.satellites["19 BEIDOU"]?.status?.keys)
        assertTrue(api37Group.satelliteMetadata.duplicateCarrierStatuses.isEmpty())
        assertFalse(api37Group.satelliteMetadata.isNonPrimaryCarrierFreqInView)
    }

    @Test
    fun beidou120714MhzDisambiguatesBds2B2iFromBds3B2b() {
        // BDS-2 B2I: I, Q, X; BDS-3 B2b: D, P, Z (and default when codeType is absent/pre-API-37)
        for (code in listOf("I", "Q", "X")) {
            assertEquals("B2I", CarrierFreqUtils.getBeidoucCf(1207.14, code))
        }
        for (code in listOf(null, "", "UNKNOWN", "D", "P", "Z")) {
            assertEquals("B2b", CarrierFreqUtils.getBeidoucCf(1207.14, code))
        }
        assertEquals("B2b", CarrierFreqUtils.getBeidoucCf(1207.14))
        assertFalse(CarrierFreqUtils.isPrimaryCarrier("B2I"))
        assertFalse(CarrierFreqUtils.isPrimaryCarrier("B2b"))

        val bds2B2i = bdsStatus(svid = 6, cfHz = 1207140000.0, codeType = "I")
        assertEquals("B2b", CarrierFreqUtils.getCarrierFrequencyLabel(bds2B2i, Build.VERSION_CODES.BAKLAVA))
        assertEquals("B2I", CarrierFreqUtils.getCarrierFrequencyLabel(bds2B2i, Build.VERSION_CODES.CINNAMON_BUN))
        assertFalse(
            SignalErrorUtils.detectErrors(listOf(bds2B2i), Build.VERSION_CODES.CINNAMON_BUN).hasErrors
        )

        // BDS-3 satellites (C19+) do not transmit B2I: an OEM HAL reporting "I" at 1207.14 MHz on
        // C19+ (#658) remains labeled "B2b" and is flagged as a CodeTypeFrequencyMismatch error!
        val bds3B2bWrongCode = bdsStatus(svid = 25, cfHz = 1207140000.0, codeType = "I")
        assertEquals(
            "B2b",
            CarrierFreqUtils.getCarrierFrequencyLabel(bds3B2bWrongCode, Build.VERSION_CODES.CINNAMON_BUN),
        )
        val bds3Report = SignalErrorUtils.detectErrors(
            listOf(bds3B2bWrongCode),
            Build.VERSION_CODES.CINNAMON_BUN,
        )
        val bds3Mismatch =
            bds3Report.errorsFor(bds3B2bWrongCode).single() as SignalError.CodeTypeFrequencyMismatch
        assertEquals("B2b", bds3Mismatch.carrierLabel)
        assertEquals("I", bds3Mismatch.reportedCodeType)
        assertEquals(listOf("D", "P", "Z"), bds3Mismatch.validCodeTypesForBand)
    }

    @Test
    fun beidou126852MhzDisambiguatesB3aFromB3i() {
        // BDS-3 B3A: D, P, Z; BDS-2/3 B3I: I, Q, X (and default when codeType is absent/pre-API-37)
        for (code in listOf("D", "P", "Z")) {
            assertEquals("B3A", CarrierFreqUtils.getBeidoucCf(1268.52, code))
        }
        for (code in listOf(null, "", "UNKNOWN", "I", "Q", "X")) {
            assertEquals("B3I", CarrierFreqUtils.getBeidoucCf(1268.52, code))
        }
        assertEquals("B3I", CarrierFreqUtils.getBeidoucCf(1268.52))
        assertFalse(CarrierFreqUtils.isPrimaryCarrier("B3A"))
        assertFalse(CarrierFreqUtils.isPrimaryCarrier("B3I"))

        val b3i = bdsStatus(svid = 20, cfHz = 1268520000.0, codeType = "I")
        val b3a = bdsStatus(svid = 20, cfHz = 1268520000.0, codeType = "Z")
        val api37Group = listOf(b3i, b3a).toSatelliteGroup(Build.VERSION_CODES.CINNAMON_BUN)
        assertEquals(setOf("B3I", "B3A"), api37Group.satellites["20 BEIDOU"]?.status?.keys)
        assertTrue(api37Group.satelliteMetadata.duplicateCarrierStatuses.isEmpty())
    }

    @Test
    fun beidouOtherBandsAndBdsbasRemainConsistent() {
        for (code in listOf(null, "I", "Q", "X", "D", "P", "Z")) {
            assertEquals("B1I", CarrierFreqUtils.getBeidoucCf(1561.098, code))
            assertEquals("B2a", CarrierFreqUtils.getBeidoucCf(1176.45, code))
            assertEquals(CF_UNKNOWN, CarrierFreqUtils.getBeidoucCf(999.0, code))
        }

        val bdsbas = SatelliteStatus(
            svid = 130,
            gnssType = GnssType.SBAS,
            cn0DbHz = 31f,
            hasAlmanac = true,
            hasEphemeris = true,
            usedInFix = false,
            elevationDegrees = 48f,
            azimuthDegrees = 175f,
            sbasType = SbasType.SNAS,
            hasCarrierFrequency = true,
            carrierFrequencyHz = 1575420000.0,
            hasCodeType = true,
            codeType = "X",
        )
        assertEquals("B1C", CarrierFreqUtils.getCarrierFrequencyLabel(bdsbas, Build.VERSION_CODES.CINNAMON_BUN))
    }

    private fun bdsStatus(svid: Int, cfHz: Double, codeType: String?): SatelliteStatus {
        return SatelliteStatus(
            svid = svid,
            gnssType = GnssType.BEIDOU,
            cn0DbHz = 32f,
            hasAlmanac = true,
            hasEphemeris = true,
            usedInFix = true,
            elevationDegrees = 50f,
            azimuthDegrees = 160f,
            hasCarrierFrequency = true,
            carrierFrequencyHz = cfHz,
            hasCodeType = codeType != null,
            codeType = codeType,
        )
    }
}
