/*
 * Copyright 2019-2021 Google LLC, Sean J. Barbeau
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.android.gpstest

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.Intent.FLAG_ACTIVITY_NEW_TASK
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.res.Configuration
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationManager
import android.os.BatteryManager
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.text.format.DateUtils
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationCompat.PRIORITY_LOW
import androidx.core.app.PendingIntentCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.flowWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.android.gpstest.Application.Companion.app
import com.android.gpstest.Application.Companion.prefs
import com.android.gpstest.io.CsvFileLogger
import com.android.gpstest.io.GpxFixContextCollector
import com.android.gpstest.io.GpxTrackRecorder
import com.android.gpstest.io.JsonFileLogger
import com.android.gpstest.library.util.CarrierFreqUtils
import com.android.gpstest.library.capabilities.SeenCapabilitiesTracker
import com.android.gpstest.library.data.LocationRepository
import com.android.gpstest.library.data.OsnmaRepository
import com.android.gpstest.library.model.SatelliteGroup
import com.android.gpstest.library.model.SatelliteMetadata
import com.android.gpstest.library.osnma.OsnmaCsvLog
import com.android.gpstest.library.osnma.OsnmaFailureMonitor
import com.android.gpstest.library.util.FormatUtils.toNotificationTitle
import com.android.gpstest.library.util.IOUtils.deleteOldFiles
import com.android.gpstest.library.util.IOUtils.forcePsdsInjection
import com.android.gpstest.library.util.IOUtils.forceTimeInjection
import com.android.gpstest.library.util.IOUtils.writeMeasurementToLogcat
import com.android.gpstest.library.util.IOUtils.writeNavMessageToAndroidStudio
import com.android.gpstest.library.util.IOUtils.writeNmeaToAndroidStudio
import com.android.gpstest.library.util.LibUIUtils.toNotificationSummary
import com.android.gpstest.library.util.PreferenceUtil
import com.android.gpstest.library.util.PreferenceUtil.isCsvLoggingEnabled
import com.android.gpstest.library.util.PreferenceUtil.isJsonLoggingEnabled
import com.android.gpstest.library.util.PreferenceUtil.writeAntennaInfoToFileCsv
import com.android.gpstest.library.util.PreferenceUtil.writeAntennaInfoToFileJson
import com.android.gpstest.library.util.PreferenceUtil.writeLocationToFile
import com.android.gpstest.library.util.PreferenceUtil.writeMeasurementToLogcat
import com.android.gpstest.library.util.PreferenceUtil.writeMeasurementsToFile
import com.android.gpstest.library.util.PreferenceUtil.writeNavMessageToFile
import com.android.gpstest.library.util.PreferenceUtil.writeNavMessageToLogcat
import com.android.gpstest.library.util.PreferenceUtil.writeNmeaTimestampToLogcat
import com.android.gpstest.library.util.PreferenceUtil.writeNmeaToAndroidMonitor
import com.android.gpstest.library.util.PreferenceUtil.writeNmeaToFile
import com.android.gpstest.library.util.PreferenceUtil.writeOrientationToFile
import com.android.gpstest.library.util.PreferenceUtil.writeOsnmaToFile
import com.android.gpstest.library.util.PreferenceUtil.writeStatusToFile
import com.android.gpstest.library.util.PreferenceUtils
import com.android.gpstest.library.util.SatelliteUtil.toSatelliteGroup
import com.android.gpstest.library.util.SatelliteUtil.toSatelliteStatus
import com.android.gpstest.osnma.OsnmaTimeSources
import com.android.gpstest.ui.MainActivity
import dagger.Lazy
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import java.io.File
import java.util.Date
import javax.inject.Inject

/**
 * Service tracks location, logs to files, and shows a notification to the user.
 *
 * Flows are kept active by this Service while it is bound and started.
 */
@AndroidEntryPoint
class ForegroundOnlyLocationService : LifecycleService() {
    /*
     * Checks whether the bound activity has really gone away (foreground service with notification
     * created) or simply orientation change (no-op).
     */
    private var configurationChange = false

    private var serviceRunningInForeground = false

    private val localBinder = LocalBinder()
    private var isBound = false
    private var isStarted = false
    private var isForeground = false
    private lateinit var notificationManager: NotificationManager

    // We save a local reference to last location and SatelliteStatus to create a Notification
    private var currentLocation: Location? = null
    private var currentSatellites: SatelliteGroup = SatelliteGroup(emptyMap(), SatelliteMetadata())

    /**
     * Opens the app from the notifications, like the launcher icon does. MainActivity is
     * singleInstance, so an existing instance is reused via onNewIntent() and keeps its state
     * (screen, view model and C/N0 history). ACTION_MAIN + CATEGORY_LAUNCHER keeps the back
     * behavior of an app started from the launcher (Android 12 and later: back moves the task to
     * the background instead of finishing the activity) if the activity has to be created again.
     *
     * Created once and reused, as buildNotification() runs about twice per second and every new
     * request code would register another PendingIntent with the system.
     */
    private val openActivityPendingIntent: PendingIntent? by lazy {
        PendingIntentCompat.getActivity(
            applicationContext,
            OPEN_ACTIVITY_REQUEST_CODE,
            Intent(this, MainActivity::class.java).apply {
                action = Intent.ACTION_MAIN
                addCategory(Intent.CATEGORY_LAUNCHER)
                flags = FLAG_ACTIVITY_NEW_TASK
            },
            PendingIntent.FLAG_UPDATE_CURRENT,
            false
        )
    }

    /** The notification's stop button; created once, like [openActivityPendingIntent] */
    private val stopServicePendingIntent: PendingIntent? by lazy {
        PendingIntentCompat.getService(
            applicationContext,
            STOP_SERVICE_REQUEST_CODE,
            Intent(this, ForegroundOnlyLocationService::class.java)
                .putExtra(EXTRA_CANCEL_LOCATION_TRACKING_FROM_NOTIFICATION, true),
            PendingIntent.FLAG_UPDATE_CURRENT,
            false
        )
    }

    // Repository of location data that the service will observe, injected via Hilt
    @Inject
    lateinit var repository: LocationRepository

    // Galileo OSNMA authentication of the navigation messages, injected via Hilt
    @Inject
    lateinit var osnmaRepository: OsnmaRepository

    // What the phone delivers, for the GNSS capabilities screen, injected via Hilt. The screen
    // needs Android 14, and what was seen is kept per Android build, so nothing recorded before
    // would ever be shown: null (and never created) below
    @Inject
    lateinit var seenCapabilitiesTracker: Lazy<SeenCapabilitiesTracker>
    private val seenCapabilities: SeenCapabilitiesTracker? by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            seenCapabilitiesTracker.get()
        } else {
            null
        }
    }

    // Get a reference to the Job from the Flow so we can stop it from UI events
    private var locationFlow: Job? = null
    private var nmeaFlow: Job? = null
    private var navMessageFlow: Job? = null
    private var measurementFlow: Job? = null
    private var antennaFlow: Job? = null
    private var gnssFlow: Job? = null
    private var sensorFlow: Job? = null
    private var osnmaFlow: Job? = null

    private val osnmaCsvLog = OsnmaCsvLog()
    private val osnmaFailureMonitor = OsnmaFailureMonitor()

    lateinit var csvFileLogger: CsvFileLogger
    lateinit var jsonFileLogger: JsonFileLogger
    lateinit var gpxTrackRecorder: GpxTrackRecorder
    private val gpxFixContext = GpxFixContextCollector()

    // Battery state for GPX track points; the system sends this whenever the level changes
    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            onBatteryChanged(intent)
        }
    }

    /** Air pressure for the track's elevation, only while a track records */
    private val pressureListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            gpxFixContext.onPressure(event.values[0])
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }
    private var gpxTickJob: Job? = null


    // Preference listener that will init the loggers if the user changes Settings while Service is running
    private val loggingSettingListener: SharedPreferences.OnSharedPreferenceChangeListener =
        PreferenceUtil.newFileLoggingListener(app, { initLogging() }, prefs)
    private var deletedFiles = false
    private var injectedAssistData = false

    override fun onCreate() {
        super.onCreate()
        Log.d(TAG, "onCreate()")
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        // An independent time source for the Galileo OSNMA time check, if the build flavor has one
        OsnmaTimeSources.install(applicationContext, osnmaRepository)

        csvFileLogger = CsvFileLogger(applicationContext)
        jsonFileLogger = JsonFileLogger(applicationContext)
        gpxTrackRecorder = GpxTrackRecorder(applicationContext, prefs)

        // The broadcast is sticky, so registering also returns the current state right away
        ContextCompat.registerReceiver(
            this,
            batteryReceiver,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )?.let { onBatteryChanged(it) }

        // Observe logging setting changes
        Application.prefs.registerOnSharedPreferenceChangeListener(loggingSettingListener)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.d(TAG, "onStartCommand()")

        val cancelLocationTrackingFromNotification =
            intent?.getBooleanExtra(EXTRA_CANCEL_LOCATION_TRACKING_FROM_NOTIFICATION, false)

        if (intent?.getBooleanExtra(EXTRA_STOP_GPX_RECORDING_FROM_NOTIFICATION, false) == true) {
            stopGpxRecording()
            if (!isStarted) {
                // Service was only started by this action, nothing else to do
                stopSelf()
            }
            return super.onStartCommand(intent, flags, START_NOT_STICKY)
        }

        if (cancelLocationTrackingFromNotification == true) {
            unsubscribeToLocationUpdates()
        } else {
            if (!isStarted) {
                isStarted = true
                GlobalScope.launch(Dispatchers.IO) {
                    initLogging()
                }
                try {
                    observeFlows()
                } catch (unlikely: Exception) {
                    PreferenceUtils.saveTrackingStarted(false, prefs)
                    Log.e(TAG, "Exception registering for updates: $unlikely")
                }

                // We may have been restarted by the system. Manage our lifetime accordingly.
                goForegroundOrStopSelf()
            }
        }

        // Tells the system to recreate the service after it's been killed.
        return super.onStartCommand(intent, flags, START_NOT_STICKY)
    }

    override fun onBind(intent: Intent): IBinder {
        super.onBind(intent)
        Log.d(TAG, "onBind()")
        configurationChange = false
        handleBind()
        return localBinder
    }

    override fun onRebind(intent: Intent) {
        Log.d(TAG, "onRebind()")

        // MainActivity (client) returns to the foreground and rebinds to service, so the service
        // can become a background services.
        //stopForeground(true)
        //serviceRunningInForeground = false
        configurationChange = false
        super.onRebind(intent)
        handleBind()
    }

    private fun handleBind() {
        if (!isBound) {
            isBound = true
            // Start ourself. This will begin collecting exercise state if we aren't already.
            //startService(Intent(this, this::class.java))
            // As long as a UI client is bound to us, we can hide the ongoing activity notification.
            //removeOngoingActivityNotification()
        }
    }


    override fun onUnbind(intent: Intent): Boolean {
        isBound = false
        lifecycleScope.launch {
            // Client can unbind because it went through a configuration change, in which case it
            // will be recreated and bind again shortly. Wait a few seconds, and if still not bound,
            // manage our lifetime accordingly.
            delay(UNBIND_DELAY_MILLIS)
            if (!isBound) {
                goForegroundOrStopSelf()
            }
        }
        // Allow clients to re-bind. We will be informed of this in onRebind().
        return true
    }

    override fun onDestroy() {
        Log.d(TAG, "onDestroy()")
        unregisterReceiver(batteryReceiver)
        stopGpxRecording(stopGnssIfIdle = false)
        stopLogging()
        super.onDestroy()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Write buffered track points when the system is short on memory and might kill us.
        // UI_HIDDEN just means the app went to the background, which is no reason to write early.
        if (level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
            level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND
        ) {
            gpxTrackRecorder.flush()
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        gpxTrackRecorder.flush()
    }

    /**
     * Starts recording a new GPX track. Location updates must already be running.
     * @return false if the track file could not be created
     */
    fun startGpxRecording(): Boolean {
        if (!gpxTrackRecorder.start()) {
            return false
        }
        startPressureUpdates()
        gpxTickJob?.cancel()
        gpxTickJob = lifecycleScope.launch {
            // Writes buffered points on schedule even when no fixes arrive
            while (isActive) {
                delay(GPX_TICK_MILLIS)
                gpxTrackRecorder.tick()
            }
        }
        refreshNotification()
        return true
    }

    /**
     * Writes buffered points and ends the current GPX track, if one is being recorded. If the app
     * isn't open and GNSS isn't set to run in the background, GNSS is stopped as well
     * ([stopGnssIfIdle]); it only kept running for the recording.
     */
    fun stopGpxRecording(stopGnssIfIdle: Boolean = true) {
        gpxTickJob?.cancel()
        gpxTickJob = null
        stopPressureUpdates()
        if (gpxTrackRecorder.isRecording) {
            gpxTrackRecorder.stop()
            refreshNotification()
            if (stopGnssIfIdle && !uiVisible && !PreferenceUtil.runInBackground(app, prefs)) {
                unsubscribeToLocationUpdates()
            }
        }
    }

    /** Called by the activity when it comes to the foreground (true) or leaves it (false) */
    fun setUiVisible(visible: Boolean) {
        uiVisible = visible
    }

    private fun onBatteryChanged(intent: Intent) {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        if (level < 0 || scale <= 0) return
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
        gpxFixContext.onBattery(level * 100 / scale, charging)
    }

    /** Reads the barometer, if the device has one, for the track's elevation */
    private fun startPressureUpdates() {
        val sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val barometer = sensorManager.getDefaultSensor(Sensor.TYPE_PRESSURE) ?: return
        sensorManager.registerListener(pressureListener, barometer, PRESSURE_PERIOD_US)
    }

    private fun stopPressureUpdates() {
        val sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        sensorManager.unregisterListener(pressureListener)
    }

    private fun refreshNotification() {
        if (isForeground) {
            notificationManager.notify(NOTIFICATION_ID, buildNotification(currentLocation, currentSatellites))
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        configurationChange = true
    }

    fun subscribeToLocationUpdates() {
        Log.d(TAG, "subscribeToLocationUpdates()")

        PreferenceUtils.saveTrackingStarted(true, prefs)

        // Binding to this service doesn't actually trigger onStartCommand(). That is needed to
        // ensure this Service can be promoted to a foreground service, i.e., the service needs to
        // be officially started (which we do here).
        try {
            ContextCompat.startForegroundService(applicationContext, Intent(applicationContext, ForegroundOnlyLocationService::class.java))
        } catch (e: Exception) {
            // Catch BackgroundServiceStartNotAllowedException/ForegroundServiceStartNotAllowedException (API 31+) and any other exceptions
            Log.e(TAG, "Failed to start service", e)
        }
    }

    fun unsubscribeToLocationUpdates() {
        Log.d(TAG, "unsubscribeToLocationUpdates()")

        try {
            stopGpxRecording(stopGnssIfIdle = false)
            cancelFlows()
            stopSelf()
            stopLogging()
            isStarted = false
            PreferenceUtils.saveTrackingStarted(false, prefs)
            removeOngoingActivityNotification()
            currentLocation = null
            currentSatellites = SatelliteGroup(emptyMap(), SatelliteMetadata())
        } catch (unlikely: SecurityException) {
            PreferenceUtils.saveTrackingStarted(true, prefs)
            Log.e(TAG, "Lost location permissions. Couldn't remove updates. $unlikely")
        }
    }

    @ExperimentalCoroutinesApi
    private fun observeFlows() {
        observeLocationFlow()
        observeGnssFlow()
        observeNmeaFlow()
        observeNavMessageFlow()
        observeMeasurementsFlow()
        observeSensorFlow()
        observeOsnmaFlow()
        // Whatever GnssCapabilities.hasAntennaInfo() says, like the measurements and navigation
        // messages: some phones don't declare what they deliver, and Android can report the
        // capabilities only after GNSS started
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            observeAntennaFlow()
        }
    }

    private fun cancelFlows() {
        locationFlow?.cancel()
        gnssFlow?.cancel()
        nmeaFlow?.cancel()
        navMessageFlow?.cancel()
        measurementFlow?.cancel()
        antennaFlow?.cancel()
        sensorFlow?.cancel()
        osnmaFlow?.cancel()
    }

    @ExperimentalCoroutinesApi
    private fun observeLocationFlow() {
        if (locationFlow?.isActive == true) {
            // If we're already observing updates, don't register again
            return
        }
        // Observe via Flow as they are generated by the repository
        locationFlow = repository.getLocations()
            .flowWithLifecycle(lifecycle, Lifecycle.State.STARTED)
            .onEach {
                //Log.d(TAG, "Service location: ${it.toNotificationTitle()}")
                currentLocation = it

                gpxTrackRecorder.onLocation(it, gpxFixContext.snapshot())

                // Show location in notification
                notificationManager.notify(
                    NOTIFICATION_ID,
                    buildNotification(it, currentSatellites)
                )

                GlobalScope.launch(Dispatchers.IO) {
                    if (writeLocationToFile(app, prefs)) {
                        initLogging()
                        csvFileLogger.onLocationChanged(it)
                    }
                }
            }
            .launchIn(lifecycleScope)
    }

    @ExperimentalCoroutinesApi
    private fun observeGnssFlow() {
        if (gnssFlow?.isActive == true) {
            // If we're already observing updates, don't register again
            return
        }
        // Observe locations via Flow as they are generated by the repository
        gnssFlow = repository.getGnssStatus()
            .flowWithLifecycle(lifecycle, Lifecycle.State.STARTED)
            .map { it.toSatelliteStatus() }
            .onEach {
                //Log.d(TAG, "Service SatelliteStatus: $it")
                // Note - this Flow needs to be active so the Activity/Fragments get TTFF
                // when it's created while the service is running in the background
                currentSatellites = it.toSatelliteGroup()
                // The signals tracked and used in the fix, for the GNSS capabilities screen
                seenCapabilities?.onSatellites(it)
                gpxFixContext.onSatellites(it)

                // Show location in notification
                notificationManager.notify(
                    NOTIFICATION_ID,
                    buildNotification(currentLocation, currentSatellites)
                )
                // Log Status
                GlobalScope.launch(Dispatchers.IO) {
                    if (writeStatusToFile(app, prefs)) {
                        initLogging()
                        csvFileLogger.onGnssStatusChanged(it, currentLocation)
                    }
                }
            }
            .launchIn(lifecycleScope)
    }

    @ExperimentalCoroutinesApi
    private fun observeNmeaFlow() {
        if (nmeaFlow?.isActive == true) {
            // If we're already observing updates, don't register again
            return
        }
        // Observe via Flow as they are generated by the repository
        nmeaFlow = repository.getNmea()
            .flowWithLifecycle(lifecycle, Lifecycle.State.STARTED)
            .onEach {
                //Log.d(TAG, "Service NMEA: $it")
                seenCapabilities?.onNmea()
                gpxFixContext.onNmea(it.message)
                GlobalScope.launch(Dispatchers.IO) {
                    if (writeNmeaToAndroidMonitor(app, prefs)) {
                        writeNmeaToAndroidStudio(
                            it.message,
                            if (writeNmeaTimestampToLogcat(app, prefs)) it.timestamp else Long.MIN_VALUE
                        )
                    }
                    if (writeNmeaToFile(app, prefs)) {
                        initLogging()
                        csvFileLogger.onNmeaReceived(it.timestamp, it.message)
                    }
                }
            }
            .launchIn(lifecycleScope)
    }

    @ExperimentalCoroutinesApi
    private fun observeNavMessageFlow() {
        if (navMessageFlow?.isActive == true) {
            // If we're already observing updates, don't register again
            return
        }
        // Observe via Flow as they are generated by the repository
        navMessageFlow = repository.getNavMessages()
            .flowWithLifecycle(lifecycle, Lifecycle.State.STARTED)
            .onEach {
                //Log.d(TAG, "Service nav message: $it")
                // Hand Galileo I/NAV pages to OSNMA right away: it uses the arrival time to work
                // out the Galileo System Time of each page
                osnmaRepository.onNavigationMessage(it)
                seenCapabilities?.onNavigationMessage(it.type)
                GlobalScope.launch(Dispatchers.IO) {
                    if (writeNavMessageToLogcat(app, prefs)) {
                        writeNavMessageToAndroidStudio(it)
                    }
                    if (writeNavMessageToFile(app, prefs)) {
                        initLogging()
                        csvFileLogger.onGnssNavigationMessageReceived(it)
                    }
                }
            }
            .launchIn(lifecycleScope)
    }

    @ExperimentalCoroutinesApi
    private fun observeMeasurementsFlow() {
        if (measurementFlow?.isActive == true) {
            // If we're already observing updates, don't register again
            return
        }
        // Observe via Flow as they are generated by the repository
        measurementFlow = repository.getMeasurements()
            .flowWithLifecycle(lifecycle, Lifecycle.State.STARTED)
            .onEach {
                //Log.d(TAG, "Service measurement: $it")
                // The receiver clock helps OSNMA time the Galileo pages
                osnmaRepository.onMeasurements(it)
                // Carrier phase, AGC etc., for the GNSS capabilities screen
                seenCapabilities?.onMeasurements(it)
                GlobalScope.launch(Dispatchers.IO) {
                    if (writeMeasurementToLogcat(app, prefs)) {
                        for (m in it.measurements) {
                            writeMeasurementToLogcat(m)
                        }
                    }
                    if (writeMeasurementsToFile(app, prefs)) {
                        initLogging()
                        csvFileLogger.onGnssMeasurementsReceived(it)
                    }
                }
            }
            .launchIn(lifecycleScope)
    }

    /**
     * Logs Galileo OSNMA results to the CSV file (if enabled) and warns the user when navigation
     * data fails authentication
     */
    private fun observeOsnmaFlow() {
        if (osnmaFlow?.isActive == true) {
            return
        }
        osnmaFlow = osnmaRepository.state
            .onEach { state ->
                gpxFixContext.onOsnma(state)
                val status = if (state.enabled) state.status else null
                val failed = osnmaFailureMonitor.check(status, SystemClock.elapsedRealtime())
                if (failed.isNotEmpty()) notifyOsnmaFailure(failed)
                if (status == null) {
                    osnmaCsvLog.reset()
                } else if (writeOsnmaToFile(app, prefs)) {
                    val now = System.currentTimeMillis()
                    val records = osnmaCsvLog.records(status, now) +
                        listOfNotNull(osnmaCsvLog.krootRecord(state.lastVerifiedKroot, now))
                    if (records.isNotEmpty()) {
                        GlobalScope.launch(Dispatchers.IO) {
                            initLogging()
                            csvFileLogger.onOsnmaRecords(records)
                        }
                    }
                }
            }
            .launchIn(lifecycleScope)
    }

    private fun notifyOsnmaFailure(svns: List<Int>) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                OSNMA_NOTIFICATION_CHANNEL,
                getString(R.string.osnma_failure_channel_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply { description = getString(R.string.osnma_failure_channel_description) }
            notificationManager.createNotificationChannel(channel)
        }
        val satellites = svns.joinToString(", ") { "E%02d".format(it) }
        val text = getString(R.string.osnma_failure_notification_text, satellites)
        val notification =
            NotificationCompat.Builder(applicationContext, OSNMA_NOTIFICATION_CHANNEL)
                .setContentTitle(getString(R.string.osnma_failure_notification_title))
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setSmallIcon(R.drawable.ic_sat_notification)
                .setColor(ContextCompat.getColor(this, R.color.colorPrimary))
                .setPriority(NotificationCompat.PRIORITY_HIGH) // For < API 26
                .setCategory(NotificationCompat.CATEGORY_ERROR)
                .setAutoCancel(true)
                .setContentIntent(openActivityPendingIntent)
                .build()
        try {
            notificationManager.notify(OSNMA_NOTIFICATION_ID, notification)
        } catch (e: SecurityException) {
            // Notification permission not granted (Android 13 and later)
            Log.w(TAG, "Can't post OSNMA warning: $e")
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    @ExperimentalCoroutinesApi
    private fun observeAntennaFlow() {
        if (antennaFlow?.isActive == true) {
            // If we're already observing updates, don't register again
            return
        }
        // Observe via Flow as they are generated by the repository
        antennaFlow = repository.getAntennas()
            .flowWithLifecycle(lifecycle, Lifecycle.State.STARTED)
            .onEach {
                //Log.d(TAG, "Service antennas: $it")
                // For the GNSS capabilities screen (on the main thread, like the other flows)
                seenCapabilities?.onAntennas(
                    it.size,
                    it.map { info -> CarrierFreqUtils.getCarrierFrequencyLabel(info) }
                        .filter { band -> band != CarrierFreqUtils.CF_UNKNOWN && band != CarrierFreqUtils.CF_UNSUPPORTED }
                )
                GlobalScope.launch(Dispatchers.IO) {
                    if (writeAntennaInfoToFileCsv(app, prefs) || writeAntennaInfoToFileJson(app, prefs)) {
                        initLogging()
                    }
                    if (writeAntennaInfoToFileCsv(app, prefs)) {
                        csvFileLogger.onGnssAntennaInfoReceived(it)
                    }
                    if (writeAntennaInfoToFileJson(app, prefs)) {
                        jsonFileLogger.onGnssAntennaInfoReceived(it)
                    }
                }
            }
            .launchIn(lifecycleScope)
    }

    @ExperimentalCoroutinesApi
    private fun observeSensorFlow() {
        if (sensorFlow?.isActive == true) {
            // If we're already observing updates, don't register again
            return
        }
        // Observe locations via Flow as they are generated by the repository
        sensorFlow = repository.getSensorUpdates()
            .flowWithLifecycle(lifecycle, Lifecycle.State.STARTED)
            .onEach {
                //Log.d(TAG, "Service sensor: orientation ${it.values[0]}, tilt ${it.values[1]}")
                gpxFixContext.onHeading(it.values[0])
                GlobalScope.launch(Dispatchers.IO) {
                    if (writeOrientationToFile(app, prefs)) {
                        initLogging()
                        csvFileLogger.onOrientationChanged(
                            it,
                            System.currentTimeMillis(),
                            SystemClock.elapsedRealtime()
                        )
                    }
                }
            }
            .launchIn(lifecycleScope)
    }

    private fun goForegroundOrStopSelf() {
        lifecycleScope.launch {
            // We may have been restarted by the system - check if we're still monitoring data
            if (PreferenceUtils.isTrackingStarted(prefs)) {
                // Monitoring GNSS data
                postOngoingActivityNotification()
            } else {
                // We have nothing to do, so we can stop.
                stopSelf()
                isStarted = false
            }
        }
    }

    private fun postOngoingActivityNotification() {
        if (!isForeground) {
            isForeground = true
            Log.d(TAG, "Posting ongoing activity notification")

            createNotificationChannel()
            startForeground(NOTIFICATION_ID, buildNotification(currentLocation, currentSatellites))
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val notificationChannel = NotificationChannel(
                NOTIFICATION_CHANNEL,
                getString(R.string.app_name),
                NotificationManager.IMPORTANCE_LOW
            )

            // Adds NotificationChannel to system. Attempting to create an
            // existing notification channel with its original values performs
            // no operation, so it's safe to perform the below sequence.
            notificationManager.createNotificationChannel(notificationChannel)
        }
    }

    /*
     * Generates a BIG_TEXT_STYLE Notification that represent latest location.
     */
    private fun buildNotification(location: Location?, satellites: SatelliteGroup): Notification {
        val titleText = satellites.toNotificationTitle(app)
        val locationText = location?.toNotificationSummary(app, prefs) ?: getString(R.string.no_location_text)
        val recording = GpxTrackRecorder.state.value
        val summaryText = if (recording.isRecording) {
            getString(
                R.string.gpx_recording_notification,
                DateUtils.formatElapsedTime((System.currentTimeMillis() - recording.startTime) / 1000),
                recording.pointCount
            ) + "\n" + locationText
        } else {
            locationText
        }

        // 2. Build the BIG_TEXT_STYLE.
        val bigTextStyle = NotificationCompat.BigTextStyle()
            .bigText(summaryText)
            .setBigContentTitle(titleText)

        // 3. Build and issue the notification (openActivityPendingIntent and
        // stopServicePendingIntent are created once per service, not per update).
        // Notification Channel Id is ignored for Android pre O (26).
        val notificationCompatBuilder =
            NotificationCompat.Builder(applicationContext, NOTIFICATION_CHANNEL)

        val builder = notificationCompatBuilder
            .setStyle(bigTextStyle)
            .setContentTitle(titleText)
            .setContentText(summaryText)
            .setSmallIcon(R.drawable.ic_sat_notification)
            .setColor(ContextCompat.getColor(this, R.color.colorPrimary))
            .setOngoing(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(PRIORITY_LOW) // For < API 26
            .setDefaults(NotificationCompat.DEFAULT_LIGHTS) // For < API 26
            .setContentIntent(openActivityPendingIntent)
            .addAction(
                R.drawable.ic_baseline_launch_24, getString(R.string.open),
                openActivityPendingIntent
            )
            .addAction(
                R.drawable.ic_baseline_cancel_24,
                getString(R.string.stop),
                stopServicePendingIntent
            )

        if (recording.isRecording) {
            val stopRecordingIntent = Intent(this, ForegroundOnlyLocationService::class.java).apply {
                putExtra(EXTRA_STOP_GPX_RECORDING_FROM_NOTIFICATION, true)
            }
            val stopRecordingPendingIntent = PendingIntentCompat.getService(
                applicationContext,
                REQUEST_CODE_STOP_GPX_RECORDING,
                stopRecordingIntent,
                PendingIntent.FLAG_UPDATE_CURRENT,
                false
            )
            builder.addAction(
                R.drawable.ic_baseline_stop_24,
                getString(R.string.gpx_record_stop),
                stopRecordingPendingIntent
            )
        }
        return builder.build()
    }

    private fun removeOngoingActivityNotification() {
        if (isForeground) {
            Log.d(TAG, "Removing ongoing activity notification")
            isForeground = false
            stopForeground(true)
        }
    }

    /**
     * Initialize and start logging if permissions have been granted.
     *
     * Note that this is called from each of the flows that log data, because when the user initially
     * enables logging in the settings the preference change callback happens before the user grants
     * file permissions. So we need to call this on each update in case the user just granted file
     * permissions but logging hasn't been started yet.
     */
    @Synchronized
    private fun initLogging() {
        // Inject time and/or PSDS to make sure timestamps and assistance are as updated as possible
        maybeInjectAssistData()

        val date = Date()
        if (!csvFileLogger.isStarted && isCsvLoggingEnabled(app, prefs)) {
            // User has granted permissions and has chosen to log at least one data type
            csvFileLogger.startLog(null, date)
        }

        if (!jsonFileLogger.isStarted && isJsonLoggingEnabled(app, prefs)) {
            jsonFileLogger.startLog(null, date)
        }
        maybeDeleteFiles()
    }

    private fun maybeInjectAssistData() {
        if (injectedAssistData) {
            // Only inject once per logging session
            return
        }
        val locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        if (PreferenceUtil.injectTimeWhenLogging(app, prefs)) {
            forceTimeInjection(app, locationManager)
        }
        if (PreferenceUtil.injectPsdsWhenLogging(app, prefs)) {
            forcePsdsInjection(app, locationManager)
        }
        injectedAssistData = true
    }

    private fun maybeDeleteFiles() {
        if (deletedFiles) {
            // If we've already deleted files on this application execution, don't do it again
            return
        }
        if (csvFileLogger.isStarted || jsonFileLogger.isStarted) {
            // Base directories should be the same, so we only need one of the two (whichever is logging) to clear old files
            var baseDirectory: File = csvFileLogger.baseDirectory
            if (baseDirectory == null) {
                baseDirectory = jsonFileLogger.baseDirectory
            }
            deleteOldFiles(baseDirectory, csvFileLogger.file, jsonFileLogger.file)
            deletedFiles = true
        }
    }

    private fun stopLogging() {
        csvFileLogger.close()
        jsonFileLogger.close()
    }

    /**
     * Class used for the client Binder.  Since this service runs in the same process as its
     * clients, we don't need to deal with IPC.
     */
    inner class LocalBinder : Binder() {
        val service: ForegroundOnlyLocationService
            get() = this@ForegroundOnlyLocationService
    }

    companion object {
        private const val TAG = "LocationService"

        private const val PACKAGE_NAME = "com.android.gpstest"

        private const val EXTRA_CANCEL_LOCATION_TRACKING_FROM_NOTIFICATION =
            "$PACKAGE_NAME.extra.CANCEL_LOCATION_TRACKING_FROM_NOTIFICATION"

        private const val EXTRA_STOP_GPX_RECORDING_FROM_NOTIFICATION =
            "$PACKAGE_NAME.extra.STOP_GPX_RECORDING_FROM_NOTIFICATION"

        private const val REQUEST_CODE_STOP_GPX_RECORDING = 4711

        /**
         * True while one of the app's screens is in the foreground. Here, so the Known issues screen
         * can set it too, which isn't bound to the service
         */
        @Volatile
        var uiVisible = false

        private const val GPX_TICK_MILLIS = 15_000L

        /** Barometer readings every 200 ms; they're averaged per fix */
        private const val PRESSURE_PERIOD_US = 200_000

        private const val NOTIFICATION_ID = 12345678

        private const val NOTIFICATION_CHANNEL = "gsptest_channel_01"

        private const val OSNMA_NOTIFICATION_ID = 12345679

        private const val OSNMA_NOTIFICATION_CHANNEL = "gpstest_osnma_warnings"

        private const val UNBIND_DELAY_MILLIS = 3_000L

        // Fixed request codes, so the PendingIntents are reused
        private const val OPEN_ACTIVITY_REQUEST_CODE = 0
        private const val STOP_SERVICE_REQUEST_CODE = 1

        /**
         * Stops tracking without a bound activity, the same way as the notification's stop
         * button. Used by the Known issues screen when the user leaves the app from it and
         * MainActivity, which normally stops GNSS, is gone.
         */
        fun stopTracking(context: Context) {
            try {
                context.startService(
                    Intent(context, ForegroundOnlyLocationService::class.java)
                        .putExtra(EXTRA_CANCEL_LOCATION_TRACKING_FROM_NOTIFICATION, true)
                )
            } catch (e: IllegalStateException) {
                // Android doesn't allow starting a service from the background. With a running
                // foreground service the app isn't in the background, so this is unlikely
                Log.e(TAG, "Couldn't stop tracking", e)
            }
        }
    }
}
