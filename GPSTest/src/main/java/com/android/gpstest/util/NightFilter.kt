/*
 * Copyright (C) 2026 The GPSTest contributors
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

import android.app.Activity
import android.app.Application
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewTreeObserver
import android.view.inspector.WindowInspector
import com.android.gpstest.R
import com.android.gpstest.library.util.ColorTheme

/**
 * Draws all windows of the app in shades of red while the night theme is on: the brightness of a
 * color becomes the brightness of the red. As a filter over the finished picture, it includes what
 * has colors of its own, such as the map, the flags and the charts.
 *
 * What the system draws itself (the icons of the status bar, short messages) isn't included.
 */
object NightFilter : Application.ActivityLifecycleCallbacks {

    // The usual weights for brightness, times 1.25: red looks darker than white, and faded text (e.g.
    // satellites not used in the fix) must stay readable. More than full red is cut off.
    private val redPaint = Paint().apply {
        colorFilter = ColorMatrixColorFilter(
            ColorMatrix(
                floatArrayOf(
                    0.37f, 0.73f, 0.14f, 0f, 0f,
                    0f, 0f, 0f, 0f, 0f,
                    0f, 0f, 0f, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )
    }

    override fun onActivityResumed(activity: Activity) {
        val window = activity.window.decorView
        if (ThemeUtils.current() == ColorTheme.NIGHT) filter(window) else removeFilter(window)
    }

    /**
     * The main screen can get the filter while it's behind Settings, and it isn't created again if
     * its own theme is chosen once more there
     */
    private fun removeFilter(window: View) {
        if (window.getTag(R.id.night_filter) != true) return
        window.setTag(R.id.night_filter, false)
        window.setLayerType(View.LAYER_TYPE_NONE, null)
    }

    private fun filter(window: View) {
        // The tag: null if the window never had the filter, else whether it has it now
        val before = window.getTag(R.id.night_filter)
        if (before == true) return
        window.setTag(R.id.night_filter, true)
        window.setLayerType(View.LAYER_TYPE_HARDWARE, redPaint)
        // It still has its listener from the first time
        if (before != null) return
        // A dialog or menu is a window of its own. It takes the focus when it opens. Before Android 10
        // the app can't find it then, so it keeps the colors of the black theme there
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        window.viewTreeObserver.addOnWindowFocusChangeListener(
            ViewTreeObserver.OnWindowFocusChangeListener { hasFocus ->
                if (!hasFocus && ThemeUtils.current() == ColorTheme.NIGHT) {
                    window.post { WindowInspector.getGlobalWindowViews().forEach { filter(it) } }
                }
            }
        )
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
    override fun onActivityStarted(activity: Activity) {}
    override fun onActivityPaused(activity: Activity) {}
    override fun onActivityStopped(activity: Activity) {}
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
    override fun onActivityDestroyed(activity: Activity) {}
}
