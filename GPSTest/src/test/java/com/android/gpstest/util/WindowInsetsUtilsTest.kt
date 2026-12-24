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
package com.android.gpstest.util

import androidx.core.view.WindowInsetsCompat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class WindowInsetsUtilsTest {

    @Test
    fun contentInsetsApplyBottomAndSidesWithoutTop() {
        val initial = ViewPadding(left = 4, top = 8, right = 4, bottom = 12)
        val systemInsets = ViewPadding(left = 48, top = 96, right = 72, bottom = 126)

        val updated = WindowInsetsUtils.computePaddedInsets(
            initial = initial,
            insets = systemInsets,
            applyLeft = true,
            applyRight = true,
            applyBottom = true,
        )

        assertEquals(
            ViewPadding(left = 52, top = 8, right = 76, bottom = 138),
            updated,
        )
    }

    @Test
    fun toolbarInsetsApplyOnlyHorizontalEdges() {
        val initial = ViewPadding(left = 0, top = 0, right = 0, bottom = 0)
        val landscapeInsets = ViewPadding(left = 88, top = 72, right = 126, bottom = 48)

        val updated = WindowInsetsUtils.computePaddedInsets(
            initial = initial,
            insets = landscapeInsets,
            applyLeft = true,
            applyRight = true,
        )

        assertEquals(
            ViewPadding(left = 88, top = 0, right = 126, bottom = 0),
            updated,
        )
    }

    @Test
    fun zeroInsetsPreserveInitialPadding() {
        val initial = ViewPadding(left = 10, top = 20, right = 30, bottom = 40)
        val zero = ViewPadding(left = 0, top = 0, right = 0, bottom = 0)

        val updated = WindowInsetsUtils.computePaddedInsets(
            initial = initial,
            insets = zero,
            applyLeft = true,
            applyTop = true,
            applyRight = true,
            applyBottom = true,
        )

        assertEquals(initial, updated)
    }

    @Test
    fun startDrawerInsetsApplyLeftAndBottomInLtr() {
        val initial = ViewPadding(left = 0, top = 8, right = 0, bottom = 0)
        val insets = ViewPadding(left = 64, top = 96, right = 120, bottom = 126)

        val updated = WindowInsetsUtils.computeStartDrawerPadding(
            initial = initial,
            insets = insets,
            isRtl = false,
        )

        assertEquals(
            ViewPadding(left = 64, top = 8, right = 0, bottom = 126),
            updated,
        )
    }

    @Test
    fun startDrawerInsetsApplyRightAndBottomInRtl() {
        val initial = ViewPadding(left = 0, top = 8, right = 0, bottom = 0)
        val insets = ViewPadding(left = 64, top = 96, right = 120, bottom = 126)

        val updated = WindowInsetsUtils.computeStartDrawerPadding(
            initial = initial,
            insets = insets,
            isRtl = true,
        )

        assertEquals(
            ViewPadding(left = 0, top = 8, right = 120, bottom = 126),
            updated,
        )
    }

    @Test
    fun insetMaskCoversSystemBarsAndDisplayCutoutOnly() {
        val mask = WindowInsetsUtils.SYSTEM_BARS_AND_CUTOUT_MASK
        assertNotEquals(0, mask and WindowInsetsCompat.Type.statusBars())
        assertNotEquals(0, mask and WindowInsetsCompat.Type.navigationBars())
        assertNotEquals(0, mask and WindowInsetsCompat.Type.displayCutout())
        assertEquals(0, mask and WindowInsetsCompat.Type.ime())
    }

    @Test
    fun activityMainLayoutConfiguresAppBarAndDrawerForWindowInsets() {
        val mainDoc = parseLayout("activity_main.xml")

        val appBar = findFirstByTag(mainDoc, "com.google.android.material.appbar.AppBarLayout")
        assertEquals("true", appBar.getAttribute("android:fitsSystemWindows"))

        val drawerLayout = findById(mainDoc, "@+id/nav_drawer_left_pane")
        assertEquals("0dp", drawerLayout.getAttribute("android:layout_height"))
        assertEquals("1", drawerLayout.getAttribute("android:layout_weight"))
        assertTrue(
            "DrawerLayout should not set fitsSystemWindows=true so insets reach mainlayout and navdrawer",
            drawerLayout.getAttribute("android:fitsSystemWindows") != "true",
        )

        val appBarMainDoc = parseLayout("app_bar_main.xml")
        val coordinator = findFirstByTag(appBarMainDoc, "androidx.coordinatorlayout.widget.CoordinatorLayout")
        assertTrue(
            "CoordinatorLayout should not set fitsSystemWindows=true so insets reach mainlayout",
            coordinator.getAttribute("android:fitsSystemWindows") != "true",
        )

        val contentMainDoc = parseLayout("content_main.xml")
        findById(contentMainDoc, "@+id/mainlayout")
    }

    @Test
    fun navDrawerScrollViewDisablesClipToPaddingForBottomInsets() {
        val doc = parseLayout("navdrawer_list.xml")

        val scrollView = findById(doc, "@+id/navdrawer_scroll_view")
        assertEquals("ScrollView", scrollView.tagName)
        assertEquals("false", scrollView.getAttribute("android:clipToPadding"))
    }

    private fun parseLayout(name: String): Document {
        val candidates = listOf(
            File("src/main/res/layout", name),
            File("GPSTest/src/main/res/layout", name),
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: error(
                "Missing $name. Looked in ${candidates.joinToString { it.path }} " +
                    "from ${File(".").absolutePath}"
            )
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = false
        return factory.newDocumentBuilder().parse(file)
    }

    private fun findFirstByTag(doc: Document, tagName: String): Element {
        val nodes = doc.getElementsByTagName(tagName)
        check(nodes.length > 0) { "Missing <$tagName> element" }
        return nodes.item(0) as Element
    }

    private fun findById(doc: Document, id: String): Element {
        val nodes = doc.getElementsByTagName("*")
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as Element
            if (el.getAttribute("android:id") == id) return el
        }
        error("Missing view with android:id=\"$id\"")
    }
}
