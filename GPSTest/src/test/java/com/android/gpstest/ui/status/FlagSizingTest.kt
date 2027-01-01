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
package com.android.gpstest.ui.status

import android.app.Application
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Bundle
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.content.res.AppCompatResources
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.gpstest.R
import com.android.gpstest.library.model.GnssType
import com.android.gpstest.library.model.SatelliteStatus
import com.android.gpstest.library.model.SbasType
import com.android.gpstest.library.util.ColorTheme
import com.android.gpstest.library.util.FlagBitmapCache
import com.android.gpstest.ui.theme.AppTheme
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.emptyFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/**
 * Verifies that all GNSS and SBAS flags render at identical pixel dimensions and reuse cached
 * bitmaps across all standard and intermediate screen densities (including `xxxhdpi` devices such
 * as the Samsung Galaxy S24 Ultra), in both Compose (`StatusScreen`, `GroupedStatusList`) and XML
 * (`gps_sky_legend_card.xml`).
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxxhdpi", application = Application::class)
class FlagSizingTest {

    private var previousGraphicsTargetSdk: Int? = null

    /**
     * Match real Android `ActivityThread.handleBindApplication()`, which sets
     * `android.graphics.Compatibility.setTargetSdkVersion(targetSdkVersion)` so `ImageDecoder`
     * follows Android 9+ (`targetSdk >= P`) density behavior (not upscaling `xxhdpi` bitmaps on
     * `xxxhdpi` displays).
     */
    @Before
    fun setUpGraphicsTargetSdk() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val targetSdk = app.applicationInfo.targetSdkVersion
        assertTrue("Expected manifest targetSdkVersion >= 28, got $targetSdk", targetSdk >= 28)
        val compatClass = Class.forName("android.graphics.Compatibility")
        previousGraphicsTargetSdk = compatClass.getDeclaredMethod("getTargetSdkVersion")
            .invoke(null) as Int
        compatClass.getDeclaredMethod("setTargetSdkVersion", Int::class.javaPrimitiveType)
            .invoke(null, targetSdk)
    }

    @After
    fun restoreGraphicsTargetSdk() {
        val prev = previousGraphicsTargetSdk ?: return
        Class.forName("android.graphics.Compatibility")
            .getDeclaredMethod("setTargetSdkVersion", Int::class.javaPrimitiveType)
            .invoke(null, prev)
    }

    class HostActivity : AppCompatActivity() {
        override fun onCreate(savedInstanceState: Bundle?) {
            setTheme(R.style.AppTheme)
            super.onCreate(savedInstanceState)
        }
    }

    private val allFlagIds = listOf(
        "usa" to R.drawable.ic_flag_usa,
        "russia" to R.drawable.ic_flag_russia,
        "eu" to R.drawable.ic_flag_european_union,
        "china" to R.drawable.ic_flag_china,
        "japan" to R.drawable.ic_flag_japan,
        "india" to R.drawable.ic_flag_india,
        "icao" to R.drawable.ic_flag_icao,
        "southpan" to R.drawable.ic_flag_southpan,
        "south_korea" to R.drawable.ic_flag_south_korea,
        "pakistan" to R.drawable.ic_flag_pakistan,
        "african_union" to R.drawable.ic_flag_african_union,
        "algeria" to R.drawable.ic_flag_algeria,
        "united_kingdom" to R.drawable.ic_flag_united_kingdom,
    )

    private fun sampleGnss(): List<SatelliteStatus> = listOf(
        gnss(1, GnssType.NAVSTAR, 1575420000.0, 26.1f, 45f, 120f, used = true),
        gnss(3, GnssType.NAVSTAR, 1176450000.0, 28.6f, 45f, 120f, used = true),
        gnss(14, GnssType.GLONASS, 1602000000.0, 24.8f, 52f, 210f, used = true),
        gnss(23, GnssType.GLONASS, 1602000000.0, 31.6f, 64f, 145f, used = true),
        gnss(2, GnssType.GALILEO, 1575420000.0, 27.0f, 61f, 88f, used = true),
        gnss(2, GnssType.GALILEO, 1176450000.0, 31.1f, 61f, 88f, used = true),
        gnss(11, GnssType.BEIDOU, 1561098000.0, 28.5f, 38f, 305f, used = true),
        gnss(11, GnssType.BEIDOU, 1575420000.0, 21.2f, 38f, 305f, used = false),
        gnss(193, GnssType.QZSS, 1575420000.0, 31.2f, 70f, 165f, used = true),
        gnss(4, GnssType.IRNSS, 1176450000.0, 29.4f, 49f, 195f, used = false),
    )

    private fun sampleSbas(): List<SatelliteStatus> = listOf(
        sbas(131, SbasType.WAAS, 30.0f, 40f, 180f),
        sbas(123, SbasType.EGNOS, 29.0f, 35f, 160f),
        sbas(127, SbasType.GAGAN, 28.0f, 50f, 170f),
        sbas(129, SbasType.MSAS, 31.0f, 48f, 190f),
        sbas(125, SbasType.SDCM, 27.0f, 30f, 150f),
        sbas(130, SbasType.SNAS, 26.5f, 44f, 200f),
        sbas(138, SbasType.SACCSA, 25.0f, 33f, 210f),
        sbas(122, SbasType.SOUTHPAN, 32.0f, 55f, 140f),
        sbas(134, SbasType.KASS, 30.5f, 52f, 175f),
        sbas(145, SbasType.PAK_SBAS, 28.5f, 41f, 205f),
        sbas(120, SbasType.ANGA, 29.5f, 47f, 165f),
        sbas(148, SbasType.A_SBAS, 27.5f, 39f, 185f),
        sbas(158, SbasType.UK_SBAS, 31.5f, 43f, 195f),
    )

    private fun gnss(
        svid: Int,
        type: GnssType,
        freqHz: Double,
        cn0: Float,
        elev: Float,
        azim: Float,
        used: Boolean
    ): SatelliteStatus = SatelliteStatus(svid, type, cn0, true, true, used, elev, azim).apply {
        hasCarrierFrequency = true
        carrierFrequencyHz = freqHz
    }

    private fun sbas(
        svid: Int,
        type: SbasType,
        cn0: Float,
        elev: Float,
        azim: Float
    ): SatelliteStatus = SatelliteStatus(svid, GnssType.SBAS, cn0, true, true, false, elev, azim).apply {
        sbasType = type
        hasCarrierFrequency = true
        carrierFrequencyHz = 1575420000.0
    }

    @Test
    fun allFlagsRenderAtIdenticalSizeAndCacheAcrossDensities() {
        val baseContext = ApplicationProvider.getApplicationContext<Application>()
        val densitiesDpi = listOf(160, 240, 320, 420, 480, 560, 640)

        for (dpi in densitiesDpi) {
            val config = Configuration(baseContext.resources.configuration).apply {
                densityDpi = dpi
            }
            val densityContext = baseContext.createConfigurationContext(config)
            val density = densityContext.resources.displayMetrics.density
            val expectedWidthPx = (FlagBitmapCache.FLAG_WIDTH_DP * density).roundToInt()
            val expectedHeightPx = (FlagBitmapCache.FLAG_HEIGHT_DP * density).roundToInt()

            val intrinsicSizes = mutableSetOf<Pair<Int, Int>>()
            for ((name, resId) in allFlagIds) {
                val drawable = requireNotNull(AppCompatResources.getDrawable(densityContext, resId))
                intrinsicSizes.add(drawable.intrinsicWidth to drawable.intrinsicHeight)

                val bmp1 = FlagBitmapCache.getBitmap(densityContext, resId, expectedWidthPx, expectedHeightPx)
                val bmp2 = FlagBitmapCache.getBitmap(densityContext, resId, expectedWidthPx, expectedHeightPx)
                assertSame("Expected cached Bitmap reuse for $name at ${dpi}dpi", bmp1, bmp2)
                assertEquals("Width mismatch for $name at ${dpi}dpi", expectedWidthPx, bmp1.width)
                assertEquals("Height mismatch for $name at ${dpi}dpi", expectedHeightPx, bmp1.height)

                val distinctColors = mutableSetOf<Int>()
                for (y in 0 until bmp1.height) {
                    for (x in 0 until bmp1.width) {
                        val px = bmp1.getPixel(x, y)
                        // Skia premultiplied SRC_OVER blending of anti-aliased paths over an opaque base can round 255 to 254
                        assertTrue(
                            "Flag pixel should be opaque for $name, got alpha=${Color.alpha(px)}",
                            Color.alpha(px) >= 254
                        )
                        distinctColors.add(px)
                    }
                }
                assertTrue(
                    "Expected multi-color vector artwork for $name at ${dpi}dpi, got ${distinctColors.size}",
                    distinctColors.size >= 2
                )
            }
            assertEquals(
                "All 13 flags must share identical intrinsic pixel dimensions at ${dpi}dpi",
                1,
                intrinsicSizes.size
            )
        }

        // Verify all 19 FlagImageViews in gps_sky_legend_card.xml match Compose's rounded
        // 24dp x 13dp content dimensions + 1dp border padding across all standard and fractional
        // densities (including 240, 420, and 560 dpi where rounding outer 26dp x 15dp first differs).
        val skyLegendFlagIds = listOf(
            R.id.legend_flag_usa,
            R.id.legend_flag_russia,
            R.id.legend_flag_galileo,
            R.id.legend_flag_china,
            R.id.legend_flag_japan,
            R.id.legend_flag_irnss,
            R.id.legend_flag_waas,
            R.id.legend_flag_egnos,
            R.id.legend_flag_gagan,
            R.id.legend_flag_msas,
            R.id.legend_flag_sdcm,
            R.id.legend_flag_snas_5,
            R.id.legend_flag_saccsa,
            R.id.legend_flag_southpan,
            R.id.legend_flag_kass,
            R.id.legend_flag_pak_sbas,
            R.id.legend_flag_anga,
            R.id.legend_flag_a_sbas,
            R.id.legend_flag_uk_sbas,
        )
        for (dpi in densitiesDpi) {
            val config = Configuration(baseContext.resources.configuration).apply {
                densityDpi = dpi
            }
            val densityContext = baseContext.createConfigurationContext(config)
            val themedContext = ContextThemeWrapper(densityContext, R.style.AppTheme)
            val density = densityContext.resources.displayMetrics.density
            val expectedContentWidthPx = (FlagBitmapCache.FLAG_WIDTH_DP * density).roundToInt()
            val expectedContentHeightPx = (FlagBitmapCache.FLAG_HEIGHT_DP * density).roundToInt()
            val expectedPaddingPx = (1f * density).roundToInt()
            val widthPx = (412 * density).roundToInt()

            val view = LayoutInflater.from(themedContext).inflate(R.layout.gps_sky_legend_card, null)
            view.measure(
                View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            view.layout(0, 0, view.measuredWidth, view.measuredHeight)

            for (viewId in skyLegendFlagIds) {
                val iv = view.findViewById<ImageView>(viewId)
                val contentWidthPx = iv.measuredWidth - iv.paddingLeft - iv.paddingRight
                val contentHeightPx = iv.measuredHeight - iv.paddingTop - iv.paddingBottom
                assertEquals(
                    "Sky legend flag content width mismatch for $viewId at ${dpi}dpi",
                    expectedContentWidthPx,
                    contentWidthPx
                )
                assertEquals(
                    "Sky legend flag content height mismatch for $viewId at ${dpi}dpi",
                    expectedContentHeightPx,
                    contentHeightPx
                )
                assertEquals(
                    "Sky legend flag outer width mismatch for $viewId at ${dpi}dpi",
                    expectedContentWidthPx + 2 * expectedPaddingPx,
                    iv.measuredWidth
                )
                assertEquals(
                    "Sky legend flag outer height mismatch for $viewId at ${dpi}dpi",
                    expectedContentHeightPx + 2 * expectedPaddingPx,
                    iv.measuredHeight
                )
            }
        }

        // Verify rendered Compose StatusCard flag borders all have identical 104px width on xxxhdpi
        val statusBitmap = renderComposeToBitmap(dark = false, bgColor = Color.WHITE) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colors.background)
            ) {
                GnssStatusCard(sampleGnss())
                SbasStatusCard(sampleSbas())
            }
        }
        val borderWidths = mutableListOf<Int>()
        for (y in 0 until statusBitmap.height) {
            var run = 0
            for (x in 200..420) {
                if (statusBitmap.getPixel(x, y) == Color.BLACK) {
                    run++
                } else {
                    if (run >= 60) borderWidths.add(run)
                    run = 0
                }
            }
            if (run >= 60) borderWidths.add(run)
        }
        assertTrue(
            "Expected flag border scanlines in rendered StatusCard, found ${borderWidths.size}",
            borderWidths.size >= 36
        )
        assertEquals(
            "All rendered StatusCard flag borders on Galaxy S24 Ultra (xxxhdpi) must be 104px (26dp) wide, found: ${borderWidths.toSet()}",
            setOf(104),
            borderWidths.toSet()
        )
    }

    @Test
    fun everyGnssTypeAndSbasTypeRendersUniformFlag() {
        val allConstellationStatuses = buildList {
            for (gnssType in GnssType.entries) {
                if (gnssType != GnssType.SBAS && gnssType != GnssType.UNKNOWN) {
                    add(gnssType.name to gnss(1, gnssType, 1575420000.0, 30f, 45f, 180f, used = true))
                }
            }
            for (sbasType in SbasType.entries) {
                if (sbasType != SbasType.UNKNOWN) {
                    add("SBAS_${sbasType.name}" to sbas(120, sbasType, 30f, 45f, 180f))
                }
            }
        }
        // 6 GNSS constellations + 13 SBAS systems = 19 flag entries
        assertEquals(19, allConstellationStatuses.size)

        for ((label, status) in allConstellationStatuses) {
            val bmp = renderComposeToBitmap(dark = false, bgColor = Color.MAGENTA) {
                Flag(status, Modifier)
            }
            // Measure bounding box of non-MAGENTA pixels (the 1dp black border + 24dp x 13dp flag)
            var minX = bmp.width
            var maxX = -1
            var minY = bmp.height
            var maxY = -1
            val interiorColors = mutableSetOf<Int>()
            for (y in 0 until bmp.height) {
                for (x in 0 until bmp.width) {
                    val px = bmp.getPixel(x, y)
                    if (px != Color.MAGENTA) {
                        if (x < minX) minX = x
                        if (x > maxX) maxX = x
                        if (y < minY) minY = y
                        if (y > maxY) maxY = y
                        if (px != Color.BLACK) {
                            interiorColors.add(px)
                        }
                    }
                }
            }
            assertTrue("Flag was not rendered for $label", maxX >= minX && maxY >= minY)
            // Outer black border box is 26dp x 15dp -> 104 x 60 px at xxxhdpi (4.0x)
            assertEquals("Rendered flag outer width mismatch for $label", 104, maxX - minX + 1)
            assertEquals("Rendered flag outer height mismatch for $label", 60, maxY - minY + 1)
            assertTrue(
                "Rendered flag interior for $label must contain multi-color artwork, found ${interiorColors.size}",
                interiorColors.size >= 2
            )
        }
    }

    /**
     * Optional screenshot generator when `-DscreenshotPrefix=<prefix>` is supplied on the command
     * line; no-op during normal CI unit test runs.
     */
    @Test
    fun captureStatusAndSkyLegendScreenshotsIfRequested() {
        val prefix = System.getProperty("screenshotPrefix") ?: return
        for (dark in listOf(false, true)) {
            val suffix = if (dark) "dark" else "light"
            val bgColor = if (dark) Color.parseColor("#121212") else Color.parseColor("#FAFAFA")

            val statusBmp = renderComposeToBitmap(dark, bgColor) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colors.background)
                ) {
                    GnssStatusCard(sampleGnss())
                    SbasStatusCard(sampleSbas())
                }
            }
            saveScreenshot(statusBmp, "${prefix}_status_$suffix")

            val gnssGroups = groupSatellites(sampleGnss(), isGnss = true, GroupedSortOrder.fromIndex(0))
            val sbasGroups = groupSatellites(sampleSbas(), isGnss = false, GroupedSortOrder.fromIndex(0))
            val historyVersion = mutableStateOf(0L)
            val groupedBmp = renderComposeToBitmap(dark, bgColor, fixedHeightDp = 980) {
                val state = rememberGroupedListState(emptyFlow())
                state.collapsedGroups.addAll(gnssGroups.map { it.key })
                state.collapsedGroups.addAll(sbasGroups.map { it.key })
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colors.background)
                ) {
                    groupedStatusItems(gnssGroups, true, emptyMap(), null, state, historyVersion, 412.dp)
                    groupedStatusItems(sbasGroups, false, emptyMap(), null, state, historyVersion, 412.dp)
                }
            }
            saveScreenshot(groupedBmp, "${prefix}_grouped_$suffix")

            captureXmlSkyLegend(dark, bgColor, "${prefix}_sky_legend_$suffix")
        }
    }

    private fun renderComposeToBitmap(
        dark: Boolean,
        bgColor: Int,
        fixedHeightDp: Int? = null,
        content: @Composable () -> Unit
    ): Bitmap {
        val controller = Robolectric.buildActivity(HostActivity::class.java).setup()
        val activity = controller.get()
        val density = activity.resources.displayMetrics.density
        val widthPx = (412 * density).toInt()
        val composeView = ComposeView(activity).apply {
            setContent {
                AppTheme(if (dark) ColorTheme.DARK else ColorTheme.LIGHT) {
                    content()
                }
            }
        }
        activity.setContentView(
            composeView,
            FrameLayout.LayoutParams(
                widthPx,
                fixedHeightDp?.let { (it * density).toInt() } ?: FrameLayout.LayoutParams.WRAP_CONTENT
            )
        )
        ShadowLooper.idleMainLooper()
        val heightSpec = if (fixedHeightDp != null) {
            View.MeasureSpec.makeMeasureSpec((fixedHeightDp * density).toInt(), View.MeasureSpec.EXACTLY)
        } else {
            View.MeasureSpec.makeMeasureSpec((1800 * density).toInt(), View.MeasureSpec.AT_MOST)
        }
        composeView.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            heightSpec
        )
        composeView.layout(0, 0, composeView.measuredWidth, composeView.measuredHeight)
        ShadowLooper.idleMainLooper()

        val bitmap = Bitmap.createBitmap(
            composeView.measuredWidth,
            composeView.measuredHeight,
            Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(bitmap)
        canvas.drawColor(bgColor)
        composeView.draw(canvas)
        controller.pause().stop().destroy()
        return bitmap
    }

    private fun captureXmlSkyLegend(dark: Boolean, bgColor: Int, fileName: String) {
        val controller = Robolectric.buildActivity(HostActivity::class.java).setup()
        val activity = controller.get()
        val themed = ContextThemeWrapper(
            activity,
            if (dark) R.style.AppTheme_Dark else R.style.AppTheme
        )
        val density = activity.resources.displayMetrics.density
        val widthPx = (412 * density).toInt()
        val view = LayoutInflater.from(themed).inflate(R.layout.gps_sky_legend_card, null)
        view.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        val bitmap = Bitmap.createBitmap(view.measuredWidth, view.measuredHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(bgColor)
        view.draw(canvas)
        saveScreenshot(bitmap, fileName)
        controller.pause().stop().destroy()
    }

    private fun saveScreenshot(bitmap: Bitmap, fileName: String) {
        val localDir = File("build/outputs/screenshots/FlagSizingTest")
        localDir.mkdirs()
        FileOutputStream(File(localDir, "$fileName.png")).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
    }
}
