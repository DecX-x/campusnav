package com.example.campusnav.sensors

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.campusnav.BuildConfig
import java.io.Closeable

data class LiveSensorInfo(
    val name: String,
    val type: Int,
    val available: Boolean,
    val registered: Boolean,
)

data class LiveSensorReading(
    val name: String,
    val type: Int,
    val timestampNs: Long,
    val values: List<Float>,
)

data class LiveLocationFix(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val provider: String,
    val elapsedRealtimeNs: Long,
)

data class LiveEnvironmentSnapshot(
    val sensors: List<LiveSensorInfo> = emptyList(),
    val latestReadings: List<LiveSensorReading> = emptyList(),
    val location: LiveLocationFix? = null,
    val steps: Long = 0,
    val stepSource: String = "Belum aktif",
    val stepsReady: Boolean = false,
    val stepEpoch: Long = 0,
    val message: String = "",
)

/**
 * Foreground-only, read-only location/motion monitor for testing navigation.
 * It requests location only while started, subscribes to common continuous
 * sensors, prefers Android's step sensors, and falls back to a clearly marked
 * accelerometer heuristic when step sensors are unavailable.
 */
class LiveEnvironmentMonitor(
    context: Context,
    private val onUpdate: (LiveEnvironmentSnapshot) -> Unit,
) : SensorEventListener, Closeable {
    private data class SensorSample(val name: String, val timestampNs: Long, val values: FloatArray)

    private val appContext = context.applicationContext
    private val sensorManager = appContext.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val locationManager = appContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val lock = Any()
    private val latest = linkedMapOf<Int, SensorSample>()
    private val registered = mutableSetOf<Sensor>()
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var locationListener: LocationListener? = null
    private var running = false
    private var locationFix: LiveLocationFix? = null
    private var stepCount = 0L
    private var stepSource = "Sensor langkah tidak tersedia"
    private var stepCounterBaseline: Float? = null
    private var stepEpoch = 0L
    private val fallbackStepDetector = AdaptiveStepDetector()
    private var hardwareStepCounterRegistered = false
    private var hardwareStepDetectorRegistered = false
    private var linearAccelerationRegistered = false
    private var lastLinearAccelerationNs = Long.MIN_VALUE
    private var lastPublishNs = 0L
    private var inventory = emptyList<LiveSensorInfo>()
    private var activityRecognitionGranted = false

    @Synchronized
    fun start(activityRecognitionGranted: Boolean) {
        if (running) return
        running = true
        stepEpoch++
        stepCount = 0L
        stepCounterBaseline = null
        fallbackStepDetector.reset()
        lastLinearAccelerationNs = Long.MIN_VALUE
        synchronized(lock) {
            latest.clear()
            locationFix = null
            lastPublishNs = 0L
        }
        this.activityRecognitionGranted = activityRecognitionGranted
        val worker = HandlerThread("CampusNav-SensorFusion").apply { start() }
        thread = worker
        val workerHandler = Handler(worker.looper)
        handler = workerHandler

        val available = sensorManager.getSensorList(Sensor.TYPE_ALL)
        val requestedTypes = buildSet {
            add(Sensor.TYPE_ACCELEROMETER)
            add(Sensor.TYPE_GYROSCOPE)
            add(Sensor.TYPE_MAGNETIC_FIELD)
            add(Sensor.TYPE_LINEAR_ACCELERATION)
            add(Sensor.TYPE_GRAVITY)
            add(Sensor.TYPE_ROTATION_VECTOR)
            add(Sensor.TYPE_LIGHT)
            add(Sensor.TYPE_PROXIMITY)
            if (activityRecognitionGranted) {
                if (available.any { it.type == Sensor.TYPE_STEP_COUNTER }) add(Sensor.TYPE_STEP_COUNTER)
                if (available.any { it.type == Sensor.TYPE_STEP_DETECTOR }) add(Sensor.TYPE_STEP_DETECTOR)
            }
        }
        val targets = available.filter { it.type in requestedTypes && it.reportingMode != Sensor.REPORTING_MODE_ONE_SHOT }

        val statusBySensor = mutableListOf<LiveSensorInfo>()
        for (sensor in available) {
            if (sensor.reportingMode == Sensor.REPORTING_MODE_ONE_SHOT) {
                statusBySensor += LiveSensorInfo(sensor.name, sensor.type, true, false)
                continue
            }
            val shouldRegister = sensor.type in requestedTypes
            val periodUs = when (sensor.type) {
                Sensor.TYPE_ACCELEROMETER, Sensor.TYPE_LINEAR_ACCELERATION,
                Sensor.TYPE_GRAVITY, Sensor.TYPE_GYROSCOPE, Sensor.TYPE_ROTATION_VECTOR,
                Sensor.TYPE_STEP_COUNTER, Sensor.TYPE_STEP_DETECTOR -> 20_000
                else -> 100_000
            }.coerceAtLeast(sensor.minDelay.coerceAtLeast(0))
            val accepted = if (shouldRegister) runCatching {
                sensorManager.registerListener(this, sensor, periodUs, workerHandler)
            }.getOrDefault(false) else false
            if (accepted) registered += sensor
            statusBySensor += LiveSensorInfo(sensor.name, sensor.type, true, accepted)
        }
        inventory = statusBySensor
        hardwareStepCounterRegistered = registered.any { it.type == Sensor.TYPE_STEP_COUNTER }
        hardwareStepDetectorRegistered = registered.any { it.type == Sensor.TYPE_STEP_DETECTOR }
        if (BuildConfig.DEBUG) Log.i("CampusNavSteps", "registered detector=$hardwareStepDetectorRegistered counter=$hardwareStepCounterRegistered epoch=$stepEpoch")
        linearAccelerationRegistered = registered.any { it.type == Sensor.TYPE_LINEAR_ACCELERATION }
        if (linearAccelerationRegistered) lastLinearAccelerationNs = SystemClock.elapsedRealtimeNanos()
        val gravityRegistered = registered.any { it.type == Sensor.TYPE_GRAVITY }
        val accelerometerRegistered = registered.any { it.type == Sensor.TYPE_ACCELEROMETER }
        stepSource = when {
            hardwareStepDetectorRegistered -> "Sensor pendeteksi langkah Android"
            hardwareStepCounterRegistered -> "Sensor penghitung langkah Android"
            linearAccelerationRegistered && gravityRegistered -> "Akselerometer linear + gravitasi (estimasi)"
            linearAccelerationRegistered -> "Akselerometer linear (estimasi)"
            accelerometerRegistered && gravityRegistered -> "Akselerometer + gravitasi (estimasi)"
            accelerometerRegistered -> "Akselerometer (estimasi)"
            else -> "Sensor langkah tidak berhasil diregistrasi"
        }
        if (!activityRecognitionGranted && !hardwareStepCounterRegistered && !hardwareStepDetectorRegistered) {
            stepSource += "; izin sensor langkah tidak diberikan"
        }

        val fine = ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val locationGranted = fine || coarse
        if (locationGranted) startLocationUpdates(workerHandler, fine)
        publish(force = true, message = if (locationGranted) "Telemetry langsung aktif" else "Sensor aktif; izin lokasi belum diberikan")
    }

    @Synchronized
    private fun startLocationUpdates(workerHandler: Handler, finePermission: Boolean) {
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                synchronized(lock) {
                    locationFix = LiveLocationFix(
                        latitude = location.latitude,
                        longitude = location.longitude,
                        accuracyMeters = if (location.hasAccuracy()) location.accuracy else Float.NaN,
                        provider = location.provider ?: "unknown",
                        elapsedRealtimeNs = location.elapsedRealtimeNanos,
                    )
                }
                publish()
            }
        }
        locationListener = listener
        val providers = buildList {
            if (finePermission && runCatching { locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false)) {
                add(LocationManager.GPS_PROVIDER)
            }
            if (runCatching { locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) }.getOrDefault(false)) {
                add(LocationManager.NETWORK_PROVIDER)
            }
        }
        for (provider in providers) {
            try {
                locationManager.requestLocationUpdates(provider, 1000L, 0f, listener, workerHandler.looper)
            } catch (_: SecurityException) {
                publish(message = "Izin lokasi dicabut; pembaruan lokasi dihentikan")
            } catch (_: IllegalArgumentException) {
                publish(message = "Provider lokasi tidak tersedia")
            }
        }
        if (providers.isEmpty()) publish(message = "Izin ada, tetapi provider lokasi tidak aktif")
    }

    override fun onSensorChanged(event: SensorEvent) {
        val stepStateChanged = synchronized(lock) {
            val previousStepCount = stepCount
            val counterWasReady = stepCounterBaseline != null
            val type = event.sensor.type
            val previous = latest[type]
            val values = previous?.values?.takeIf { it.size == event.values.size }
                ?: FloatArray(event.values.size)
            event.values.copyInto(values)
            latest[type] = SensorSample(event.sensor.name, event.timestamp, values)
            when (type) {
                Sensor.TYPE_STEP_COUNTER -> {
                    if (BuildConfig.DEBUG) Log.d("CampusNavSteps", "counter event detectorPreferred=$hardwareStepDetectorRegistered")
                    if (hardwareStepCounterRegistered && !hardwareStepDetectorRegistered) {
                        val total = event.values.firstOrNull() ?: 0f
                        val baseline = stepCounterBaseline
                        if (baseline == null) stepCounterBaseline = total
                        else stepCount = (total - baseline).toLong().coerceAtLeast(0)
                    }
                }
                Sensor.TYPE_STEP_DETECTOR -> {
                    if (hardwareStepDetectorRegistered) {
                        stepCount++
                        if (BuildConfig.DEBUG) Log.i("CampusNavSteps", "detector event count=$stepCount epoch=$stepEpoch")
                    }
                }
                Sensor.TYPE_LINEAR_ACCELERATION -> {
                    lastLinearAccelerationNs = event.timestamp
                    if (!hardwareStepCounterRegistered && !hardwareStepDetectorRegistered && event.values.size >= 3) {
                        val gravity = gravityReading(event.timestamp)
                        if (fallbackStepDetector.addLinearAcceleration(
                                event.timestamp,
                                event.values,
                                gravity?.timestampNs,
                                gravity?.values,
                            )
                        ) stepCount++
                    }
                }
                Sensor.TYPE_ACCELEROMETER -> {
                    val linearIsFresh = linearAccelerationRegistered && lastLinearAccelerationNs != Long.MIN_VALUE &&
                        event.timestamp - lastLinearAccelerationNs <= LINEAR_ACCELERATION_STALE_NS
                    if (!hardwareStepCounterRegistered && !hardwareStepDetectorRegistered && !linearIsFresh) {
                        val gravity = gravityReading(event.timestamp)
                        if (fallbackStepDetector.addAccelerometer(
                                event.timestamp,
                                event.values,
                                gravity?.timestampNs,
                                gravity?.values,
                            )
                        ) stepCount++
                    }
                }
            }
            stepCount != previousStepCount || (stepCounterBaseline != null) != counterWasReady
        }
        // Do not let the telemetry rate limit delay a step or counter readiness.
        // Continuous sensor snapshots remain throttled as before.
        publish(force = stepStateChanged)
    }

    private fun gravityReading(timestampNs: Long): SensorSample? =
        latest[Sensor.TYPE_GRAVITY]?.takeIf {
            kotlin.math.abs(timestampNs - it.timestampNs) <= GRAVITY_READING_MAX_AGE_NS
        }

    private companion object {
        const val LINEAR_ACCELERATION_STALE_NS = 750_000_000L
        const val GRAVITY_READING_MAX_AGE_NS = 150_000_000L
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun publish(force: Boolean = false, message: String? = null) {
        val now = SystemClock.elapsedRealtimeNanos()
        val snapshot = synchronized(lock) {
            if (!force && now - lastPublishNs < 250_000_000L) return
            lastPublishNs = now
            LiveEnvironmentSnapshot(
                sensors = inventory,
                latestReadings = latest.map { (type, sample) ->
                    LiveSensorReading(sample.name, type, sample.timestampNs, sample.values.toList())
                }.sortedBy { it.name },
                location = locationFix,
                steps = stepCount,
                stepSource = stepSource,
                stepsReady = hardwareStepDetectorRegistered || (hardwareStepCounterRegistered && stepCounterBaseline != null) ||
                    (!hardwareStepCounterRegistered && !hardwareStepDetectorRegistered && registered.any { it.type == Sensor.TYPE_LINEAR_ACCELERATION || it.type == Sensor.TYPE_ACCELEROMETER }),
                stepEpoch = stepEpoch,
                message = message.orEmpty(),
            )
        }
        onUpdate(snapshot)
    }

    @Synchronized
    override fun close() {
        if (!running) return
        running = false
        sensorManager.unregisterListener(this)
        locationListener?.let { listener -> runCatching { locationManager.removeUpdates(listener) } }
        locationListener = null
        registered.clear()
        thread?.quitSafely()
        thread = null
        handler = null
    }
}
