package com.gpsdelivery.app

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class FeedView(context: Context) : View(context) {

    private class Line(val text: String, val born: Long)

    private val lines = ArrayList<Line>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val speed = 0.12f
    private val lineHeight: Float

    init {
        paint.typeface = Typeface.MONOSPACE
        paint.textSize = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP, 11f, resources.displayMetrics
        )
        lineHeight = paint.textSize * 1.7f
    }

    val intervalMs: Long
        get() = (lineHeight / speed).toLong()

    fun push(text: String) {
        lines.add(Line(text, SystemClock.uptimeMillis()))
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        val h = height.toFloat()
        val margin = 8f * resources.displayMetrics.density
        val iter = lines.iterator()
        while (iter.hasNext()) {
            val l = iter.next()
            val y = h - (now - l.born) * speed
            if (y < -lineHeight) {
                iter.remove()
                continue
            }
            val a = (y / h).coerceIn(0f, 1f)
            paint.color = Color.argb((40 + 180 * a).toInt(), 255, 255, 255)
            canvas.drawText(l.text, margin, y, paint)
        }
        if (lines.isNotEmpty()) postInvalidateOnAnimation()
    }
}

class MainActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private val clock = SimpleDateFormat("HH:mm:ss.S", Locale.US)
    private lateinit var feed: FeedView
    private lateinit var btn: TextView
    private lateinit var box: GradientDrawable

    private val ticker = object : Runnable {
        override fun run() {
            if (GpsState.running) feed.push(makeLine())
            syncButton()
            handler.postDelayed(this, feed.intervalMs)
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK

        val root = FrameLayout(this)
        root.setBackgroundColor(Color.BLACK)

        feed = FeedView(this)
        root.addView(
            feed,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        box = GradientDrawable()
        box.setShape(GradientDrawable.RECTANGLE)
        box.setCornerRadius(dp(6).toFloat())
        box.setColor(GREEN)

        btn = TextView(this)
        btn.text = "LIGAR"
        btn.setTextColor(Color.WHITE)
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        btn.setTypeface(Typeface.DEFAULT_BOLD)
        btn.gravity = Gravity.CENTER
        btn.background = box
        btn.setOnClickListener { onToggle() }
        root.addView(btn, FrameLayout.LayoutParams(dp(170), dp(60), Gravity.CENTER))

        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        handler.post(ticker)
    }

    override fun onPause() {
        handler.removeCallbacks(ticker)
        super.onPause()
    }

    private fun syncButton() {
        if (GpsState.running) {
            box.setColor(RED)
            btn.text = "DESLIGAR"
        } else {
            box.setColor(GREEN)
            btn.text = "LIGAR"
        }
    }

    private fun makeLine(): String {
        val t = clock.format(Date())
        return if (GpsState.lastFixMs > 0) {
            String.format(
                Locale.US, "%s %.6f %.6f ±%.0fm %d/%d",
                t, GpsState.lat, GpsState.lon, GpsState.accuracy,
                GpsState.used, GpsState.total
            )
        } else {
            "$t aguardando sinal... ${GpsState.used}/${GpsState.total}"
        }
    }

    private fun onToggle() {
        if (GpsState.running) {
            stopService(Intent(this, GpsService::class.java))
            GpsState.reset()
            syncButton()
            return
        }
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED
        ) {
            val perms = mutableListOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
            if (Build.VERSION.SDK_INT >= 33) perms.add(Manifest.permission.POST_NOTIFICATIONS)
            requestPermissions(perms.toTypedArray(), 1)
            return
        }
        startGps()
    }

    private fun startGps() {
        val lm = getSystemService(LOCATION_SERVICE) as LocationManager
        if (!lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            Toast.makeText(this, "Ligue a localização do celular", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            return
        }
        startForegroundService(Intent(this, GpsService::class.java))
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
            == PackageManager.PERMISSION_GRANTED
        ) {
            startGps()
        } else {
            Toast.makeText(this, "Permita a localização precisa", Toast.LENGTH_LONG).show()
        }
    }

    companion object {
        private val GREEN = Color.rgb(0, 160, 50)
        private val RED = Color.rgb(210, 20, 20)
    }
}
