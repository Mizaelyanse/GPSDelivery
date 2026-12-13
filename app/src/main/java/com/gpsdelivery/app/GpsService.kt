package com.gpsdelivery.app

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager

object GpsState {
    @Volatile var running = false
    @Volatile var lat = 0.0
    @Volatile var lon = 0.0
    @Volatile var accuracy = -1f
    @Volatile var used = 0
    @Volatile var total = 0
    @Volatile var lastFixMs = 0L

    fun reset() {
        running = false
        lat = 0.0
        lon = 0.0
        accuracy = -1f
        used = 0
        total = 0
        lastFixMs = 0L
    }
}

class GpsService : Service(), LocationListener {

    private lateinit var lm: LocationManager
    private var wakeLock: PowerManager.WakeLock? = null

    private val gnss = object : GnssStatus.Callback() {
        override fun onSatelliteStatusChanged(status: GnssStatus) {
            var used = 0
            for (i in 0 until status.satelliteCount) {
                if (status.usedInFix(i)) used++
            }
            GpsState.used = used
            GpsState.total = status.satelliteCount
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            startAsForeground()
            if (!GpsState.running) startUpdates()
        } catch (e: Exception) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    private fun startAsForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "GPS Delivery", NotificationManager.IMPORTANCE_LOW)
        )
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val notification = Notification.Builder(this, CHANNEL)
            .setContentTitle("GPS Delivery ativo")
            .setContentText("Mantendo o GPS atualizado")
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } else {
            startForeground(1, notification)
        }
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun startUpdates() {
        GpsState.reset()
        lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, this)
        lm.registerGnssStatusCallback(gnss, Handler(Looper.getMainLooper()))
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "gpsdelivery:wl").apply {
            acquire(12 * 60 * 60 * 1000L)
        }
        GpsState.running = true
    }

    override fun onDestroy() {
        try {
            lm.removeUpdates(this)
            lm.unregisterGnssStatusCallback(gnss)
            wakeLock?.let { if (it.isHeld) it.release() }
        } catch (e: Exception) {
        }
        GpsState.reset()
        super.onDestroy()
    }

    override fun onLocationChanged(location: Location) {
        GpsState.lat = location.latitude
        GpsState.lon = location.longitude
        GpsState.accuracy = location.accuracy
        GpsState.lastFixMs = System.currentTimeMillis()
    }

    @Deprecated("Necessário em Androids antigos")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    override fun onProviderEnabled(provider: String?) {}
    override fun onProviderDisabled(provider: String?) {}

    companion object {
        private const val CHANNEL = "gps_delivery"
    }
}
