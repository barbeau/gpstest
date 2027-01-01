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

import com.android.gpstest.library.util.CarrierFreqUtils.CF_UNKNOWN
import com.android.gpstest.library.util.CarrierFreqUtils.CF_UNSUPPORTED
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class CarrierFreqUtilsTest {

    @Test
    fun glonassG1aCdmaReturnsG1a() {
        // Exact G1a CDMA frequency per RINEX v4.01 (1600.995 MHz)
        assertEquals("G1a", CarrierFreqUtils.getGlonassCf(1600.995))

        // 32-bit float Hz -> double -> MHz path used by GnssStatus.getCarrierFrequencyHz()
        val floatConvertedMhz = MathUtils.toMhz(1600995000f.toDouble())
        assertEquals("G1a", CarrierFreqUtils.getGlonassCf(floatConvertedMhz))

        // Minor receiver reporting offsets within tolerance (50 kHz)
        assertEquals("G1a", CarrierFreqUtils.getGlonassCf(1600.965))
        assertEquals("G1a", CarrierFreqUtils.getGlonassCf(1601.025))
    }

    @Test
    fun glonass157542MhzReturnsUnknown() {
        // 1575.42 MHz is invalid/unknown for GLONASS (#659)
        assertEquals(CF_UNKNOWN, CarrierFreqUtils.getGlonassCf(1575.42))

        val floatConvertedMhz = MathUtils.toMhz(1575420000f.toDouble())
        assertEquals(CF_UNKNOWN, CarrierFreqUtils.getGlonassCf(floatConvertedMhz))
    }

    @Test
    fun glonassL1FdmaAllChannelsReturnL1() {
        // Standard GLONASS L1 FDMA channels k = -7..+6: f = 1602.0 + k * 0.5625 MHz
        // Includes k = -2 (1600.875 MHz) and k = -1 (1601.4375 MHz), which bracket G1a (1600.995)
        for (k in -7..6) {
            val channelMhz = 1602.0 + (k * 0.5625)
            assertEquals(
                "Expected L1 for GLONASS FDMA channel k=$k ($channelMhz MHz)",
                "L1",
                CarrierFreqUtils.getGlonassCf(channelMhz),
            )

            val channelHzFloat = (channelMhz * 1_000_000.0).toFloat()
            assertEquals(
                "Expected L1 for float-converted GLONASS FDMA channel k=$k",
                "L1",
                CarrierFreqUtils.getGlonassCf(MathUtils.toMhz(channelHzFloat.toDouble())),
            )
        }
    }

    @Test
    fun glonassG2aCdmaReturnsG2aWithoutSwallowingAdjacentL2FdmaChannels() {
        // Exact G2a CDMA frequency per RINEX v4.01 Table 11 (1248.06 MHz, #715)
        assertEquals("G2a", CarrierFreqUtils.getGlonassCf(1248.06))

        // 32-bit float Hz -> double -> MHz path used by GnssStatus.getCarrierFrequencyHz()
        val floatConvertedMhz = MathUtils.toMhz(1248060000f.toDouble())
        assertEquals("G2a", CarrierFreqUtils.getGlonassCf(floatConvertedMhz))

        // Minor receiver reporting offsets within 50 kHz tolerance
        assertEquals("G2a", CarrierFreqUtils.getGlonassCf(1248.03))
        assertEquals("G2a", CarrierFreqUtils.getGlonassCf(1248.09))
    }

    @Test
    fun glonassG3CdmaReturnsG3AndPreservesLegacyL3() {
        // Exact G3 CDMA frequency per RINEX v4.01 Table 11 (1202.025 MHz, #715)
        assertEquals("G3", CarrierFreqUtils.getGlonassCf(1202.025))

        val floatConvertedMhz = MathUtils.toMhz(1202025000f.toDouble())
        assertEquals("G3", CarrierFreqUtils.getGlonassCf(floatConvertedMhz))

        assertEquals("G3", CarrierFreqUtils.getGlonassCf(1201.035))
        assertEquals("G3", CarrierFreqUtils.getGlonassCf(1203.015))
        assertEquals(CF_UNKNOWN, CarrierFreqUtils.getGlonassCf(1204.5))
    }

    @Test
    fun glonassOtherBandsReturnExpectedLabels() {
        // L2 FDMA channels k = -7..+6: f = 1246.0 + k * 0.4375 MHz
        // Includes k = +4 (1247.75 MHz) and k = +5 (1248.1875 MHz), which bracket G2a (1248.06)
        for (k in -7..6) {
            val channelMhz = 1246.0 + (k * 0.4375)
            assertEquals(
                "Expected L2 for GLONASS FDMA channel k=$k ($channelMhz MHz)",
                "L2",
                CarrierFreqUtils.getGlonassCf(channelMhz),
            )

            val channelHzFloat = (channelMhz * 1_000_000.0).toFloat()
            assertEquals(
                "Expected L2 for float-converted GLONASS L2 FDMA channel k=$k",
                "L2",
                CarrierFreqUtils.getGlonassCf(MathUtils.toMhz(channelHzFloat.toDouble())),
            )
        }

        // Legacy L3 (1207.14 MHz) and L5
        assertEquals("L3", CarrierFreqUtils.getGlonassCf(1207.14))
        assertEquals("L5", CarrierFreqUtils.getGlonassCf(1176.45))

        // Out-of-band frequencies
        assertEquals(CF_UNKNOWN, CarrierFreqUtils.getGlonassCf(1597.0))
        assertEquals(CF_UNKNOWN, CarrierFreqUtils.getGlonassCf(1607.0))
        assertEquals(CF_UNKNOWN, CarrierFreqUtils.getGlonassCf(1241.0))
        assertEquals(CF_UNKNOWN, CarrierFreqUtils.getGlonassCf(1250.0))
        assertEquals(CF_UNKNOWN, CarrierFreqUtils.getGlonassCf(123.45))
    }

    @Test
    fun sbasSdcmReturnsL1AndL5() {
        val sdcmSvids = intArrayOf(125, 140, 141)
        for (svid in sdcmSvids) {
            assertEquals("L1", CarrierFreqUtils.getSbasCf(svid, 1575.42))
            assertEquals("L5", CarrierFreqUtils.getSbasCf(svid, 1176.45))
            assertEquals(CF_UNKNOWN, CarrierFreqUtils.getSbasCf(svid, 1234.56))
        }

        // Spot-check other SBAS constellations
        assertEquals("L1", CarrierFreqUtils.getSbasCf(121, 1575.42)) // EGNOS
        assertEquals("L5", CarrierFreqUtils.getSbasCf(121, 1176.45))
        assertEquals("L1", CarrierFreqUtils.getSbasCf(122, 1575.42)) // SouthPAN
        assertEquals("L1", CarrierFreqUtils.getSbasCf(129, 1575.42)) // MSAS
        assertEquals("L1", CarrierFreqUtils.getSbasCf(127, 1575.42)) // GAGAN
        assertEquals("L1", CarrierFreqUtils.getSbasCf(131, 1575.42)) // WAAS
        assertEquals("B1C", CarrierFreqUtils.getSbasCf(130, 1575.42)) // BDSBAS
        assertEquals("B2a", CarrierFreqUtils.getSbasCf(130, 1176.45))
    }

    @Test
    fun otherConstellationsAt157542MhzUnchanged() {
        assertEquals("L1", CarrierFreqUtils.getNavstarCF(1575.42))
        assertEquals("E1", CarrierFreqUtils.getGalileoCf(1575.42))
        assertEquals("B1C", CarrierFreqUtils.getBeidoucCf(1575.42))
        assertEquals("L1", CarrierFreqUtils.getQzssCf(1575.42))
        assertEquals("L1", CarrierFreqUtils.getIrnssCf(1575.42))
    }

    @Test
    fun isPrimaryCarrierRecognizesG1aAndRejectsL1C() {
        assertTrue(CarrierFreqUtils.isPrimaryCarrier("L1"))
        assertTrue(CarrierFreqUtils.isPrimaryCarrier("E1"))
        assertTrue(CarrierFreqUtils.isPrimaryCarrier("G1a"))
        assertTrue(CarrierFreqUtils.isPrimaryCarrier("B1I"))
        assertTrue(CarrierFreqUtils.isPrimaryCarrier("B1C"))

        assertFalse(CarrierFreqUtils.isPrimaryCarrier("L1-C"))
        assertFalse(CarrierFreqUtils.isPrimaryCarrier("G2a"))
        assertFalse(CarrierFreqUtils.isPrimaryCarrier("G3"))
        assertFalse(CarrierFreqUtils.isPrimaryCarrier("L2"))
        assertFalse(CarrierFreqUtils.isPrimaryCarrier("L3"))
        assertFalse(CarrierFreqUtils.isPrimaryCarrier("L4"))
        assertFalse(CarrierFreqUtils.isPrimaryCarrier("L5"))
        assertFalse(CarrierFreqUtils.isPrimaryCarrier("E5"))
        assertFalse(CarrierFreqUtils.isPrimaryCarrier("E5a"))
        assertFalse(CarrierFreqUtils.isPrimaryCarrier("E5b"))
        assertFalse(CarrierFreqUtils.isPrimaryCarrier("E6"))
        assertFalse(CarrierFreqUtils.isPrimaryCarrier("B2a"))
        assertFalse(CarrierFreqUtils.isPrimaryCarrier("B2b"))
        assertFalse(CarrierFreqUtils.isPrimaryCarrier("B3I"))
        assertFalse(CarrierFreqUtils.isPrimaryCarrier("L6"))
        assertFalse(CarrierFreqUtils.isPrimaryCarrier("S"))
        assertFalse(CarrierFreqUtils.isPrimaryCarrier(CF_UNKNOWN))
        assertFalse(CarrierFreqUtils.isPrimaryCarrier(CF_UNSUPPORTED))
        assertFalse(CarrierFreqUtils.isPrimaryCarrier(null))
    }

    @Test
    fun helpTextStringsUseG1aAndNeverL1C() {
        val resDir = listOf(File("src/main/res"), File("library/src/main/res"))
            .firstOrNull { it.isDirectory }
            ?: error("Missing library res directory from ${File(".").absolutePath}")

        val stringsFiles = resDir.listFiles()
            ?.filter { it.isDirectory && it.name.startsWith("values") }
            ?.map { File(it, "strings.xml") }
            ?.filter { it.isFile }
            .orEmpty()
        assertTrue("Expected strings.xml files under ${resDir.path}", stringsFiles.isNotEmpty())

        val factory = DocumentBuilderFactory.newInstance()
        var helpTextCount = 0
        for (file in stringsFiles) {
            val doc = factory.newDocumentBuilder().parse(file)
            val nodes = doc.getElementsByTagName("string")
            for (i in 0 until nodes.length) {
                val el = nodes.item(i) as Element
                if (el.getAttribute("name") == "help_text") {
                    helpTextCount++
                    val text = el.textContent
                    val dirName = file.parentFile?.name ?: "values"
                    assertFalse(
                        "$dirName/strings.xml help_text still references L1-C",
                        text.contains("L1-C"),
                    )
                    assertTrue(
                        "$dirName/strings.xml help_text should reference G1a",
                        text.contains("G1a"),
                    )
                }
            }
        }
        assertEquals(12, helpTextCount)
    }
}
