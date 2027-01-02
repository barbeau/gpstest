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

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.compose.ui.platform.ComposeView
import androidx.core.content.edit
import com.android.gpstest.Application
import com.android.gpstest.Application.Companion.prefs
import com.android.gpstest.ForegroundOnlyLocationService
import com.android.gpstest.R
import com.android.gpstest.io.GpxTrackRecorder
import com.android.gpstest.library.capabilities.SeenCapabilitiesTracker
import com.android.gpstest.library.data.KnownIssuesStore
import com.android.gpstest.library.data.OsnmaRepository
import com.android.gpstest.library.util.LibUIUtils
import com.android.gpstest.library.util.PreferenceUtil.darkTheme
import com.android.gpstest.library.util.PreferenceUtil.runInBackground
import com.android.gpstest.library.util.PreferenceUtils.isTrackingStarted
import com.android.gpstest.ui.MainActivity
import com.android.gpstest.ui.Preferences
import com.android.gpstest.ui.theme.AppTheme
import com.android.gpstest.util.WindowInsetsUtils
import dagger.Lazy
import dagger.hilt.android.AndroidEntryPoint
import java.lang.ref.WeakReference
import javax.inject.Inject

/**
 * "Known Android issues": which of the bugs in how Android delivers Galileo navigation messages
 * (found while adding OSNMA) this phone and its software version have.
 * Opened from the Help list. The checks themselves run in [OsnmaRepository] whenever
 * Galileo pages arrive; this screen only shows their results.
 *
 * GNSS keeps running while this screen is open, so the checks continue and the results update
 * live. MainActivity normally stops GNSS when it is paused, which would also happen when this
 * screen opens on top of it. So MainActivity skips that while this screen is open and registers
 * itself as [gnssHost]. This screen then tells it when the user leaves the app from here (so GNSS
 * stops as it would from the main screen) and when the user comes back (so it starts again).
 */
@AndroidEntryPoint
class KnownIssuesActivity : AppCompatActivity() {

    @Inject
    lateinit var osnmaRepository: OsnmaRepository

    /** What the phone delivered, only needed (and created) for the GNSS capabilities screen */
    @Inject
    lateinit var seenCapabilities: Lazy<SeenCapabilitiesTracker>

    /** The theme this screen was created with */
    private var dark = false

    override fun attachBaseContext(base: Context) {
        // Use the app language chosen in Settings, as the other screens do
        super.attachBaseContext(Application.localeManager.setLocale(base))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        dark = darkTheme(this, prefs)
        if (dark) setTheme(R.style.AppTheme_Dark_NoActionBar)
        super.onCreate(savedInstanceState)

        LibUIUtils.resetActivityTitle(this)
        setContentView(R.layout.activity_known_issues)
        // This activity also shows the GNSS capabilities (EXTRA_SCREEN), so that screen keeps
        // GNSS running and comes back after the app was ended in the same way
        // The capabilities screen needs Android 14 (API 34, GnssCapabilities.getGnssSignalTypes());
        // the Help list only offers it from there on
        capabilities = intent.getStringExtra(EXTRA_SCREEN) == SCREEN_CAPABILITIES &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        if (capabilities) title = getString(R.string.navdrawer_item_capabilities)

        val toolbar: Toolbar = findViewById(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        // Created before the composition (reads its preferences). null: this is the Known issues
        // screen, or Android is too old
        val seen = if (capabilities) seenCapabilities.get() else null

        val content: ComposeView = findViewById(R.id.known_issues_content)
        content.setContent {
            AppTheme(darkTheme = dark) {
                if (seen != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    CapabilitiesScreen(
                        seen.state,
                        onClear = { seen.clear() },
                        onOpenKnownIssues = {
                            // Same activity, other screen; this one closes, so back leads to the
                            // main screen as before
                            startActivity(Intent(this, KnownIssuesActivity::class.java))
                            finish()
                        }
                    )
                } else {
                    KnownIssuesScreen(
                        osnmaRepository.state,
                        onOpenSettings = { startActivity(Intent(this, Preferences::class.java)) }
                    )
                }
            }
        }

        // Edge to edge, as in the other screens: keep the toolbar and the list clear of the
        // system bars and the display cutout
        WindowInsetsUtils.applyToolbarAndContentInsets(toolbar, content)
    }

    override fun onStop() {
        super.onStop()
        // Not finishing and not rotating: the user left the app from this screen (Home, recent
        // apps, another app on top)
        if (!isFinishing && !isChangingConfigurations) {
            val host = liveGnssHost()
            // Without MainActivity, nothing else tells the service that the app isn't visible any
            // more. It stops GNSS then when the recording of a GPX track ends
            if (host == null && !mainActivityResumed) ForegroundOnlyLocationService.uiVisible = false
            if (host != null) {
                host.onKnownIssuesLeftApp()
            } else if (!mainActivityResumed && isTrackingStarted(prefs) &&
                !runInBackground(this, prefs) && !GpxTrackRecorder.state.value.isRecording
            ) {
                // MainActivity is gone (e.g. Android destroyed it while this screen was open,
                // as with "Don't keep activities"), so nothing else would stop GNSS: stop it
                // here, as MainActivity would. The stop saves tracking as off, so a new
                // MainActivity wouldn't start it again (unless auto-start is on): the marker
                // tells it to, on whatever way the user comes back (see
                // MainActivity.setupStartState). Not if MainActivity is in front: switching from
                // this screen to it (e.g. in the recent apps) can resume it before this onStop(),
                // and it clears gnssHost when it resumes, so this isn't leaving the app and
                // MainActivity runs GNSS
                setGnssStoppedOnLeave(this, true)
                ForegroundOnlyLocationService.stopTracking(this)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // No MainActivity to run GNSS for this screen. MainActivity runs in its own task
        // (launchMode singleInstance), so this screen can come back without it: after Android
        // ended the app in the background and restores only this screen, or when switching
        // back to it in the recent apps after MainActivity was in front (which ends this
        // screen's hold on GNSS). Hand over to MainActivity: it starts GNSS as on every start
        // (or not, if the user had turned it off; it does if onStop() stopped it, see
        // KEY_GNSS_STOPPED_ON_LEAVE) and opens this screen again on top (reopenRequested)
        val host = liveGnssHost()
        if (host == null) {
            // Reopen the same screen (Known issues or capabilities)
            reopenScreen = intent.getStringExtra(EXTRA_SCREEN)
            reopenRequested = true
            startActivity(Intent(this, MainActivity::class.java))
            finish()
            return
        }
        // Back in the app after onStop() above. onStart, not onRestart: if the phone was rotated
        // while the app was in the background, Android creates a new instance of this screen,
        // which gets no onRestart. MainActivity only acts if it stopped GNSS before
        host.onKnownIssuesReturned()
        // Back from Settings (opened from the notice that OSNMA is off) with the other theme
        if (dark != darkTheme(this, prefs)) recreate()
    }

    /**
     * The MainActivity that runs GNSS for this screen, or null if there's none or it's destroyed.
     * MainActivity clears [gnssHost] when it's destroyed; checked here too, as calling a destroyed
     * activity would neither start nor stop GNSS.
     */
    private fun liveGnssHost(): GnssHost? = gnssHost?.get()?.takeUnless { host ->
        host is Activity && (host.isDestroyed || host.isFinishing)
    }

    // Whether this shows the GNSS capabilities (EXTRA_SCREEN), set in onCreate
    private var capabilities = false

    /** The GNSS capabilities screen has a share button in the toolbar */
    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        if (capabilities) menuInflater.inflate(R.menu.capabilities_menu, menu)
        return super.onCreateOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == R.id.capabilities_share &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        ) {
            // The whole screen as plain text, to share or copy (Android's share sheet has Copy)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, getString(R.string.navdrawer_item_capabilities))
                putExtra(Intent.EXTRA_TEXT, capabilitiesShareText(
                    this@KnownIssuesActivity, seenCapabilities.get().state.value
                ))
            }
            startActivity(Intent.createChooser(send, getString(R.string.capabilities_share)))
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    /** Implemented by the activity that opened this screen and runs GNSS (MainActivity) */
    interface GnssHost {
        /** The user left the app from this screen: stop GNSS as when leaving the main screen */
        fun onKnownIssuesLeftApp()

        /** The user came back to this screen: start GNSS again if it was stopped above */
        fun onKnownIssuesReturned()
    }

    companion object {
        /**
         * Which screen to show: [SCREEN_CAPABILITIES], or the Known Android issues
         * (missing or any other value)
         */
        const val EXTRA_SCREEN = "com.android.gpstest.KNOWN_ISSUES_SCREEN"

        /** The GNSS capabilities screen (CapabilitiesScreen) */
        const val SCREEN_CAPABILITIES = "capabilities"

        /**
         * Set by MainActivity just before it opens this screen, cleared when it resumes or is
         * destroyed. A weak reference, so this static field can never keep a destroyed
         * MainActivity in memory.
         */
        var gnssHost: WeakReference<GnssHost>? = null

        /**
         * True while MainActivity is resumed (set in its onResume(), cleared in its onPause()).
         * Then onStop() here never stops GNSS: MainActivity is in front and runs it.
         */
        @Volatile
        var mainActivityResumed = false

        /**
         * Set when GNSS was on and was stopped because the user left the app from this screen
         * (by MainActivity in onKnownIssuesLeftApp(), or by onStop() here when MainActivity is
         * gone); cleared when GNSS is started again on the way back (onKnownIssuesReturned() or
         * MainActivity.setupStartState()). Stored, not kept in memory, so it survives Android
         * ending the app in between, and in the device-local preferences file
         * (KnownIssuesStore.preferences()), which isn't backed up or moved to another phone: it
         * describes this phone's tracking session, not a setting.
         */
        private const val KEY_GNSS_STOPPED_ON_LEAVE = "known_issues_gnss_stopped_on_leave"

        fun setGnssStoppedOnLeave(context: Context, stopped: Boolean) =
            KnownIssuesStore.preferences(context).edit {
                if (stopped) putBoolean(KEY_GNSS_STOPPED_ON_LEAVE, true)
                else remove(KEY_GNSS_STOPPED_ON_LEAVE)
            }

        /** Whether GNSS was stopped on leaving (see above); clears it, so it's acted on once */
        fun takeGnssStoppedOnLeave(context: Context): Boolean {
            val stopped = KnownIssuesStore.preferences(context)
                .getBoolean(KEY_GNSS_STOPPED_ON_LEAVE, false)
            if (stopped) setGnssStoppedOnLeave(context, false)
            return stopped
        }

        /**
         * Set by this screen just before it hands over to MainActivity (onStart(), no MainActivity
         * to run GNSS), taken by MainActivity (takeReopenRequest()). In memory, not an intent
         * extra: MainActivity is exported, so another app could put an extra into its intent and
         * open this screen outside the Help list. Both run in the app's process, so nothing
         * outside the app can set this.
         */
        @Volatile
        private var reopenRequested = false

        // Which screen to reopen ([EXTRA_SCREEN] value; null: Known issues)
        @Volatile
        private var reopenScreen: String? = null

        /** The screen asked to reopen (see [reopenRequested]); read before takeReopenRequest() */
        fun requestedScreen(): String? = reopenScreen

        /** Whether this screen asked to be opened again; clears it, so it's acted on once */
        fun takeReopenRequest(): Boolean = reopenRequested.also {
            reopenRequested = false
            reopenScreen = null
        }
    }
}
