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
import com.android.gpstest.library.model.SignalError
import com.android.gpstest.library.util.FormatUtils.toLog
import com.android.gpstest.library.util.SatelliteUtil.toSatelliteGroup
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for NavIC (IRNSS) signal tracking and OEM / GNSS HAL signal error detection (#889)
 * against ISRO NavIC L1 SPS ICD v1.0, ISRO IRNSS SPS ICD v1.1, and RINEX v4.01 Tables 10–16.
 */
class NavicSignalTest {

    @Test
    fun irnssValidFrequenciesAndExpandedIcdPrnsHaveNoSignalErrors() {
        // Verify 1st-gen IRNSS (1..9), 2nd-gen NVS (10 = NVS-01, 11 = NVS-02, 12 = NVS-03..14),
        // and expanded ISRO NavIC L1 SPS ICD v1.0 PRNs (15..64) resolve L1, L5, and S with zero
        // false-positive signal errors.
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

                val report = SignalErrorUtils.detectErrors(listOf(l1, l5, sBand), sdkInt)
                assertFalse("Expected no errors for valid NavIC SVID $svid on API $sdkInt", report.hasErrors)
            }
        }
    }

    @Test
    fun oemMisreportedNavic1176MhzPreservesRawOemL5LabelAndFlagsSignalErrors() {
        // MediaTek MT6686 HAL (#889) reports 1176.45 MHz for both L5 and L1 channels of NavIC ID 10.
        // GPSTest must NOT hide the OEM output (both signals remain labeled "L5" with raw
        // 1176450000 Hz preserved), and must flag the signals with structured SignalErrors.
        val id10L5Sps = irnssStatus(svid = 10, cfHz = 1176450000.0, cn0DbHz = 31.4f, codeType = "A")
        val id10MisreportedL1Data =
            irnssStatus(svid = 10, cfHz = 1176450000.0, cn0DbHz = 34.2f, codeType = "D")

        // Raw OEM carrier label ("L5") and raw CSV log Hz are preserved unmodified
        assertEquals(
            "L5",
            CarrierFreqUtils.getCarrierFrequencyLabel(
                id10MisreportedL1Data,
                Build.VERSION_CODES.CINNAMON_BUN,
            ),
        )
        assertTrue(id10MisreportedL1Data.toLog(1234L, 2, 1).contains(",7,10,1176450000,"))

        // API 37+: first signal gets DuplicateCarrierFrequency; second gets BOTH
        // CodeTypeFrequencyMismatch ("D" belongs to L1 1575.42 MHz) and DuplicateCarrierFrequency
        val api37Report = SignalErrorUtils.detectErrors(
            listOf(id10L5Sps, id10MisreportedL1Data),
            Build.VERSION_CODES.CINNAMON_BUN,
        )
        assertTrue(api37Report.hasErrors)

        val firstErrors = api37Report.errorsFor(id10L5Sps)
        assertEquals(1, firstErrors.size)
        val dupErr = firstErrors[0] as SignalError.DuplicateCarrierFrequency
        assertEquals("L5", dupErr.carrierLabel)
        assertEquals(2, dupErr.duplicateCount)
        assertEquals("1176.450 MHz (code=A), 1176.450 MHz (code=D)", dupErr.siblingSignalsSummary)

        val secondErrors = api37Report.errorsFor(id10MisreportedL1Data)
        assertEquals(2, secondErrors.size)
        val mismatch = secondErrors.filterIsInstance<SignalError.CodeTypeFrequencyMismatch>().single()
        assertEquals("L5", mismatch.carrierLabel)
        assertEquals("D", mismatch.reportedCodeType)
        assertEquals(listOf("A", "B", "C", "X"), mismatch.validCodeTypesForBand)
        assertEquals(listOf("L1 (1575.42 MHz)"), mismatch.expectedBandsForCodeType)
        assertTrue(secondErrors.any { it is SignalError.DuplicateCarrierFrequency })

        // Pre-API-37, or when HAL reports identical/UNKNOWN/missing code types on both L5 rows:
        // both duplicate L5 rows are flagged, whereas distinct valid NavIC L1 codes ("D" + "P" at
        // 1575.42 MHz) are NOT flagged as duplicate on API 37+!
        val id10DuplicateA =
            irnssStatus(svid = 10, cfHz = 1176450000.0, cn0DbHz = 34.2f, codeType = "A")
        for (sdkInt in listOf(Build.VERSION_CODES.O, Build.VERSION_CODES.BAKLAVA, Build.VERSION_CODES.CINNAMON_BUN)) {
            val report = SignalErrorUtils.detectErrors(listOf(id10L5Sps, id10DuplicateA), sdkInt)
            assertTrue("Expected duplicate L5 error on API $sdkInt", report.hasErrors)
            assertTrue(report.errorsFor(id10L5Sps).any { it is SignalError.DuplicateCarrierFrequency })
            assertTrue(report.errorsFor(id10DuplicateA).any { it is SignalError.DuplicateCarrierFrequency })
        }

        val navicL1Data = irnssStatus(svid = 10, cfHz = 1575420000.0, cn0DbHz = 34.0f, codeType = "D")
        val navicL1Pilot = irnssStatus(svid = 10, cfHz = 1575420000.0, cn0DbHz = 34.5f, codeType = "P")
        assertFalse(
            SignalErrorUtils.detectErrors(
                listOf(navicL1Data, navicL1Pilot),
                Build.VERSION_CODES.CINNAMON_BUN,
            ).hasErrors
        )
        // Separate NavIC L1 data & pilot rows without codeType also retain the shared-band exemption
        val navicL1NoCode1 = irnssStatus(svid = 10, cfHz = 1575420000.0, cn0DbHz = 34.0f, codeType = null)
        val navicL1NoCode2 = irnssStatus(svid = 10, cfHz = 1575420000.0, cn0DbHz = 34.5f, codeType = null)
        assertFalse(
            SignalErrorUtils.detectErrors(
                listOf(navicL1NoCode1, navicL1NoCode2),
                Build.VERSION_CODES.BAKLAVA,
            ).hasErrors
        )
        assertFalse(
            SignalErrorUtils.detectErrors(
                listOf(navicL1NoCode1, navicL1NoCode2),
                Build.VERSION_CODES.CINNAMON_BUN,
            ).hasErrors
        )
    }

    @Test
    fun otherConstellationsDetectOemBugsWithoutFalsePositivesOnSharedOrRinexBands() {
        // 1. GPS L1 + L1C sharing 1575.42 MHz with unavailable code types on BOTH API 36 and API 37
        // retains the shared-band exemption -> must NOT be false-flagged.
        val gpsNoCode1 = SatelliteStatus(1, GnssType.NAVSTAR, 35f, true, true, true, 60f, 120f).apply {
            hasCarrierFrequency = true
            carrierFrequencyHz = 1575420000.0
        }
        val gpsNoCode2 = SatelliteStatus(1, GnssType.NAVSTAR, 34f, true, true, true, 60f, 120f).apply {
            hasCarrierFrequency = true
            carrierFrequencyHz = 1575420000.0
        }
        assertFalse(
            SignalErrorUtils.detectErrors(listOf(gpsNoCode1, gpsNoCode2), Build.VERSION_CODES.BAKLAVA).hasErrors
        )
        assertFalse(
            SignalErrorUtils.detectErrors(listOf(gpsNoCode1, gpsNoCode2), Build.VERSION_CODES.CINNAMON_BUN).hasErrors
        )

        // Valid GLONASS G2a (1248.06 MHz, "X") and G3 (1202.025 MHz, "X") produce zero false errors,
        // while GLONASS L2 FDMA (1246.0 MHz, "X") still flags CodeTypeFrequencyMismatch!
        val glonassG2a = SatelliteStatus(14, GnssType.GLONASS, 30f, true, true, true, 52f, 210f).apply {
            hasCarrierFrequency = true
            carrierFrequencyHz = 1248060000.0
            hasCodeType = true
            codeType = "X"
        }
        val glonassG3 = SatelliteStatus(21, GnssType.GLONASS, 29f, true, true, true, 47f, 88f).apply {
            hasCarrierFrequency = true
            carrierFrequencyHz = 1202025000.0
            hasCodeType = true
            codeType = "X"
        }
        assertFalse(
            SignalErrorUtils.detectErrors(listOf(glonassG2a, glonassG3), Build.VERSION_CODES.CINNAMON_BUN).hasErrors
        )
        val glonassFdmaBadCode = SatelliteStatus(14, GnssType.GLONASS, 30f, true, true, true, 52f, 210f).apply {
            hasCarrierFrequency = true
            carrierFrequencyHz = 1246000000.0
            hasCodeType = true
            codeType = "X"
        }
        assertTrue(
            SignalErrorUtils.detectErrors(listOf(glonassFdmaBadCode), Build.VERSION_CODES.CINNAMON_BUN)
                .errorsFor(glonassFdmaBadCode)
                .any { it is SignalError.CodeTypeFrequencyMismatch }
        )
        // Invalid code "A" on GLONASS G3 (1202.025 MHz) identifies the resolved "G3" band
        val glonassG3BadCode = SatelliteStatus(21, GnssType.GLONASS, 29f, true, true, true, 47f, 88f).apply {
            hasCarrierFrequency = true
            carrierFrequencyHz = 1202025000.0
            hasCodeType = true
            codeType = "A"
        }
        val g3Mismatch = SignalErrorUtils.detectErrors(
            listOf(glonassG3BadCode),
            Build.VERSION_CODES.CINNAMON_BUN,
        ).errorsFor(glonassG3BadCode).single() as SignalError.CodeTypeFrequencyMismatch
        assertEquals("G3", g3Mismatch.carrierLabel)
        assertEquals(listOf("I", "Q", "X"), g3Mismatch.validCodeTypesForBand)

        // 2. GLONASS reporting GPS L1 1575.42 MHz (#659 OEM bug) -> UnknownCarrierFrequency
        val glonassWrongFreq = SatelliteStatus(5, GnssType.GLONASS, 30f, true, true, false, 45f, 90f).apply {
            hasCarrierFrequency = true
            carrierFrequencyHz = 1575420000.0
        }
        val glonassReport = SignalErrorUtils.detectErrors(
            listOf(glonassWrongFreq),
            Build.VERSION_CODES.BAKLAVA,
        )
        assertEquals(
            1575.42,
            (glonassReport.errorsFor(glonassWrongFreq).single() as SignalError.UnknownCarrierFrequency)
                .reportedFrequencyMhz,
            0.001,
        )

        // 3. BeiDou B2a (1176.45 MHz) reporting GPS/Galileo "Q" instead of RINEX Table 15 D/P/X (#658 OEM bug)
        val beidouB2aWrongCode = SatelliteStatus(25, GnssType.BEIDOU, 32f, true, true, true, 55f, 180f).apply {
            hasCarrierFrequency = true
            carrierFrequencyHz = 1176450000.0
            hasCodeType = true
            codeType = "Q"
        }
        val bdsReport = SignalErrorUtils.detectErrors(
            listOf(beidouB2aWrongCode),
            Build.VERSION_CODES.CINNAMON_BUN,
        )
        val bdsMismatch = bdsReport.errorsFor(beidouB2aWrongCode).single() as SignalError.CodeTypeFrequencyMismatch
        assertEquals("B2a", bdsMismatch.carrierLabel)
        assertEquals("Q", bdsMismatch.reportedCodeType)
        assertEquals(listOf("D", "P", "X"), bdsMismatch.validCodeTypesForBand)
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
}
