package com.gpsdelivery.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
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
    private lateinit var prefs: SharedPreferences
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

    private fun granted(p: String) =
        checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun hasBackground() =
        Build.VERSION.SDK_INT < 29 || granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("gpsdelivery", Context.MODE_PRIVATE)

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

        if (!prefs.getBoolean(KEY_TERMS, false)) showTerms()
    }

    override fun onResume() {
        super.onResume()
        handler.post(ticker)
    }

    override fun onPause() {
        handler.removeCallbacks(ticker)
        super.onPause()
    }

    private fun showTerms() {
        AlertDialog.Builder(this)
            .setTitle("Termos de uso e consentimento")
            .setMessage(TERMS)
            .setCancelable(false)
            .setPositiveButton("ACEITAR") { _, _ ->
                prefs.edit().putBoolean(KEY_TERMS, true).apply()
            }
            .setNegativeButton("RECUSAR") { _, _ -> finish() }
            .show()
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
        if (!prefs.getBoolean(KEY_TERMS, false)) {
            showTerms()
            return
        }
        if (!granted(Manifest.permission.ACCESS_FINE_LOCATION)) {
            val perms = mutableListOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
            if (Build.VERSION.SDK_INT >= 33) perms.add(Manifest.permission.POST_NOTIFICATIONS)
            requestPermissions(perms.toTypedArray(), 1)
            return
        }
        if (!hasBackground() && !prefs.getBoolean(KEY_ASKED_BG, false)) {
            askBackground()
            return
        }
        startGps()
    }

    private fun askBackground() {
        prefs.edit().putBoolean(KEY_ASKED_BG, true).apply()
        if (Build.VERSION.SDK_INT >= 30) {
            AlertDialog.Builder(this)
                .setTitle("Permitir o tempo todo")
                .setMessage(
                    "Para o GPS ficar estável com a tela bloqueada ou em outro app, " +
                        "na próxima tela escolha \"Permitir o tempo todo\"."
                )
                .setCancelable(false)
                .setPositiveButton("CONTINUAR") { _, _ ->
                    requestPermissions(
                        arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), 2
                    )
                }
                .setNegativeButton("AGORA NÃO") { _, _ -> startGps() }
                .show()
        } else {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), 2)
        }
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
        if (!granted(Manifest.permission.ACCESS_FINE_LOCATION)) {
            Toast.makeText(this, "Permita a localização precisa", Toast.LENGTH_LONG).show()
            return
        }
        if (requestCode == 1) {
            onToggle()
        } else if (requestCode == 2) {
            if (!hasBackground()) {
                Toast.makeText(
                    this,
                    "Sem \"o tempo todo\", o Android pode limitar o GPS em segundo plano",
                    Toast.LENGTH_LONG
                ).show()
            }
            startGps()
        }
    }

    companion object {
        private val GREEN = Color.rgb(0, 160, 50)
        private val RED = Color.rgb(210, 20, 20)
        private const val KEY_TERMS = "terms_ok"
        private const val KEY_ASKED_BG = "asked_bg"

        private val TERMS = """
1. O que o app faz
O GPS Delivery mantém o GPS do seu aparelho ativo e atualizado enquanto estiver ligado, para ajudar a manter o sinal estável.

2. Dados utilizados
Sua localização (latitude, longitude e precisão) e informações do sinal de GPS, como o número de satélites.

3. Finalidade
Somente manter o GPS estável e mostrar essas informações na tela do app.

4. Armazenamento e compartilhamento
Os dados são usados apenas no seu aparelho, em tempo real. O app não grava histórico, não envia sua localização a servidores e não a compartilha com terceiros.

5. Localização em segundo plano
Com a permissão "Permitir o tempo todo", o app continua lendo a localização com a tela bloqueada ou com outro app aberto, enquanto estiver ligado. Uma notificação fixa informa que ele está ativo.

6. Seu controle
Você pode desligar o app a qualquer momento pelo botão DESLIGAR, retirar a permissão nas configurações do Android ou desinstalar o aplicativo.

7. Sem garantias
O app não aumenta a potência do sinal de GPS e não garante mais corridas, entregas ou ganhos em aplicativos de terceiros. O resultado depende do aparelho, do local e desses aplicativos.

8. Responsável e contato
[Grupo Black Bloc software] - [Blackblock@outlook.com]

Ao tocar em ACEITAR, você autoriza a coleta e o uso da sua localização para as finalidades acima, conforme a Lei Geral de Proteção de Dados (Lei 13.709/2018).
        """.trimIndent()
    }
}
