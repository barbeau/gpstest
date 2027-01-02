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

import android.content.Intent
import android.location.Location
import android.provider.Settings
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.core.view.descendants
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.gpstest.Application
import com.android.gpstest.library.util.PreferenceUtils
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import org.robolectric.util.ReflectionHelpers
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class LocationCardTimeZoneTest {
    private val originalZone = TimeZone.getDefault()
    private val originalLocale = Locale.getDefault()
    private val utc = TimeZone.getTimeZone("UTC")
    private val tokyo = TimeZone.getTimeZone("Asia/Tokyo")
    private var originalClock: String? = null
    private var originalTracking: Boolean? = null
    private val location = mutableStateOf(Location("gps"))
    private lateinit var controller: ActivityController<ComponentActivity>
    private lateinit var view: ComposeView

    @Before
    fun setUp() {
        val resolver = Application.app.contentResolver
        originalClock = Settings.System.getString(resolver, Settings.System.TIME_12_24)
        if (Application.prefs.contains(PreferenceUtils.KEY_SERVICE_TRACKING_ENABLED)) {
            originalTracking = PreferenceUtils.isTrackingStarted(Application.prefs)
        }
        Settings.System.putString(resolver, Settings.System.TIME_12_24, "24")
        PreferenceUtils.saveTrackingStarted(true, Application.prefs)
        Locale.setDefault(Locale.US)
        TimeZone.setDefault(utc)
        resetDispatcher()
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    }

    @After
    fun tearDown() {
        if (::controller.isInitialized) controller.pause().stop().destroy()
        resetDispatcher()
        TimeZone.setDefault(originalZone)
        Locale.setDefault(originalLocale)
        Settings.System.putString(Application.app.contentResolver, Settings.System.TIME_12_24, originalClock)
        originalTracking?.let { PreferenceUtils.saveTrackingStarted(it, Application.prefs) }
            ?: Application.prefs.edit().remove(PreferenceUtils.KEY_SERVICE_TRACKING_ENABLED).apply()
    }

    // Robolectric replaces the main looper and choreographer between tests.
    private fun resetDispatcher() {
        val dispatcher = AndroidUiDispatcher.Main[kotlin.coroutines.ContinuationInterceptor]
            ?: return
        ReflectionHelpers.setField(dispatcher, "choreographer", android.view.Choreographer.getInstance())
        ReflectionHelpers.setField(
            dispatcher,
            "handler",
            android.os.Handler(android.os.Looper.getMainLooper()),
        )
        ReflectionHelpers.setField(dispatcher, "scheduledTrampolineDispatch", false)
        ReflectionHelpers.setField(dispatcher, "scheduledFrameDispatch", false)
        val threadLocal = ReflectionHelpers.getStaticField<ThreadLocal<*>>(
            AndroidUiDispatcher::class.java,
            "currentThread",
        )
        threadLocal?.remove()
    }

    private fun showTime(time: Long = System.currentTimeMillis() / 1000L * 1000L): Long {
        location.value = Location("gps").apply { this.time = time }
        view = ComposeView(controller.get()).apply { setContent { Time(location.value) } }
        controller.get().setContentView(view)
        layout(view)
        return time
    }

    private fun layout(target: View) {
        flushFrames()
        val metrics = target.resources.displayMetrics
        target.measure(
            View.MeasureSpec.makeMeasureSpec(metrics.widthPixels, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(metrics.heightPixels, View.MeasureSpec.AT_MOST)
        )
        target.layout(0, 0, target.measuredWidth, target.measuredHeight)
        flushFrames()
    }

    private fun flushFrames() {
        Snapshot.sendApplyNotifications()
        ShadowLooper.idleMainLooper(64, TimeUnit.MILLISECONDS)
    }

    private fun changeZone() {
        TimeZone.setDefault(tokyo)
        controller.get().sendBroadcast(Intent(Intent.ACTION_TIMEZONE_CHANGED))
    }

    private fun nodes(root: ViewRootForTest): List<SemanticsNode> {
        fun visit(node: SemanticsNode): List<SemanticsNode> =
            listOf(node) + node.children.flatMap { visit(it) }

        return visit(root.semanticsOwner.unmergedRootSemanticsNode)
    }

    private fun assertTime(time: Long, zone: TimeZone, pattern: String = "HH:mm:ss") {
        val expected = SimpleDateFormat(pattern, Locale.US).apply { timeZone = zone }.format(Date(time))
        val texts = nodes(view.getChildAt(0) as ViewRootForTest)
            .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }
            .map { it.text }
        assertTrue("Expected $expected in $texts", expected in texts)
    }

    @Test
    fun newFixUsesChangedTimeZone() {
        val time = showTime()
        assertTime(time, utc)
        changeZone()
        location.value = Location("gps").apply { this.time = time + 1000L }
        flushFrames()
        assertTime(time + 1000L, tokyo)
    }

    @Test
    fun broadcastUpdatesExistingFix() {
        val time = showTime()
        assertTime(time, utc)
        changeZone()
        flushFrames()
        assertTime(time, tokyo)
    }

    @Test
    @Config(qualifiers = "w500dp-h915dp-xxhdpi")
    fun wideScreenUpdatesTimeAndZoneLabel() {
        val time = showTime()
        val pattern = "HH:mm:ss MMM d, yyyy z"
        assertTime(time, utc, pattern)
        changeZone()
        flushFrames()
        assertTime(time, tokyo, pattern)
    }

    @Test
    fun invalidTimeDialogUsesChangedTimeZone() {
        val time = showTime(1000L)
        assertTime(time, utc, "HH:mm:ss MMM d, yyyy z")
        changeZone()
        flushFrames()
        val badge = nodes(view.getChildAt(0) as ViewRootForTest)
            .single { it.config.contains(SemanticsActions.OnClick) }
        assertEquals(true, badge.config[SemanticsActions.OnClick].action?.invoke())
        flushFrames()
        val dialog = ShadowDialog.getLatestDialog()
        val decor = dialog.window!!.decorView as android.view.ViewGroup
        layout(decor)
        val expected = DateFormat.getDateTimeInstance(DateFormat.LONG, DateFormat.LONG)
            .apply { timeZone = tokyo }.format(Date(time))
        val texts = decor.descendants.filterIsInstance<ViewRootForTest>()
            .flatMap { nodes(it).asSequence() }
            .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().asSequence() }
            .map { it.text }.toList()
        assertTrue("Expected $expected in $texts", texts.any { expected in it })
        dialog.dismiss()
    }
}
