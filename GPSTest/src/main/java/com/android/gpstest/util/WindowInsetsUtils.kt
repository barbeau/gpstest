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

import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Pixel padding values for a [View].
 */
data class ViewPadding(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
)

/**
 * Helpers for applying system bar and display cutout [WindowInsetsCompat] padding on Android 15+
 * edge-to-edge screens while preserving each view's initial XML padding.
 */
object WindowInsetsUtils {

    internal val SYSTEM_BARS_AND_CUTOUT_MASK: Int =
        WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()

    /**
     * Computes updated padding by selectively adding [insets] edges onto [initial] padding.
     */
    @JvmStatic
    fun computePaddedInsets(
        initial: ViewPadding,
        insets: ViewPadding,
        applyLeft: Boolean = false,
        applyTop: Boolean = false,
        applyRight: Boolean = false,
        applyBottom: Boolean = false,
    ): ViewPadding {
        return ViewPadding(
            left = initial.left + if (applyLeft) insets.left else 0,
            top = initial.top + if (applyTop) insets.top else 0,
            right = initial.right + if (applyRight) insets.right else 0,
            bottom = initial.bottom + if (applyBottom) insets.bottom else 0,
        )
    }

    /**
     * Computes updated padding for a start-gravity navigation drawer, applying only the horizontal
     * edge that the drawer attaches to ([ViewPadding.left] in LTR or [ViewPadding.right] in RTL)
     * plus [ViewPadding.bottom].
     */
    @JvmStatic
    fun computeStartDrawerPadding(
        initial: ViewPadding,
        insets: ViewPadding,
        isRtl: Boolean,
    ): ViewPadding {
        return computePaddedInsets(
            initial = initial,
            insets = insets,
            applyLeft = !isRtl,
            applyTop = false,
            applyRight = isRtl,
            applyBottom = true,
        )
    }

    /**
     * Applies horizontal system bar / display cutout insets to [toolbar] (whose parent
     * AppBarLayout handles the top status bar inset via `fitsSystemWindows="true"`) and applies
     * left, right, and bottom insets to [content] so child screens (Status, Sky, Map, Accuracy)
     * are never obscured by bottom or side navigation bars or display cutouts.
     */
    @JvmStatic
    fun applyToolbarAndContentInsets(toolbar: View, content: View) {
        val initialToolbarPadding = toolbar.currentPadding()
        val initialContentPadding = content.currentPadding()

        ViewCompat.setOnApplyWindowInsetsListener(toolbar) { v, windowInsets ->
            val insets = windowInsets.systemBarsAndCutoutPadding()
            v.applyPadding(
                computePaddedInsets(
                    initial = initialToolbarPadding,
                    insets = insets,
                    applyLeft = true,
                    applyRight = true,
                )
            )
            windowInsets
        }

        ViewCompat.setOnApplyWindowInsetsListener(content) { v, windowInsets ->
            val insets = windowInsets.systemBarsAndCutoutPadding()
            // Ensure toolbar horizontal insets are also updated in case AppBarLayout did not
            // dispatch insets to its children
            toolbar.applyPadding(
                computePaddedInsets(
                    initial = initialToolbarPadding,
                    insets = insets,
                    applyLeft = true,
                    applyRight = true,
                )
            )
            v.applyPadding(
                computePaddedInsets(
                    initial = initialContentPadding,
                    insets = insets,
                    applyLeft = true,
                    applyRight = true,
                    applyBottom = true,
                )
            )
            windowInsets.inset(
                insets.left.coerceAtLeast(0),
                0,
                insets.right.coerceAtLeast(0),
                insets.bottom.coerceAtLeast(0),
            )
        }

        requestApplyInsetsWhenAttached(toolbar)
        requestApplyInsetsWhenAttached(content)
    }

    /**
     * Applies start-edge and bottom system bar / display cutout insets to a scrollable start
     * navigation drawer container so its background extends edge-to-edge while drawer items stay
     * clear of navigation bars and display cutouts.
     */
    @JvmStatic
    fun applyStartDrawerInsets(drawerScrollView: View) {
        val initialPadding = drawerScrollView.currentPadding()

        ViewCompat.setOnApplyWindowInsetsListener(drawerScrollView) { v, windowInsets ->
            val insets = windowInsets.systemBarsAndCutoutPadding()
            val isRtl = ViewCompat.getLayoutDirection(v) == ViewCompat.LAYOUT_DIRECTION_RTL
            val updated = computeStartDrawerPadding(initialPadding, insets, isRtl)
            v.applyPadding(updated)
            val consumedLeft = (updated.left - initialPadding.left).coerceAtLeast(0)
            val consumedRight = (updated.right - initialPadding.right).coerceAtLeast(0)
            val consumedBottom = (updated.bottom - initialPadding.bottom).coerceAtLeast(0)
            windowInsets.inset(consumedLeft, 0, consumedRight, consumedBottom)
        }

        requestApplyInsetsWhenAttached(drawerScrollView)
    }

    private fun View.currentPadding(): ViewPadding =
        ViewPadding(paddingLeft, paddingTop, paddingRight, paddingBottom)

    private fun View.applyPadding(padding: ViewPadding) {
        setPadding(padding.left, padding.top, padding.right, padding.bottom)
    }

    private fun WindowInsetsCompat.systemBarsAndCutoutPadding(): ViewPadding {
        val insets = getInsets(SYSTEM_BARS_AND_CUTOUT_MASK)
        return ViewPadding(insets.left, insets.top, insets.right, insets.bottom)
    }

    private fun requestApplyInsetsWhenAttached(view: View) {
        if (view.isAttachedToWindow) {
            ViewCompat.requestApplyInsets(view)
        } else {
            view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {
                    v.removeOnAttachStateChangeListener(this)
                    ViewCompat.requestApplyInsets(v)
                }

                override fun onViewDetachedFromWindow(v: View) = Unit
            })
        }
    }
}
