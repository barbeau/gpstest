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
import com.android.gpstest.Application
import com.android.gpstest.R
import com.android.gpstest.library.util.ColorTheme
import com.android.gpstest.library.util.PreferenceUtil

/** Applies the theme chosen in Settings to the activities */
object ThemeUtils {

    /** The theme to draw in now, see [PreferenceUtil.colorTheme] */
    @JvmStatic
    fun current(): ColorTheme = PreferenceUtil.colorTheme(Application.app, Application.prefs)

    /**
     * Sets the theme of an [activity] with its own toolbar. Call it before super.onCreate().
     *
     * @return the theme, to notice later that it was changed
     */
    @JvmStatic
    fun apply(activity: Activity): ColorTheme {
        val theme = current()
        when (theme) {
            // The one in the manifest
            ColorTheme.LIGHT -> {}
            ColorTheme.DARK -> activity.setTheme(R.style.AppTheme_Dark_NoActionBar)
            ColorTheme.BLACK, ColorTheme.NIGHT ->
                activity.setTheme(R.style.AppTheme_Black_NoActionBar)
        }
        return theme
    }
}
