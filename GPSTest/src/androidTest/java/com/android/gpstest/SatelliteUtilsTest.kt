/*
 * Copyright (C) 2019 Sean J. Barbeau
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
package com.android.gpstest

import android.location.GnssMeasurement.ADR_STATE_CYCLE_SLIP
import android.location.GnssMeasurement.ADR_STATE_HALF_CYCLE_REPORTED
import android.location.GnssMeasurement.ADR_STATE_HALF_CYCLE_RESOLVED
import android.location.GnssMeasurement.ADR_STATE_RESET
import android.location.GnssMeasurement.ADR_STATE_UNKNOWN
import android.location.GnssMeasurement.ADR_STATE_VALID
import android.location.GnssStatus
import android.os.Build
import androidx.test.filters.SdkSuppress
import androidx.test.internal.runner.junit4.AndroidJUnit4ClassRunner
import com.android.gpstest.library.model.GnssType
import com.android.gpstest.library.model.SatelliteStatus
import com.android.gpstest.library.model.SbasType
import com.android.gpstest.library.util.CarrierFreqUtils
import com.android.gpstest.library.util.SatelliteUtil.toSatelliteStatus
import com.android.gpstest.library.util.SatelliteUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Test utilities used to manage GNSS satellites and signals
 */
@RunWith(AndroidJUnit4ClassRunner::class)
class SatelliteUtilsTest {

    /**
     * Test creating unique keys for satellites given a signal
     */
    @Test
    fun testCreateGnssSatelliteKey() {
        // GPS L1 - with CF
        val gpsL1 = SatelliteStatus(1,
                GnssType.NAVSTAR,
                30f,
                true,
                true,
                true,
                72f,
                25f);
        gpsL1.hasCarrierFrequency = true
        gpsL1.carrierFrequencyHz = 1575420000.0

        val gpsL1key = SatelliteUtils.createGnssSatelliteKey(gpsL1)
        assertEquals("1 NAVSTAR", gpsL1key)

        // GPS L1 - without CF
        val gpsL1NoCf = SatelliteStatus(1,
                GnssType.NAVSTAR,
                30f,
                true,
                true,
                true,
                72f,
                25f);

        val gpsL1NoCfkey = SatelliteUtils.createGnssSatelliteKey(gpsL1NoCf)
        assertEquals("1 NAVSTAR", gpsL1NoCfkey)

        // SBAS WAAS L1 - with CF
        val sbasWaasL1 = SatelliteStatus(1,
                GnssType.SBAS,
                30f,
                true,
                true,
                true,
                72f,
                25f);
        sbasWaasL1.hasCarrierFrequency = true
        sbasWaasL1.carrierFrequencyHz = 1575420000.0
        sbasWaasL1.sbasType = SbasType.WAAS

        val sbasWaasL1key = SatelliteUtils.createGnssSatelliteKey(sbasWaasL1)
        assertEquals("1 SBAS WAAS", sbasWaasL1key)

        // SBAS WAAS L1 - without CF
        val sbasWaasL1NoCf = SatelliteStatus(1,
                GnssType.SBAS,
                30f,
                true,
                true,
                true,
                72f,
                25f);
        sbasWaasL1NoCf.sbasType = SbasType.WAAS

        val sbasWaasL1NoCfkey = SatelliteUtils.createGnssSatelliteKey(sbasWaasL1NoCf)
        assertEquals("1 SBAS WAAS", sbasWaasL1NoCfkey)

        // SBAS SDCM L1 - without CF
        val sbasSdcm125L1 = SatelliteStatus(125,
                GnssType.SBAS,
                30f,
                true,
                true,
                true,
                72f,
                25f);
        sbasSdcm125L1.sbasType = SbasType.SDCM

        val sbasSdcmL1key = SatelliteUtils.createGnssSatelliteKey(sbasSdcm125L1)
        assertEquals("125 SBAS SDCM", sbasSdcmL1key)

        // SBAS SDCM L1 - with CF
        val sbasSdcm125L1WithCf = SatelliteStatus(125,
                GnssType.SBAS,
                30f,
                true,
                true,
                true,
                72f,
                25f);
        sbasSdcm125L1WithCf.hasCarrierFrequency = true
        sbasSdcm125L1WithCf.carrierFrequencyHz = 1575420000.0
        sbasSdcm125L1WithCf.sbasType = SbasType.SDCM

        val sbasSdcm125L1WithCfkey = SatelliteUtils.createGnssSatelliteKey(sbasSdcm125L1WithCf)
        assertEquals("125 SBAS SDCM", sbasSdcm125L1WithCfkey)
    }

    /**
     * Test creating unique keys for signals
     */
    @Test
    fun testCreateGnssStatusKey() {
        // GPS L1 - with CF
        val gpsL1 = SatelliteStatus(1,
                GnssType.NAVSTAR,
                30f,
                true,
                true,
                true,
                72f,
                25f);
        gpsL1.hasCarrierFrequency = true
        gpsL1.carrierFrequencyHz = 1575420000.0

        val gpsL1key = SatelliteUtils.createGnssStatusKey(gpsL1)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            assertEquals("1 NAVSTAR L1", gpsL1key)
        } else {
            assertEquals("1 NAVSTAR unsupported", gpsL1key)
        }

        // GPS L1 - with CF
        val gpsL1NoCf = SatelliteStatus(1,
                GnssType.NAVSTAR,
                30f,
                true,
                true,
                true,
                72f,
                25f);

        val gpsL1NoCfkey = SatelliteUtils.createGnssStatusKey(gpsL1NoCf)
        assertEquals("1 NAVSTAR unsupported", gpsL1NoCfkey)

        // GPS with bad CF
        val gpsBadCf = SatelliteStatus(1,
                GnssType.NAVSTAR,
                30f,
                true,
                true,
                true,
                72f,
                25f);
        gpsBadCf.hasCarrierFrequency = true
        gpsBadCf.carrierFrequencyHz = 9999999.0

        val gpsBadCfKey = SatelliteUtils.createGnssStatusKey(gpsBadCf)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            assertEquals("1 NAVSTAR unknown", gpsBadCfKey)
        } else {
            assertEquals("1 NAVSTAR unsupported", gpsBadCfKey)
        }

        // GPS L1C - with CF and codeType
        val gpsL1cStatus = gpsL1c(1, true, "L")
        val gpsL1cKey = SatelliteUtils.createGnssStatusKey(gpsL1cStatus)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
            assertEquals("1 NAVSTAR L1C", gpsL1cKey)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            assertEquals("1 NAVSTAR L1", gpsL1cKey)
        } else {
            assertEquals("1 NAVSTAR unsupported", gpsL1cKey)
        }
    }

    /**
     * Test converting a platform [GnssStatus] built via the API 30+ 12-argument Builder to
     * [SatelliteStatus] objects without invoking API 37+ methods on pre-37 devices
     */
    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
    fun testGnssStatusToSatelliteStatusApi30Builder() {
        val gnssStatus = GnssStatus.Builder()
            .addSatellite(
                GnssStatus.CONSTELLATION_GPS,
                1,
                32.0f,
                45.0f,
                180.0f,
                true,
                true,
                true,
                true,
                1575420000f,
                true,
                28.0f
            )
            .build()

        val statuses = gnssStatus.toSatelliteStatus()
        assertEquals(1, statuses.size)
        assertEquals(GnssType.NAVSTAR, statuses[0].gnssType)
        assertTrue(statuses[0].hasCarrierFrequency)
        assertTrue(statuses[0].hasBasebandCn0DbHz)
        assertFalse(statuses[0].hasCodeType)
        assertEquals("L1", CarrierFreqUtils.getCarrierFrequencyLabel(statuses[0]))
    }

    /**
     * Test converting a platform [GnssStatus] built via the API 37+ 18-argument Builder with L1
     * ("C") and L1C ("L") code types to [SatelliteStatus] objects (#690)
     */
    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN)
    fun testGnssStatusToSatelliteStatusApi37CodeType() {
        val gnssStatus = GnssStatus.Builder()
            .addSatellite(
                GnssStatus.CONSTELLATION_GPS,
                1,
                33.0f,
                45.0f,
                180.0f,
                true,
                true,
                true,
                true,
                1575420000f,
                true,
                29.0f,
                true,
                "C",
                false,
                0L,
                false,
                0.0
            )
            .addSatellite(
                GnssStatus.CONSTELLATION_GPS,
                1,
                31.0f,
                45.0f,
                180.0f,
                true,
                true,
                true,
                true,
                1575420000f,
                true,
                27.0f,
                true,
                "L",
                false,
                0L,
                false,
                0.0
            )
            .build()

        val statuses = gnssStatus.toSatelliteStatus()
        assertEquals(2, statuses.size)
        assertTrue(statuses[0].hasCodeType)
        assertEquals("C", statuses[0].codeType)
        assertEquals("L1", CarrierFreqUtils.getCarrierFrequencyLabel(statuses[0]))
        assertTrue(statuses[1].hasCodeType)
        assertEquals("L", statuses[1].codeType)
        assertEquals("L1C", CarrierFreqUtils.getCarrierFrequencyLabel(statuses[1]))
    }

    /**
     * Test converting a platform [GnssStatus] built via the API 37+ 18-argument Builder for NavIC
     * ID 10 (NVS-01) when the HAL reports 1176.45 MHz for both L5 SPS ("A") and L1 Data ("D"),
     * while preserving genuine L5 (B+C) ("X") at 1176.45 MHz as L5 (#889)
     */
    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN)
    fun testGnssStatusToSatelliteStatusApi37NavicCodeTypeDisambiguation() {
        val gnssStatus = GnssStatus.Builder()
            .addSatellite(
                GnssStatus.CONSTELLATION_IRNSS,
                10,
                31.0f,
                58.0f,
                150.0f,
                true,
                true,
                true,
                true,
                1176450000f,
                true,
                28.0f,
                true,
                "A",
                false,
                0L,
                false,
                0.0
            )
            .addSatellite(
                GnssStatus.CONSTELLATION_IRNSS,
                10,
                34.0f,
                58.0f,
                150.0f,
                true,
                true,
                true,
                true,
                1176450000f,
                true,
                31.0f,
                true,
                "D",
                false,
                0L,
                false,
                0.0
            )
            .addSatellite(
                GnssStatus.CONSTELLATION_IRNSS,
                10,
                30.0f,
                58.0f,
                150.0f,
                true,
                true,
                false,
                true,
                1176450000f,
                true,
                27.0f,
                true,
                "X",
                false,
                0L,
                false,
                0.0
            )
            .build()

        val statuses = gnssStatus.toSatelliteStatus()
        assertEquals(3, statuses.size)
        assertEquals("L5", CarrierFreqUtils.getCarrierFrequencyLabel(statuses[0]))
        assertEquals("L1", CarrierFreqUtils.getCarrierFrequencyLabel(statuses[1]))
        assertEquals("L5", CarrierFreqUtils.getCarrierFrequencyLabel(statuses[2]))
        assertEquals(1176450000f.toDouble(), statuses[1].carrierFrequencyHz, 0.0)
    }

    /**
     * Test checking support for accumulated delta range state
     */
    @Test
    fun testAccumulatedDeltaRangeStateSupport() {
        // Valid states
        var adrState = ADR_STATE_VALID
        assertTrue(SatelliteUtils.isAccumulatedDeltaRangeStateValid(adrState))

        adrState = ADR_STATE_VALID or ADR_STATE_HALF_CYCLE_REPORTED
        assertTrue(SatelliteUtils.isAccumulatedDeltaRangeStateValid(adrState))

        adrState = ADR_STATE_VALID or ADR_STATE_HALF_CYCLE_RESOLVED
        assertTrue(SatelliteUtils.isAccumulatedDeltaRangeStateValid(adrState))

        adrState = ADR_STATE_VALID or ADR_STATE_HALF_CYCLE_REPORTED or ADR_STATE_RESET
        assertTrue(SatelliteUtils.isAccumulatedDeltaRangeStateValid(adrState))

        adrState = ADR_STATE_VALID or ADR_STATE_HALF_CYCLE_REPORTED or ADR_STATE_HALF_CYCLE_RESOLVED
        assertTrue(SatelliteUtils.isAccumulatedDeltaRangeStateValid(adrState))

        adrState = ADR_STATE_VALID or ADR_STATE_HALF_CYCLE_REPORTED or ADR_STATE_HALF_CYCLE_RESOLVED or ADR_STATE_CYCLE_SLIP
        assertTrue(SatelliteUtils.isAccumulatedDeltaRangeStateValid(adrState))

        // Invalid states
        adrState = ADR_STATE_UNKNOWN
        assertFalse(SatelliteUtils.isAccumulatedDeltaRangeStateValid(adrState))

        adrState = ADR_STATE_HALF_CYCLE_REPORTED
        assertFalse(SatelliteUtils.isAccumulatedDeltaRangeStateValid(adrState))

        adrState = ADR_STATE_CYCLE_SLIP
        assertFalse(SatelliteUtils.isAccumulatedDeltaRangeStateValid(adrState))

        adrState = ADR_STATE_RESET
        assertFalse(SatelliteUtils.isAccumulatedDeltaRangeStateValid(adrState))

        adrState = ADR_STATE_CYCLE_SLIP or ADR_STATE_HALF_CYCLE_REPORTED
        assertFalse(SatelliteUtils.isAccumulatedDeltaRangeStateValid(adrState))

        adrState = ADR_STATE_CYCLE_SLIP or ADR_STATE_HALF_CYCLE_REPORTED or ADR_STATE_RESET
        assertFalse(SatelliteUtils.isAccumulatedDeltaRangeStateValid(adrState))
    }
}