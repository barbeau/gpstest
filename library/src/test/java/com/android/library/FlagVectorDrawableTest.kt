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
package com.android.library

import com.android.gpstest.library.util.FlagBitmapCache
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/**
 * Verifies that all GNSS and SBAS flag drawables are density-independent VectorDrawables with
 * identical dimensions, no legacy density-bucket raster overrides, and performant path lengths
 * across all supported API levels (minSdk 24+).
 */
class FlagVectorDrawableTest {

    companion object {
        private const val ANDROID_NS = "http://schemas.android.com/apk/res/android"
        private const val MAX_LINT_VECTOR_PATH_LENGTH = 800

        private val EXPECTED_FLAGS = listOf(
            "ic_flag_usa",
            "ic_flag_russia",
            "ic_flag_european_union",
            "ic_flag_china",
            "ic_flag_japan",
            "ic_flag_india",
            "ic_flag_icao",
            "ic_flag_southpan",
            "ic_flag_south_korea",
            "ic_flag_pakistan",
            "ic_flag_african_union",
            "ic_flag_algeria",
            "ic_flag_united_kingdom",
        )

        private val DENSITY_DIRS = listOf(
            "drawable-ldpi",
            "drawable-mdpi",
            "drawable-hdpi",
            "drawable-xhdpi",
            "drawable-xxhdpi",
            "drawable-xxxhdpi",
        )
    }

    @Test
    fun allFlagsAreUniformVectorDrawablesWithNoRasterOverrides() {
        val resDir = resolveResDir()
        val drawableDir = File(resDir, "drawable")

        for (flag in EXPECTED_FLAGS) {
            val xmlFile = File(drawableDir, "$flag.xml")
            assertTrue("Expected vector drawable ${xmlFile.path} to exist", xmlFile.isFile)

            for (densityDir in DENSITY_DIRS) {
                val pngFile = File(resDir, "$densityDir/$flag.png")
                val webpFile = File(resDir, "$densityDir/$flag.webp")
                assertFalse(
                    "Legacy raster ${pngFile.path} would shadow vector drawable $flag.xml",
                    pngFile.exists()
                )
                assertFalse(
                    "Legacy raster ${webpFile.path} would shadow vector drawable $flag.xml",
                    webpFile.exists()
                )
            }

            val doc = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
            }.newDocumentBuilder().parse(xmlFile)

            val root = doc.documentElement
            assertEquals("Root tag of $flag.xml must be <vector>", "vector", root.tagName)
            assertEquals(
                "Uniform width required for $flag.xml",
                "${FlagBitmapCache.FLAG_WIDTH_DP}dp",
                root.getAttributeNS(ANDROID_NS, "width")
            )
            assertEquals(
                "Uniform height required for $flag.xml",
                "${FlagBitmapCache.FLAG_HEIGHT_DP}dp",
                root.getAttributeNS(ANDROID_NS, "height")
            )
            assertEquals(
                "Uniform viewportWidth required for $flag.xml",
                "240",
                root.getAttributeNS(ANDROID_NS, "viewportWidth")
            )
            assertEquals(
                "Uniform viewportHeight required for $flag.xml",
                "130",
                root.getAttributeNS(ANDROID_NS, "viewportHeight")
            )

            val paths = root.getElementsByTagName("path")
            assertTrue("$flag.xml must contain at least 2 <path> elements", paths.length >= 2)
            for (i in 0 until paths.length) {
                val pathEl = paths.item(i) as Element
                val pathData = pathEl.getAttributeNS(ANDROID_NS, "pathData")
                assertTrue("$flag.xml path[$i] must have non-empty pathData", pathData.isNotEmpty())
                assertTrue(
                    "$flag.xml path[$i] length (${pathData.length}) exceeds Android Lint VectorPath limit ($MAX_LINT_VECTOR_PATH_LENGTH)",
                    pathData.length <= MAX_LINT_VECTOR_PATH_LENGTH
                )
            }

            val svgFile = File(resolveIconsFlagsDir(), "$flag.svg")
            assertTrue("Expected master SVG source ${svgFile.path} to exist", svgFile.isFile)
            val svgRoot = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(svgFile).documentElement
            assertEquals("svg", svgRoot.tagName)
            assertEquals("0 0 240 130", svgRoot.getAttribute("viewBox"))
        }
    }

    private fun resolveResDir(): File =
        listOf(File("src/main/res"), File("library/src/main/res"))
            .firstOrNull { it.isDirectory }
            ?: error("Could not locate library/src/main/res from ${File(".").absolutePath}")

    private fun resolveIconsFlagsDir(): File =
        listOf(File("../icons/flags"), File("icons/flags"))
            .firstOrNull { it.isDirectory }
            ?: error("Could not locate icons/flags from ${File(".").absolutePath}")
}
