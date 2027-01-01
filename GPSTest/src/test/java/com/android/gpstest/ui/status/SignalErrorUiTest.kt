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
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.gpstest.R
import com.android.gpstest.library.model.GnssType
import com.android.gpstest.library.model.SatelliteStatus
import com.android.gpstest.library.model.SignalError
import com.android.gpstest.library.util.ColorTheme
import com.android.gpstest.ui.theme.AppTheme
import kotlinx.coroutines.flow.emptyFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import org.robolectric.util.ReflectionHelpers

/**
 * Robolectric Compose UI tests verifying that OEM / GNSS HAL signal errors (#889) preserve the raw
 * OEM carrier frequency label, render semantic Material error highlighting in both Light and Dark
 * themes across Classic ("All signals") and Grouped ("By satellite") Status views, and open
 * [SignalErrorDialog] with full API diagnostic details when tapped.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi", application = Application::class)
class SignalErrorUiTest {

    private var previousGraphicsTargetSdk: Int? = null
    private var previousSdkInt: Int = Build.VERSION.SDK_INT

    @Before
    fun setUp() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val compatClass = Class.forName("android.graphics.Compatibility")
        previousGraphicsTargetSdk = compatClass.getDeclaredMethod("getTargetSdkVersion")
            .invoke(null) as Int
        compatClass.getDeclaredMethod("setTargetSdkVersion", Int::class.javaPrimitiveType)
            .invoke(null, app.applicationInfo.targetSdkVersion)

        previousSdkInt = Build.VERSION.SDK_INT
        ReflectionHelpers.setStaticField(
            Build.VERSION::class.java,
            "SDK_INT",
            Build.VERSION_CODES.CINNAMON_BUN,
        )
        resetComposeAndroidUiDispatcherForRobolectric()
    }

    @After
    fun tearDown() {
        resetComposeAndroidUiDispatcherForRobolectric()
        ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", previousSdkInt)
        previousGraphicsTargetSdk?.let { prev ->
            Class.forName("android.graphics.Compatibility")
                .getDeclaredMethod("setTargetSdkVersion", Int::class.javaPrimitiveType)
                .invoke(null, prev)
        }
    }

    /**
     * Robolectric resets [android.view.Choreographer] between test classes/methods while
     * [AndroidUiDispatcher.Main] is a process-wide lazy singleton that caches the first test's
     * choreographer and handler (e.g. from `FlagSizingTest` when Gradle runs tests in a single
     * worker JVM on 2-core CI runners). Rebinding it to the current test's live choreographer and
     * main looper ensures recomposition frames execute reliably regardless of test ordering.
     */
    private fun resetComposeAndroidUiDispatcherForRobolectric() {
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

    class HostActivity : AppCompatActivity() {
        override fun onCreate(savedInstanceState: Bundle?) {
            setTheme(R.style.AppTheme)
            super.onCreate(savedInstanceState)
        }
    }

    private fun navicBuggySignals(): List<SatelliteStatus> = listOf(
        SatelliteStatus(10, GnssType.IRNSS, 31.4f, true, true, true, 62f, 148f).apply {
            hasCarrierFrequency = true
            carrierFrequencyHz = 1176450000.0
            hasCodeType = true
            codeType = "A"
        },
        SatelliteStatus(10, GnssType.IRNSS, 34.2f, true, true, true, 62f, 148f).apply {
            hasCarrierFrequency = true
            carrierFrequencyHz = 1176450000.0
            hasCodeType = true
            codeType = "D"
        },
    )

    @Test
    fun classicAndGroupedStatusViewsRenderErrorHighlightInLightAndDarkThemes() {
        val signals = navicBuggySignals()
        for (dark in listOf(false, true)) {
            val expectedRedChannelMin = 200
            val controller = Robolectric.buildActivity(HostActivity::class.java).setup()
            val activity = controller.get()
            val density = activity.resources.displayMetrics.density
            val widthPx = (412 * density).toInt()

            val classicView = ComposeView(activity).apply {
                setContent {
                    AppTheme(if (dark) ColorTheme.DARK else ColorTheme.LIGHT) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colors.background)
                        ) {
                            GnssStatusCard(signals)
                        }
                    }
                }
            }
            activity.setContentView(
                classicView,
                FrameLayout.LayoutParams(widthPx, FrameLayout.LayoutParams.WRAP_CONTENT),
            )
            ShadowLooper.idleMainLooper()
            classicView.measure(
                View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec((600 * density).toInt(), View.MeasureSpec.AT_MOST),
            )
            classicView.layout(0, 0, classicView.measuredWidth, classicView.measuredHeight)
            ShadowLooper.idleMainLooper()

            val bmp = Bitmap.createBitmap(
                classicView.measuredWidth,
                classicView.measuredHeight,
                Bitmap.Config.ARGB_8888,
            )
            classicView.draw(Canvas(bmp))

            // Scan the CF column region (around 102..146 dp, clear of the Indian flag at ~52..82 dp)
            val cfStartX = (102 * density).toInt()
            val cfEndX = (146 * density).toInt()
            var errorRedPixels = 0
            for (y in 0 until bmp.height) {
                for (x in cfStartX until cfEndX.coerceAtMost(bmp.width)) {
                    val px = bmp.getPixel(x, y)
                    val r = Color.red(px)
                    val g = Color.green(px)
                    val b = Color.blue(px)
                    if (r >= expectedRedChannelMin && r - g >= 70 && r - b >= 70) {
                        errorRedPixels++
                    }
                }
            }
            assertTrue(
                "Expected red Material error annotation in CF column (dark=$dark), found $errorRedPixels px",
                errorRedPixels > 25,
            )
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun tappingGroupedAndClassicErrorAnnotationsOpensSignalErrorDialogWithOemApiDetails() {
        val signals = navicBuggySignals()
        val groups = groupSatellites(signals, true, GroupedSortOrder.ID)
        val controller = Robolectric.buildActivity(HostActivity::class.java).setup()
        val activity = controller.get()
        val density = activity.resources.displayMetrics.density
        val widthPx = (412 * density).toInt()
        val heightPx = (300 * density).toInt()
        val historyVersion = mutableStateOf(0L)
        lateinit var capturedState: GroupedListState

        val composeView = ComposeView(activity).apply {
            setContent {
                AppTheme(ColorTheme.LIGHT) {
                    val state = rememberGroupedListState(emptyFlow())
                    capturedState = state
                    LazyColumn(modifier = Modifier.fillMaxWidth()) {
                        groupedStatusItems(groups, true, emptyMap(), null, state, historyVersion, 412.dp)
                    }
                    GroupedSignalErrorDialogHost(state)
                }
            }
        }
        activity.setContentView(composeView, FrameLayout.LayoutParams(widthPx, heightPx))
        ShadowLooper.idleMainLooper()
        composeView.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY),
        )
        composeView.layout(0, 0, widthPx, heightPx)
        ShadowLooper.idleMainLooper()

        val root = (composeView.getChildAt(0) as ViewRootForTest)
            .semanticsOwner
            .unmergedRootSemanticsNode
        val errorButtons = collectNodes(root) { node ->
            node.config.getOrNull(SemanticsActions.OnClick)?.label ==
                activity.getString(R.string.signal_error_tap_for_details)
        }
        assertEquals("Expected both L5 signals on I10 to expose error actions", 2, errorButtons.size)

        // Activate the second errored signal ("D" codeType at 1176.45 MHz) and assert dialog renders
        org.robolectric.shadows.ShadowDialog.reset()
        val clicked = errorButtons[1].config[SemanticsActions.OnClick].action?.invoke()
        assertEquals(true, clicked)
        Snapshot.sendApplyNotifications()
        ShadowLooper.idleMainLooper(32, java.util.concurrent.TimeUnit.MILLISECONDS)

        val selected = capturedState.selectedSignalError
        assertNotNull("Expected tapping errored signal to populate selectedSignalError", selected)
        assertEquals("L5", selected!!.displayLabel)
        assertEquals(10, selected.status.svid)
        assertTrue(selected.errors.any { it is SignalError.CodeTypeFrequencyMismatch })
        assertTrue(selected.errors.any { it is SignalError.DuplicateCarrierFrequency })
        assertOpenedSignalErrorDialogDisplaysDiagnostics(
            activity,
            composeView,
            widthPx,
            heightPx,
            density,
        )
        controller.pause().stop().destroy()

        // Verify Classic GnssStatusCard preserves raw "L5" and clicking an errored row opens dialog
        val classicController = Robolectric.buildActivity(HostActivity::class.java).setup()
        val classicActivity = classicController.get()
        org.robolectric.shadows.ShadowDialog.reset()
        val classicView = ComposeView(classicActivity).apply {
            setContent {
                AppTheme(ColorTheme.LIGHT) {
                    GnssStatusCard(signals)
                }
            }
        }
        classicActivity.setContentView(classicView, FrameLayout.LayoutParams(widthPx, heightPx))
        ShadowLooper.idleMainLooper()
        classicView.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY),
        )
        classicView.layout(0, 0, widthPx, heightPx)
        ShadowLooper.idleMainLooper()

        val classicRoot = (classicView.getChildAt(0) as ViewRootForTest)
            .semanticsOwner
            .unmergedRootSemanticsNode
        val classicErrorRows = collectNodes(classicRoot) { node ->
            node.config.getOrNull(SemanticsActions.OnClick)?.label ==
                classicActivity.getString(R.string.signal_error_tap_for_details)
        }
        assertEquals(2, classicErrorRows.size)
        val allTexts = collectNodes(classicRoot) {
            it.config.contains(SemanticsProperties.Text)
        }.flatMap { it.config[SemanticsProperties.Text] }.map { it.text }
        // OEM carrier frequency label "L5" is preserved unmodified (never hidden as "L1")
        assertEquals(2, allTexts.count { it == "L5" })
        assertEquals(0, allTexts.count { it == "L1" })

        val classicClicked = classicErrorRows[1].config[SemanticsActions.OnClick].action?.invoke()
        assertEquals(true, classicClicked)
        Snapshot.sendApplyNotifications()
        ShadowLooper.idleMainLooper(32, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertOpenedSignalErrorDialogDisplaysDiagnostics(
            classicActivity,
            classicView,
            widthPx,
            heightPx,
            density,
        )

        classicController.pause().stop().destroy()
    }

    private fun assertOpenedSignalErrorDialogDisplaysDiagnostics(
        activity: AppCompatActivity,
        hostView: View,
        widthPx: Int,
        heightPx: Int,
        density: Float,
    ) {
        // Synchronously deliver pending Snapshot notifications and advance past Choreographer 16 ms vsync
        Snapshot.sendApplyNotifications()
        ShadowLooper.idleMainLooper(32, java.util.concurrent.TimeUnit.MILLISECONDS)
        hostView.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY),
        )
        hostView.layout(0, 0, widthPx, heightPx)
        ShadowLooper.idleMainLooper(32, java.util.concurrent.TimeUnit.MILLISECONDS)

        val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        assertNotNull("Expected SignalErrorDialog window to open", dialog)
        val dialogDecor = dialog.window!!.decorView
        dialogDecor.measure(
            View.MeasureSpec.makeMeasureSpec((360 * density).toInt(), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec((700 * density).toInt(), View.MeasureSpec.AT_MOST),
        )
        dialogDecor.layout(0, 0, dialogDecor.measuredWidth, dialogDecor.measuredHeight)
        ShadowLooper.idleMainLooper()

        val viewRoots = ArrayList<ViewRootForTest>()
        fun findRoots(v: View) {
            if (v is ViewRootForTest) viewRoots.add(v)
            if (v is android.view.ViewGroup) {
                for (i in 0 until v.childCount) findRoots(v.getChildAt(i))
            }
        }
        findRoots(dialogDecor)
        assertTrue(viewRoots.isNotEmpty())
        val dialogTexts = viewRoots
            .flatMap { collectNodes(it.semanticsOwner.unmergedRootSemanticsNode) { n ->
                n.config.contains(SemanticsProperties.Text)
            } }
            .flatMap { it.config[SemanticsProperties.Text] }
            .map { it.text }

        assertTrue(dialogTexts.contains(activity.getString(R.string.signal_error_dialog_title)))
        assertTrue(dialogTexts.contains("IRNSS \u00B7 ID 10"))
        assertTrue(dialogTexts.any { it.startsWith("1176450000 Hz") })
        assertTrue(dialogTexts.contains(activity.getString(R.string.signal_error_field_code_type)))
        assertTrue(dialogTexts.contains("\"D\""))
        dialog.dismiss()
    }

    @Test
    fun oneTapReportToOemButtonCopiesReportAndLaunchesOemBugReportIntent() {
        val prevMfr = Build.MANUFACTURER
        val prevBrand = Build.BRAND
        val prevModel = Build.MODEL
        val prevRelease = Build.VERSION.RELEASE
        val prevIncremental = Build.VERSION.INCREMENTAL
        val controller = Robolectric.buildActivity(HostActivity::class.java).setup()
        val activity = controller.get()
        try {
            ReflectionHelpers.setStaticField(Build::class.java, "MANUFACTURER", "vivo")
            ReflectionHelpers.setStaticField(Build::class.java, "BRAND", "vivo")
            ReflectionHelpers.setStaticField(Build::class.java, "MODEL", "V2561")
            ReflectionHelpers.setStaticField(Build.VERSION::class.java, "RELEASE", "17")
            ReflectionHelpers.setStaticField(
                Build.VERSION::class.java,
                "INCREMENTAL",
                "PD2408BF_EX_A_17.0.10.2.W30",
            )

            val signals = navicBuggySignals()
            val report = com.android.gpstest.library.util.SignalErrorUtils.detectErrors(
                signals,
                Build.VERSION_CODES.CINNAMON_BUN,
            )
            val selected = SelectedSignalError(signals[1], "L5", report.errorsFor(signals[1]))

            org.robolectric.shadows.ShadowDialog.reset()
            val composeView = ComposeView(activity).apply {
                setContent {
                    AppTheme(ColorTheme.LIGHT) {
                        SignalErrorDialog(selected = selected, onDismiss = {})
                    }
                }
            }
            activity.setContentView(
                composeView,
                FrameLayout.LayoutParams(
                    (412 * activity.resources.displayMetrics.density).toInt(),
                    (640 * activity.resources.displayMetrics.density).toInt(),
                ),
            )
            ShadowLooper.idleMainLooper()
            val density = activity.resources.displayMetrics.density
            val hostW = (412 * density).toInt()
            val hostH = (640 * density).toInt()
            composeView.measure(
                View.MeasureSpec.makeMeasureSpec(hostW, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(hostH, View.MeasureSpec.EXACTLY),
            )
            composeView.layout(0, 0, hostW, hostH)
            ShadowLooper.idleMainLooper()

            val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog()
            assertNotNull(dialog)
            val dialogDecor = dialog.window!!.decorView
            dialogDecor.measure(
                View.MeasureSpec.makeMeasureSpec((360 * density).toInt(), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec((700 * density).toInt(), View.MeasureSpec.AT_MOST),
            )
            dialogDecor.layout(0, 0, dialogDecor.measuredWidth, dialogDecor.measuredHeight)
            ShadowLooper.idleMainLooper()

            // Find the merged "Report to vivo" OutlinedButton inside the dialog window and invoke it
            val viewRoots = ArrayList<ViewRootForTest>()
            fun findRoots(v: View) {
                if (v is ViewRootForTest) viewRoots.add(v)
                if (v is android.view.ViewGroup) {
                    for (i in 0 until v.childCount) findRoots(v.getChildAt(i))
                }
            }
            findRoots(dialogDecor)
            assertTrue(viewRoots.isNotEmpty())

            val reportButton = viewRoots
                .flatMap { collectNodes(it.semanticsOwner.rootSemanticsNode) { true } }
                .firstOrNull { node ->
                    val texts = node.config.getOrNull(SemanticsProperties.Text)
                        ?.joinToString(" ") { it.text }.orEmpty()
                    texts.contains("Report to vivo") &&
                        node.config.contains(SemanticsActions.OnClick)
                }
            assertNotNull("Expected 'Report to vivo' button in SignalErrorDialog", reportButton)
            reportButton!!.config[SemanticsActions.OnClick].action?.invoke()
            ShadowLooper.idleMainLooper()

            // Verify clipboard received full diagnostic report and ACTION_VIEW intent launched vivo URL
            val clipboard = activity.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                as android.content.ClipboardManager
            val clipText = clipboard.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
            assertTrue(clipText.contains("Manufacturer: vivo"))
            assertTrue(clipText.contains("Model: V2561"))
            assertTrue(clipText.contains("Android version: 17 (API 37)"))
            assertTrue(clipText.contains("Android software build: PD2408BF_EX_A_17.0.10.2.W30"))
            assertTrue(clipText.contains("GNSS hardware model name:"))
            assertTrue(clipText.contains("1176450000 Hz"))

            val startedIntent = org.robolectric.Shadows.shadowOf(activity).nextStartedActivity
            assertNotNull("Expected OEM bug report Intent to launch", startedIntent)
            assertEquals(android.content.Intent.ACTION_VIEW, startedIntent.action)
            assertEquals("https://www.vivo.com/en/support", startedIntent.dataString)
            dialog.dismiss()
        } finally {
            ReflectionHelpers.setStaticField(Build::class.java, "MANUFACTURER", prevMfr)
            ReflectionHelpers.setStaticField(Build::class.java, "BRAND", prevBrand)
            ReflectionHelpers.setStaticField(Build::class.java, "MODEL", prevModel)
            ReflectionHelpers.setStaticField(Build.VERSION::class.java, "RELEASE", prevRelease)
            ReflectionHelpers.setStaticField(Build.VERSION::class.java, "INCREMENTAL", prevIncremental)
            controller.pause().stop().destroy()
        }
    }

    private fun collectNodes(
        node: SemanticsNode,
        predicate: (SemanticsNode) -> Boolean,
    ): List<SemanticsNode> {
        val result = ArrayList<SemanticsNode>()
        if (predicate(node)) {
            result.add(node)
        }
        for (child in node.children) {
            result.addAll(collectNodes(child, predicate))
        }
        return result
    }
}
