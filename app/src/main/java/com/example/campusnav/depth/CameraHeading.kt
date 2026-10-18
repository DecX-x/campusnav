package com.example.campusnav.depth

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import java.io.Closeable
import kotlin.math.*

/** Align rear camera optical axis, not the phone's screen-top compass azimuth. */
class CameraHeading(context: Context) : SensorEventListener, Closeable {
    private val manager=context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val sensor=manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    @Volatile private var rawYaw:Double?=null
    @Volatile private var lastMs=0L
    @Volatile private var offset:Double?=null
    @Volatile private var trustworthy=false
    fun start(){sensor?.let { manager.registerListener(this,it,SensorManager.SENSOR_DELAY_GAME) }}
    fun align(mapHeading:Double):Boolean {
        val yaw=rawYaw?:return false
        if(!mapHeading.isFinite() || !trustworthy || SystemClock.elapsedRealtime()-lastMs>500)return false
        offset=DepthMath.normalize(mapHeading-yaw);return true
    }
    fun heading():Double? {
        val yaw=rawYaw?:return null;val correction=offset?:return null
        if(!trustworthy || SystemClock.elapsedRealtime()-lastMs>500)return null
        return DepthMath.normalize(yaw+correction)
    }
    override fun onSensorChanged(event: SensorEvent) {
        val r=FloatArray(9);SensorManager.getRotationMatrixFromVector(r,event.values)
        val east=-r[2].toDouble();val north=-r[5].toDouble()
        // The 2D bearing approximation requires near-level optical axis and upright portrait phone.
        trustworthy=hypot(east,north)>cos(Math.toRadians(15.0)) && r[7]>.85f && event.accuracy!=SensorManager.SENSOR_STATUS_UNRELIABLE
        rawYaw=Math.toDegrees(atan2(north,east));lastMs=SystemClock.elapsedRealtime()
    }
    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) { if(accuracy==SensorManager.SENSOR_STATUS_UNRELIABLE)trustworthy=false }
    override fun close(){manager.unregisterListener(this);offset=null;rawYaw=null}
}
