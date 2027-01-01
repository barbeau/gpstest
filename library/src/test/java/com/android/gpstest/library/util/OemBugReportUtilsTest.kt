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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests verifying [OemBugReportUtils] manufacturer/sub-brand resolution and pre-filled issue
 * tracker URL generation across major Android OEMs.
 */
class OemBugReportUtilsTest {

    @Test
    fun resolvesAllMajorOemsAndSubBrandsCaseInsensitively() {
        val expectations = listOf(
            Triple("Google", "google", "Google"),
            Triple("samsung", "samsung", "Samsung"),
            Triple("Xiaomi", "Redmi", "Xiaomi"),
            Triple("Xiaomi", "POCO", "Xiaomi"),
            Triple("blackshark", "blackshark", "Xiaomi"),
            Triple("vivo", "vivo", "vivo"),
            Triple("vivo", "iQOO", "vivo"),
            Triple("OnePlus", "OnePlus", "OnePlus"),
            Triple("OPPO", "OPPO", "OPPO"),
            Triple("realme", "realme", "realme"),
            Triple("motorola", "motorola", "Motorola"),
            Triple("LENOVO", "motorola", "Motorola"),
            Triple("LENOVO", "Lenovo", "Lenovo"),
            Triple("Nothing", "Nothing", "Nothing"),
            Triple("Nothing", "CMF", "Nothing"),
            Triple("asus", "ASUS", "ASUS"),
            Triple("Sony", "Sony", "Sony"),
            Triple("HONOR", "HONOR", "HONOR"),
            Triple("HUAWEI", "HUAWEI", "Huawei"),
            Triple("Fairphone", "Fairphone", "Fairphone"),
            Triple("HMD Global", "Nokia", "HMD"),
            Triple("ZTE", "nubia", "ZTE"),
            Triple("nubia", "REDMAGIC", "ZTE"),
            Triple("SHARP", "SHARP", "Sharp"),
            Triple("TECNO", "TECNO", "TECNO"),
            Triple("Infinix", "Infinix", "Infinix"),
            Triple("itel", "itel", "itel"),
        )

        for ((mfr, brand, expectedOemName) in expectations) {
            val channel = OemBugReportUtils.resolveOemChannel(mfr, brand)
            assertEquals(
                "Unexpected OEM name for manufacturer=$mfr, brand=$brand",
                expectedOemName,
                channel.oemName,
            )
            assertNotNull(
                "Expected official web URL for $expectedOemName",
                channel.webUrl,
            )
            assertTrue(channel.webUrl!!.startsWith("https://"))
        }
    }

    @Test
    fun googleChannelBuildsPreFilledAndroidIssueTrackerUrl() {
        val google = OemBugReportUtils.resolveOemChannel("Google", "google")
        assertTrue(google.supportsGoogleIssuePrefill)

        val url = OemBugReportUtils.buildReportUrl(
            channel = google,
            issueTitle = "Google Pixel 9: GnssStatus signal error on IRNSS ID 10 (L5)",
            reportText = "GPSTest Signal API Data Error\nSatellite: IRNSS · ID 10",
        )
        assertNotNull(url)
        assertTrue(url!!.startsWith("https://issuetracker.google.com/issues/new?component=192708"))
        assertTrue(url.contains("&title=Google%20Pixel%209"))
        assertTrue(url.contains("&description=GPSTest%20Signal%20API%20Data%20Error"))
    }

    @Test
    fun samsungAndXiaomiIncludeOnDeviceFeedbackTargetsWithHttpsFallbacks() {
        val samsung = OemBugReportUtils.resolveOemChannel("samsung", "samsung")
        assertEquals("voc://view/errorReport", samsung.onDeviceDeepLinkUri)
        assertEquals("https://us.community.samsung.com/", samsung.webUrl)

        val xiaomi = OemBugReportUtils.resolveOemChannel("Xiaomi", "POCO")
        assertEquals(
            "com.miui.bugreport" to "com.miui.bugreport.ui.FeedbackActivity",
            xiaomi.onDeviceComponent,
        )
        assertEquals("https://new.c.mi.com/global/", xiaomi.webUrl)
    }

    @Test
    fun unlistedManufacturerFallsBackToCapitalizedGenericShareChannel() {
        val custom = OemBugReportUtils.resolveOemChannel("kyocera", "kyocera")
        assertEquals("Kyocera", custom.oemName)
        assertTrue(custom.guidanceUsesOemNameArg)
        assertFalse(custom.supportsGoogleIssuePrefill)
        assertNull(custom.webUrl)
        assertNull(OemBugReportUtils.buildReportUrl(custom, "Title", "Body"))

        val blank = OemBugReportUtils.resolveOemChannel("unknown", "")
        assertEquals("OEM", blank.oemName)
    }

    @Test
    fun formatSignalErrorReportIncludesManufacturerModelAndroidVersionIncrementalBuildAndGnssHw() {
        val report = OemBugReportUtils.formatSignalErrorReport(
            satValue = "IRNSS · ID 10",
            cfValue = "1176450000 Hz (1176.450 MHz → L5)",
            codeTypeValue = "\"D\"",
            gnssHardwareModelName = "MTK,MT6686,MTK_MNLD_14_1.00;",
            descriptions = listOf("Duplicate L5 carrier frequency" to "2 signals reported"),
            manufacturer = "vivo",
            model = "V2561",
            androidVersion = "17",
            sdkInt = 37,
            androidSoftwareBuild = "PD2408BF_EX_A_17.0.10.2.W30",
        )

        assertTrue(report.contains("Manufacturer: vivo"))
        assertTrue(report.contains("Model: V2561"))
        assertTrue(report.contains("Android version: 17 (API 37)"))
        assertTrue(report.contains("Android software build: PD2408BF_EX_A_17.0.10.2.W30"))
        assertTrue(report.contains("GNSS hardware model name: MTK,MT6686,MTK_MNLD_14_1.00;"))
        assertTrue(report.contains("Satellite: IRNSS · ID 10"))
        assertTrue(report.contains("Carrier frequency: 1176450000 Hz (1176.450 MHz → L5)"))
        assertTrue(report.contains("Code type: \"D\""))

        // When GNSS hardware model name is unavailable, report explicitly shows Unknown
        val unknownHwReport = OemBugReportUtils.formatSignalErrorReport(
            satValue = "GPS · ID 1",
            cfValue = "1575420000 Hz (1575.420 MHz → L1)",
            codeTypeValue = null,
            gnssHardwareModelName = "  ",
            descriptions = emptyList(),
            manufacturer = "Google",
            model = "Pixel 9",
            androidVersion = "16",
            sdkInt = 36,
            androidSoftwareBuild = "BP2A.250605.031",
        )
        assertTrue(unknownHwReport.contains("GNSS hardware model name: Unknown"))
    }
}
