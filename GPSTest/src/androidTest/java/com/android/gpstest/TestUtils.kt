/*
 * Copyright (C) 2019 Sean J. Barbeau (sjbarbeau@gmail.com)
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

import com.android.gpstest.library.model.GnssType
import com.android.gpstest.library.model.SatelliteStatus
import com.android.gpstest.library.model.SatelliteStatus.Companion.NO_DATA
import com.android.gpstest.library.model.SbasType

/**
 * Returns a status for a GPS NAVSTAR L1 signal
 */
fun gpsL1(id: Int, usedInFix: Boolean): SatelliteStatus {
    val gpsL1 = SatelliteStatus(id,
            GnssType.NAVSTAR,
            30f,
            true,
            true,
            usedInFix,
            72f,
            25f);
    gpsL1.hasCarrierFrequency = true
    gpsL1.carrierFrequencyHz = 1575420000.0
    return gpsL1
}

/**
 * Returns a status for a GPS NAVSTAR L1C signal (1575.42 MHz with codeType "L", "S", or "X")
 */
fun gpsL1c(id: Int, usedInFix: Boolean, codeType: String = "L"): SatelliteStatus {
    val gpsL1c = SatelliteStatus(
        id,
        GnssType.NAVSTAR,
        30f,
        true,
        true,
        usedInFix,
        72f,
        25f
    )
    gpsL1c.hasCarrierFrequency = true
    gpsL1c.carrierFrequencyHz = 1575420000.0
    gpsL1c.hasCodeType = true
    gpsL1c.codeType = codeType
    return gpsL1c
}

/**
 * Returns a status for a GPS NAVSTAR L1 signal, but with no C/N0 data
 */
fun gpsL1NoSignal(id: Int): SatelliteStatus {
    val gpsL1 = SatelliteStatus(id,
            GnssType.NAVSTAR,
            NO_DATA,
            false,
            false,
            false,
            NO_DATA,
            NO_DATA);
    gpsL1.hasCarrierFrequency = true
    gpsL1.carrierFrequencyHz = 1575420000.0
    return gpsL1
}

/**
 * Returns a status for a GPS NAVSTAR L2 signal
 */
fun gpsL2(): SatelliteStatus {
    val gpsL2 = SatelliteStatus(1,
            GnssType.NAVSTAR,
            30f,
            true,
            true,
            true,
            72f,
            25f);
    gpsL2.hasCarrierFrequency = true
    gpsL2.carrierFrequencyHz = 1227600000.0
    return gpsL2
}

/**
 * Returns a status for a GPS NAVSTAR L3 signal
 */
fun gpsL3(): SatelliteStatus {
    val gpsL3 = SatelliteStatus(1,
            GnssType.NAVSTAR,
            30f,
            true,
            true,
            true,
            72f,
            25f);
    gpsL3.hasCarrierFrequency = true
    gpsL3.carrierFrequencyHz = 1381050000.0
    return gpsL3
}

/**
 * Returns a status for a GPS NAVSTAR L4 signal
 */
fun gpsL4(): SatelliteStatus {
    val gpsL4 = SatelliteStatus(1,
            GnssType.NAVSTAR,
            30f,
            true,
            true,
            true,
            72f,
            25f);
    gpsL4.hasCarrierFrequency = true
    gpsL4.carrierFrequencyHz = 1379913000.0
    return gpsL4
}

/**
 * Returns a status for a GPS NAVSTAR L5 signal
 */
fun gpsL5(id: Int, usedInFix: Boolean): SatelliteStatus {
    val gpsL5 = SatelliteStatus(id,
            GnssType.NAVSTAR,
            30f,
            true,
            true,
            usedInFix,
            72f,
            25f);
    gpsL5.hasCarrierFrequency = true
    gpsL5.carrierFrequencyHz = 1176450000.0
    return gpsL5
}

/**
 * Returns a status for a GLONASS L1 FDMA signal - one frequency
 */
fun glonassL1variant1(): SatelliteStatus {
    val glonassL1variant1 = SatelliteStatus(1,
            GnssType.GLONASS,
            30f,
            true,
            true,
            true,
            72f,
            25f);
    glonassL1variant1.hasCarrierFrequency = true
    glonassL1variant1.carrierFrequencyHz = 1598062500.0
    return glonassL1variant1
}

/**
 * Returns a status for a GLONASS L1 FDMA signal - second frequency
 */
fun glonassL1variant2(): SatelliteStatus {
    val glonassL1variant2 = SatelliteStatus(1,
            GnssType.GLONASS,
            30f,
            true,
            true,
            true,
            72f,
            25f);
    glonassL1variant2.hasCarrierFrequency = true
    glonassL1variant2.carrierFrequencyHz = 1605375000.0
    return glonassL1variant2
}

/**
 * Returns a status for a GLONASS L2 signal - one frequency
 */
fun glonassL2variant1(): SatelliteStatus {
    val glonassL2 = SatelliteStatus(1,
            GnssType.GLONASS,
            30f,
            true,
            true,
            true,
            72f,
            25f);
    glonassL2.hasCarrierFrequency = true
    glonassL2.carrierFrequencyHz = 1242937500.0
    return glonassL2
}

/**
 * Returns a status for a GLONASS L2 signal - second frequency
 */
fun glonassL2variant2(): SatelliteStatus {
    val glonassL2variant2 = SatelliteStatus(1,
            GnssType.GLONASS,
            30f,
            true,
            true,
            true,
            72f,
            25f);
    glonassL2variant2.hasCarrierFrequency = true
    glonassL2variant2.carrierFrequencyHz = 1248625000.0
    return glonassL2variant2
}

/**
 * Returns a status for a GLONASS L3 signal
 */
fun glonassL3(): SatelliteStatus {
    val glonassL3 = SatelliteStatus(1,
            GnssType.GLONASS,
            30f,
            true,
            true,
            true,
            72f,
            25f);
    glonassL3.hasCarrierFrequency = true
    glonassL3.carrierFrequencyHz = 1207140000.0
    return glonassL3
}

/**
 * Returns a status for a GLONASS L5 signal
 */
fun glonassL5(): SatelliteStatus {
    val glonassL5 = SatelliteStatus(1,
            GnssType.GLONASS,
            30f,
            true,
            true,
            true,
            72f,
            25f);
    glonassL5.hasCarrierFrequency = true
    glonassL5.carrierFrequencyHz = 1176450000.0
    return glonassL5
}

/**
 * Returns a status for a GLONASS L1 FDMA signal - channel k = -2 (1600.875 MHz, adjacent to G1a)
 */
fun glonassL1variant3(): SatelliteStatus {
    val glonassL1variant3 = SatelliteStatus(1,
            GnssType.GLONASS,
            30f,
            true,
            true,
            true,
            72f,
            25f)
    glonassL1variant3.hasCarrierFrequency = true
    glonassL1variant3.carrierFrequencyHz = 1600875000.0
    return glonassL1variant3
}

/**
 * Returns a status for a GLONASS L1 FDMA signal - channel k = -1 (1601.4375 MHz, adjacent to G1a)
 */
fun glonassL1variant4(): SatelliteStatus {
    val glonassL1variant4 = SatelliteStatus(1,
            GnssType.GLONASS,
            30f,
            true,
            true,
            true,
            72f,
            25f)
    glonassL1variant4.hasCarrierFrequency = true
    glonassL1variant4.carrierFrequencyHz = 1601437500.0
    return glonassL1variant4
}

/**
 * Returns a status for a GLONASS G1a (L1 CDMA) signal (1600.995 MHz per RINEX v4.01)
 */
fun glonassL1Cdma(): SatelliteStatus {
    val glonassL1Cdma = SatelliteStatus(1,
            GnssType.GLONASS,
            30f,
            true,
            true,
            true,
            72f,
            25f)
    glonassL1Cdma.hasCarrierFrequency = true
    glonassL1Cdma.carrierFrequencyHz = 1600995000.0
    return glonassL1Cdma
}

/**
 * Returns a status for a GLONASS L2 FDMA signal - channel k = +4 (1247.75 MHz, adjacent to G2a)
 */
fun glonassL2variant3(): SatelliteStatus {
    val glonassL2variant3 = SatelliteStatus(1,
            GnssType.GLONASS,
            30f,
            true,
            true,
            true,
            72f,
            25f)
    glonassL2variant3.hasCarrierFrequency = true
    glonassL2variant3.carrierFrequencyHz = 1247750000.0
    return glonassL2variant3
}

/**
 * Returns a status for a GLONASS L2 FDMA signal - channel k = +5 (1248.1875 MHz, adjacent to G2a)
 */
fun glonassL2variant4(): SatelliteStatus {
    val glonassL2variant4 = SatelliteStatus(1,
            GnssType.GLONASS,
            30f,
            true,
            true,
            true,
            72f,
            25f)
    glonassL2variant4.hasCarrierFrequency = true
    glonassL2variant4.carrierFrequencyHz = 1248187500.0
    return glonassL2variant4
}

/**
 * Returns a status for a GLONASS G2a (L2 CDMA) signal (1248.06 MHz per RINEX v4.01)
 */
fun glonassL2Cdma(): SatelliteStatus {
    val glonassL2Cdma = SatelliteStatus(1,
            GnssType.GLONASS,
            30f,
            true,
            true,
            true,
            72f,
            25f)
    glonassL2Cdma.hasCarrierFrequency = true
    glonassL2Cdma.carrierFrequencyHz = 1248060000.0
    return glonassL2Cdma
}

/**
 * Returns a status for a GLONASS G3 (L3 CDMA) signal (1202.025 MHz per RINEX v4.01)
 */
fun glonassL3Cdma(): SatelliteStatus {
    val glonassL3Cdma = SatelliteStatus(1,
            GnssType.GLONASS,
            30f,
            true,
            true,
            true,
            72f,
            25f)
    glonassL3Cdma.hasCarrierFrequency = true
    glonassL3Cdma.carrierFrequencyHz = 1202025000.0
    return glonassL3Cdma
}

/**
 * Returns a status for an invalid/unknown GLONASS signal reported at 1575.42 MHz (#659)
 */
fun glonassInvalidL1(): SatelliteStatus {
    val glonassInvalidL1 = SatelliteStatus(1,
            GnssType.GLONASS,
            30f,
            true,
            true,
            true,
            72f,
            25f)
    glonassInvalidL1.hasCarrierFrequency = true
    glonassInvalidL1.carrierFrequencyHz = 1575420000.0
    return glonassInvalidL1
}

/**
 * Returns a status for a Galileo E1 signal
 */
fun galileoE1(id: Int, usedInFix: Boolean): SatelliteStatus {
    val galileoE1 = SatelliteStatus(id,
            GnssType.GALILEO,
            30f,
            true,
            true,
            usedInFix,
            72f,
            25f);
    galileoE1.hasCarrierFrequency = true
    galileoE1.carrierFrequencyHz = 1575420000.0
    return galileoE1
}

/**
 * Returns a status for a Galileo E5 signal
 */
fun galileoE5(id: Int, usedInFix: Boolean): SatelliteStatus {
    val galileoE5 = SatelliteStatus(id,
            GnssType.GALILEO,
            30f,
            true,
            true,
            usedInFix,
            72f,
            25f);
    galileoE5.hasCarrierFrequency = true
    galileoE5.carrierFrequencyHz = 1191795000.0
    return galileoE5
}

/**
 * Returns a status for a Galileo E5a signal
 */
fun galileoE5a(id: Int, usedInFix: Boolean): SatelliteStatus {
    val galileoE5a = SatelliteStatus(id,
            GnssType.GALILEO,
            30f,
            true,
            true,
            usedInFix,
            72f,
            25f);
    galileoE5a.hasCarrierFrequency = true
    galileoE5a.carrierFrequencyHz = 1176450000.0
    return galileoE5a
}

/**
 * Returns a status for a Galileo E5b signal
 */
fun galileoE5b(id: Int, usedInFix: Boolean): SatelliteStatus {
    val galileoE5b = SatelliteStatus(id,
            GnssType.GALILEO,
            30f,
            true,
            true,
            usedInFix,
            72f,
            25f);
    galileoE5b.hasCarrierFrequency = true
    galileoE5b.carrierFrequencyHz = 1207140000.0
    return galileoE5b
}

/**
 * Returns a status for a Galileo E6 signal
 */
fun galileoE6(id: Int, usedInFix: Boolean): SatelliteStatus {
    val galileoE6 = SatelliteStatus(id,
            GnssType.GALILEO,
            30f,
            true,
            true,
            usedInFix,
            72f,
            25f);
    galileoE6.hasCarrierFrequency = true
    galileoE6.carrierFrequencyHz = 1278750000.0
    return galileoE6
}

/**
 * Returns a status for a WAAS 131 L1 signal
 */
fun waas_131L1(usedInFix: Boolean): SatelliteStatus {
    val waas_131L1 = SatelliteStatus(131,
            GnssType.SBAS,
            30f,
            true,
            true,
            usedInFix,
            72f,
            25f);
    waas_131L1.hasCarrierFrequency = true
    waas_131L1.carrierFrequencyHz = 1575420000.0
    waas_131L1.sbasType = SbasType.WAAS
    return waas_131L1
}

/**
 * Returns a status for a WAAS 131 L5 signal
 */
fun waas_131L5(usedInFix: Boolean): SatelliteStatus {
    val waas_131L5 = SatelliteStatus(131,
            GnssType.SBAS,
            30f,
            true,
            true,
            usedInFix,
            72f,
            25f);
    waas_131L5.hasCarrierFrequency = true
    waas_131L5.carrierFrequencyHz = 1176450000.0
    waas_131L5.sbasType = SbasType.WAAS
    return waas_131L5
}

/**
 * Returns a status for a WAAS 133 L1 signal
 */
fun waas_133L1(usedInFix: Boolean): SatelliteStatus {
    val waas_133L1 = SatelliteStatus(133,
            GnssType.SBAS,
            30f,
            true,
            true,
            usedInFix,
            72f,
            25f);
    waas_133L1.hasCarrierFrequency = true
    waas_133L1.carrierFrequencyHz = 1575420000.0
    waas_133L1.sbasType = SbasType.WAAS
    return waas_133L1
}

/**
 * Returns a status for a WAAS 133 L5 signal
 */
fun waas_133L5(usedInFix: Boolean): SatelliteStatus {
    val waas_133L5 = SatelliteStatus(133,
            GnssType.SBAS,
            30f,
            true,
            true,
            usedInFix,
            72f,
            25f);
    waas_133L5.hasCarrierFrequency = true
    waas_133L5.carrierFrequencyHz = 1176450000.0
    waas_133L5.sbasType = SbasType.WAAS
    return waas_133L5
}

/**
 * Returns a status for a WAAS Galaxy 15 ID 135 L1 signal
 */
fun galaxy15_135L1(usedInFix: Boolean): SatelliteStatus {
    val galaxy15_135L1 = SatelliteStatus(135,
            GnssType.SBAS,
            30f,
            true,
            true,
            usedInFix,
            72f,
            25f);
    galaxy15_135L1.hasCarrierFrequency = true
    galaxy15_135L1.carrierFrequencyHz = 1575420000.0
    galaxy15_135L1.sbasType = SbasType.WAAS
    return galaxy15_135L1
}

/**
 * Returns a status for a WAAS Galaxy 15 ID 135 L5 signal
 */
fun galaxy15_135L5(usedInFix: Boolean): SatelliteStatus {
    val galaxy15_135L5 = SatelliteStatus(135,
            GnssType.SBAS,
            30f,
            true,
            true,
            usedInFix,
            72f,
            25f);
    galaxy15_135L5.hasCarrierFrequency = true
    galaxy15_135L5.carrierFrequencyHz = 1176450000.0
    galaxy15_135L5.sbasType = SbasType.WAAS
    return galaxy15_135L5
}