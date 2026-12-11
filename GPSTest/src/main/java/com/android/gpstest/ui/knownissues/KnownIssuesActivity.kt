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
package com.android.gpstest.ui.knownissues

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.android.gpstest.Application.Companion.prefs
import com.android.gpstest.R
import com.android.gpstest.library.data.OsnmaRepository
import com.android.gpstest.library.util.LibUIUtils
import com.android.gpstest.library.util.PreferenceUtil.darkTheme
import com.android.gpstest.ui.theme.AppTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * "Known Android issues": which of the bugs in how Android delivers Galileo navigation messages
 * (found while adding OSNMA and reported to Google) this phone and its software version have.
 * Opened from the navigation drawer. The checks themselves run in [OsnmaRepository] whenever
 * Galileo pages arrive; this screen only shows their results.
 */
@AndroidEntryPoint
class KnownIssuesActivity : AppCompatActivity() {

    @Inject
    lateinit var osnmaRepository: OsnmaRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        val dark = darkTheme(this, prefs)
        if (dark) setTheme(R.style.AppTheme_Dark_NoActionBar)
        super.onCreate(savedInstanceState)
        LibUIUtils.resetActivityTitle(this)
        setContentView(R.layout.activity_known_issues)

        val toolbar: Toolbar = findViewById(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        val content: ComposeView = findViewById(R.id.known_issues_content)
        content.setContent {
            AppTheme(darkTheme = dark) {
                KnownIssuesScreen(osnmaRepository.state)
            }
        }

        // Edge to edge, as in the other screens: keep the toolbar and the list clear of the
        // system bars and the display cutout
        val toolbarStart = toolbar.paddingLeft
        val toolbarEnd = toolbar.paddingRight
        ViewCompat.setOnApplyWindowInsetsListener(content) { v, windowInsets ->
            val insets = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            toolbar.setPadding(
                toolbarStart + insets.left,
                toolbar.paddingTop,
                toolbarEnd + insets.right,
                toolbar.paddingBottom
            )
            v.setPadding(insets.left, 0, insets.right, insets.bottom)
            windowInsets
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }
}
