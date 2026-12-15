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
import android.net.Uri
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
import android.widget.ImageView
import android.widget.LinearLayout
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
            paint.color = Color.argb((40 + 180 * a).toInt(), 0, 0, 0)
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
    private lateinit var banner: TextView
    private lateinit var panel: TextView
    private lateinit var slotCorrida: SlotApp
    private lateinit var slotNavegacao: SlotApp

    private val deviceName: String = run {
        val m = Build.MANUFACTURER.replaceFirstChar { it.uppercase() }
        if (Build.MODEL.startsWith(Build.MANUFACTURER, ignoreCase = true)) {
            Build.MODEL
        } else {
            "$m ${Build.MODEL}"
        }
    }

    private val ticker = object : Runnable {
        override fun run() {
            if (GpsState.running) feed.push(makeLine())
            syncButton()
            syncPanel()
            refreshBanner()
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

        // Barras na cor da abertura; ficam brancas quando ela some
        setBarsColor(ORANGE)

        val root = FrameLayout(this)
        root.setBackgroundColor(Color.WHITE)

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
        // Coluna central: botão e, abaixo dele, os 2 atalhos de apps
        val center = LinearLayout(this)
        center.orientation = LinearLayout.VERTICAL
        center.gravity = Gravity.CENTER_HORIZONTAL
        center.addView(btn, LinearLayout.LayoutParams(dp(170), dp(60)))

        slotCorrida = SlotApp(
            this, "App de corrida", ORANGE,
            { AppsEscolhidos.corrida }, { AppsEscolhidos.corrida = it }
        )
        slotNavegacao = SlotApp(
            this, "App de navegação", ORANGE,
            { AppsEscolhidos.navegacao }, { AppsEscolhidos.navegacao = it }
        )
        val apps = LinearLayout(this)
        apps.orientation = LinearLayout.HORIZONTAL
        val left = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        left.setMargins(0, 0, dp(4), 0)
        val right = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        right.setMargins(dp(4), 0, 0, 0)
        apps.addView(slotCorrida, left)
        apps.addView(slotNavegacao, right)
        val appsParams = LinearLayout.LayoutParams(dp(230), ViewGroup.LayoutParams.WRAP_CONTENT)
        appsParams.setMargins(0, dp(16), 0, 0)
        center.addView(apps, appsParams)

        root.addView(
            center,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        )

        // Painel de dados, canto superior direito
        val panelBg = GradientDrawable()
        panelBg.setShape(GradientDrawable.RECTANGLE)
        panelBg.setCornerRadius(dp(6).toFloat())
        panelBg.setColor(Color.WHITE)
        panelBg.setStroke(dp(2), ORANGE)

        panel = TextView(this)
        panel.setTypeface(Typeface.MONOSPACE)
        panel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        panel.setTextColor(ORANGE)
        panel.setPadding(dp(10), dp(8), dp(10), dp(8))
        panel.background = panelBg
        val panelParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.END
        )
        panelParams.setMargins(0, dp(12), dp(12), 0)
        root.addView(panel, panelParams)
        syncPanel()

        // Aviso vermelho da permissão "o tempo todo"
        val bannerBg = GradientDrawable()
        bannerBg.setShape(GradientDrawable.RECTANGLE)
        bannerBg.setCornerRadius(dp(6).toFloat())
        bannerBg.setColor(RED)

        banner = TextView(this)
        banner.text = "ATENÇÃO: o app só funciona com a localização em " +
            "\"Permitir o tempo todo\".\nToque aqui para ativar."
        banner.setTextColor(Color.WHITE)
        banner.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        banner.setTypeface(Typeface.DEFAULT_BOLD)
        banner.gravity = Gravity.CENTER
        banner.setPadding(dp(16), dp(12), dp(16), dp(12))
        banner.background = bannerBg
        banner.setOnClickListener { openAppSettings() }
        val bannerParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM
        )
        bannerParams.setMargins(dp(16), 0, dp(16), dp(32))
        root.addView(banner, bannerParams)

        // Abertura: logo por 3 segundos, por cima de tudo
        val splash = FrameLayout(this)
        splash.setBackgroundColor(ORANGE)
        splash.isClickable = true
        val splashLogo = ImageView(this)
        splashLogo.setImageResource(R.drawable.logo_inicio)
        splashLogo.scaleType = ImageView.ScaleType.FIT_CENTER
        splash.addView(
            splashLogo,
            FrameLayout.LayoutParams(dp(240), dp(240), Gravity.CENTER)
        )
        root.addView(
            splash,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        setContentView(root)

        handler.postDelayed({
            splash.animate().alpha(0f).setDuration(300).withEndAction {
                splash.visibility = View.GONE
                setBarsColor(Color.WHITE)
                if (!prefs.getBoolean(KEY_TERMS, false)) showTerms()
            }.start()
        }, 3000)
    }

    @Suppress("DEPRECATION")
    private fun setBarsColor(color: Int) {
        window.statusBarColor = color
        window.navigationBarColor = color
        // Em fundo branco, ícones das barras escuros para continuarem visíveis
        val dv = window.decorView
        val light = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
            View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        dv.systemUiVisibility = if (color == Color.WHITE) {
            dv.systemUiVisibility or light
        } else {
            dv.systemUiVisibility and light.inv()
        }
    }

    override fun onResume() {
        super.onResume()
        // Permissões dos apps escolhidos podem ter mudado nas configurações
        slotCorrida.atualizar()
        slotNavegacao.atualizar()
        handler.post(ticker)
    }

    override fun onPause() {
        handler.removeCallbacks(ticker)
        super.onPause()
    }

    private fun syncPanel() {
        val on = GpsState.running
        val acc = GpsState.accuracy
        val visible = if (on) GpsState.total.toString() else "--"
        val used = if (on) GpsState.used.toString() else "--"
        val precision = if (on && acc >= 0) {
            String.format(Locale.US, "±%.0f m", acc)
        } else {
            "--"
        }
        panel.text = deviceName +
            "\nVisíveis: $visible" +
            "\nEm uso:   $used" +
            "\nPrecisão: $precision"
    }

    private fun refreshBanner() {
        val ok = hasBackground()
        banner.visibility = if (ok) View.GONE else View.VISIBLE
        btn.alpha = if (ok) 1f else 0.5f
    }

    private fun openAppSettings() {
        Toast.makeText(
            this,
            "Toque em Permissões > Localização > Permitir o tempo todo",
            Toast.LENGTH_LONG
        ).show()
        startActivity(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:$packageName")
            )
        )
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
            // Ao desligar, os apps escolhidos são desconectados
            AppsEscolhidos.limpar()
            slotCorrida.atualizar()
            slotNavegacao.atualizar()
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
        if (!hasBackground()) {
            askBackground()
            return
        }
        startGps()
    }

    private fun askBackground() {
        val first = !prefs.getBoolean(KEY_ASKED_BG, false)
        prefs.edit().putBoolean(KEY_ASKED_BG, true).apply()
        if (!first) {
            openAppSettings()
            return
        }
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
                .setNegativeButton("CANCELAR", null)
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
        refreshBanner()
        if (!granted(Manifest.permission.ACCESS_FINE_LOCATION)) {
            Toast.makeText(this, "Permita a localização precisa", Toast.LENGTH_LONG).show()
            return
        }
        if (requestCode == 1) {
            onToggle()
        } else if (requestCode == 2) {
            if (hasBackground()) {
                startGps()
            } else {
                Toast.makeText(
                    this,
                    "Ative \"Permitir o tempo todo\" para o app funcionar",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    companion object {
        private val ORANGE = Color.rgb(0xFC, 0x5C, 0x01)
        private val GREEN = Color.rgb(0, 160, 50)
        private val RED = Color.rgb(210, 20, 20)
        private const val KEY_TERMS = "terms_ok"
        private const val KEY_ASKED_BG = "asked_bg"

        private val TERMS = """
1. O que o app faz
O GPS Delivery mantém o GPS do seu aparelho ativo e atualizado enquanto estiver ligado, para ajudar a manter o sinal estável.

2. Dados utilizados
Sua localização (latitude, longitude e precisão) e informações do sinal de GPS, como o número de satélites. O modelo do seu aparelho é exibido apenas na sua tela e não é coletado. Para você escolher os atalhos de apps, o GPS Delivery lê a lista de apps instalados e se eles têm permissão de localização; isso fica só na memória do aparelho e é apagado ao desligar.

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
[SEU NOME] - [SEU E-MAIL]

Ao tocar em ACEITAR, você autoriza a coleta e o uso da sua localização para as finalidades acima, conforme a Lei Geral de Proteção de Dados (Lei 13.709/2018).
        """.trimIndent()
    }
}
