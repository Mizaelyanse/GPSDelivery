package com.gpsdelivery.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.SpannableStringBuilder
import android.text.TextUtils
import android.text.style.ImageSpan
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

class MainActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private val clock = SimpleDateFormat("HH:mm:ss", Locale.US)
    private lateinit var prefs: SharedPreferences
    private lateinit var ceu: CeuView
    private lateinit var barras: BarrasSistemas
    private lateinit var veredito: TextView
    private lateinit var linhaAoVivo: TextView
    private var sensores: SensorManager? = null
    private var bussola: Sensor? = null
    /** Para onde o celular aponta (graus do norte verdadeiro), suavizado; null = sem bússola. */
    private var rumo: Float? = null
    /** Declinação magnética do local (norte da bússola -> norte verdadeiro). */
    private var declinacao = 0f
    private lateinit var btn: TextView
    private lateinit var box: GradientDrawable
    private lateinit var banner: TextView
    private lateinit var gate: FrameLayout
    private lateinit var title: TextView
    private lateinit var quality: TextView
    private lateinit var aviso: TextView
    private var avisoAcao: (() -> Unit)? = null
    private var ticks = 0
    private lateinit var stats: TextView
    private lateinit var root: FrameLayout
    private lateinit var topBg: GradientDrawable
    private lateinit var feedBg: GradientDrawable
    private lateinit var avisoBg: GradientDrawable
    private lateinit var termometro: Termometro
    private lateinit var termoCaixa: View
    private lateinit var tempValor: TextView
    private lateinit var tempRotulo: TextView
    private lateinit var tempoRotulo: TextView
    private lateinit var tempoValor: TextView
    /** A abertura já terminou (ou foi pulada). */
    private var aberturaFeita = false


    private val ticker = object : Runnable {
        override fun run() {
            syncButton()
            syncCeu()
            // Resumo do turno desligado pela notificação
            if (aberturaFeita) {
                GpsState.resumoPendente?.let { (t, b, a) ->
                    GpsState.resumoPendente = null
                    showResumo(t, b, a)
                }
            }
            syncPanel()
            refreshBanner()
            // Diagnóstico a cada ~2 s (consultas ao sistema)
            if (ticks % 20 == 0) {
                checkDiagnostico()
                syncTemperatura()
            }
            // Declinação magnética do local, a cada ~1 min (corrige a bússola)
            if (ticks % 600 == 0 && GpsState.lastFixMs > 0) {
                declinacao = GeomagneticField(
                    GpsState.lat.toFloat(), GpsState.lon.toFloat(), 0f, System.currentTimeMillis()
                ).declination
            }
            // Dia ou noite: confere o relógio a cada ~5 s
            if (ticks % 50 == 0 && Tema.calcular() != Tema.noite) {
                Tema.noite = !Tema.noite
                aplicarTema()
            }
            ticks++
            handler.postDelayed(this, TICK_MS)
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun granted(p: String) =
        checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun hasFine() = granted(Manifest.permission.ACCESS_FINE_LOCATION)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("gpsdelivery", Context.MODE_PRIVATE)

        // Barras na cor da abertura; ficam brancas quando ela some
        enableEdgeToEdge()
        Tema.noite = Tema.calcular()

        root = FrameLayout(this)
        root.setBackgroundColor(Color.WHITE)

        val content = LinearLayout(this)
        content.orientation = LinearLayout.VERTICAL
        content.setPadding(dp(12), dp(12), dp(12), dp(6))
        root.addView(
            content,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        // ===== Barra principal: logo, modelo do celular e dados do GPS =====
        val top = LinearLayout(this)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL
        top.setPadding(dp(12), dp(12), dp(12), dp(12))
        topBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(14).toFloat()
            setColor(Color.WHITE)
            setStroke(dp(2), ORANGE)
        }
        top.background = topBg

        val logo = ImageView(this)
        logo.setImageResource(R.drawable.logo_inicio)
        logo.scaleType = ImageView.ScaleType.CENTER_CROP
        logo.background = GradientDrawable().apply { shape = GradientDrawable.OVAL }
        logo.clipToOutline = true
        logo.contentDescription = "GPS Delivery"
        top.addView(logo, LinearLayout.LayoutParams(dp(52), dp(52)))

        val sep = View(this)
        sep.setBackgroundColor(ORANGE)
        val sepParams = LinearLayout.LayoutParams(dp(1), dp(44))
        sepParams.setMargins(dp(12), 0, dp(12), 0)
        top.addView(sep, sepParams)

        val info = LinearLayout(this)
        info.orientation = LinearLayout.VERTICAL
        title = TextView(this)
        title.text = Build.MODEL
        title.setTextColor(Color.rgb(34, 34, 34))
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        title.setTypeface(Typeface.DEFAULT_BOLD)
        title.maxLines = 1
        title.ellipsize = TextUtils.TruncateAt.END
        // Linha do título: modelo do celular e, à direita, a qualidade do sinal
        val titleRow = LinearLayout(this)
        titleRow.orientation = LinearLayout.HORIZONTAL
        titleRow.gravity = Gravity.CENTER_VERTICAL
        titleRow.addView(
            title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        quality = TextView(this)
        quality.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        quality.setTypeface(Typeface.DEFAULT_BOLD)
        quality.maxLines = 1
        val qParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        qParams.setMargins(dp(8), 0, 0, 0)
        titleRow.addView(quality, qParams)
        // Menu discreto (⋮): céu do GPS, termos, contato e sobre
        val menu = TextView(this)
        menu.text = "⋮"
        menu.setTextColor(Color.rgb(150, 150, 150))
        menu.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
        menu.setTypeface(Typeface.DEFAULT_BOLD)
        menu.gravity = Gravity.CENTER
        menu.setPadding(dp(10), 0, dp(4), 0)
        menu.contentDescription = "Menu"
        menu.setOnClickListener { showMenu(it) }
        titleRow.addView(
            menu,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        info.addView(titleRow)
        stats = TextView(this)
        stats.setTextColor(Color.rgb(60, 60, 60))
        stats.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        stats.maxLines = 1
        val statsParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        statsParams.setMargins(0, dp(6), 0, 0)
        info.addView(stats, statsParams)
        stats.addOnLayoutChangeListener { v, l, _, r, _, ol, _, or_, _ ->
            if (r - l != or_ - ol) v.post { fitStats() }
        }
        top.addView(
            info,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        top.contentDescription = "Dados do GPS"
        content.addView(top)
        syncPanel()

        // ===== Aviso de diagnóstico: só aparece quando algo atrapalha o GPS =====
        aviso = TextView(this)
        aviso.setTextColor(RED)
        aviso.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        aviso.setTypeface(Typeface.DEFAULT_BOLD)
        aviso.setPadding(dp(12), dp(10), dp(12), dp(10))
        avisoBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(10).toFloat()
            setColor(Color.rgb(253, 236, 234))
            setStroke(dp(1), RED)
        }
        aviso.background = avisoBg
        aviso.visibility = View.GONE
        aviso.setOnClickListener { avisoAcao?.invoke() }
        val avisoParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        avisoParams.setMargins(0, dp(10), 0, 0)
        content.addView(aviso, avisoParams)

        // ===== Lista ao vivo no centro =====
        val feedCard = FrameLayout(this)
        feedBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(12).toFloat()
            setColor(Color.WHITE)
            setStroke(dp(1), Color.rgb(230, 230, 230))
        }
        feedCard.background = feedBg
        feedCard.clipToOutline = true
        // Mapa dos satélites no centro, com a análise e uma linha ao vivo embaixo
        val ceuBox = LinearLayout(this)
        ceuBox.orientation = LinearLayout.VERTICAL
        ceuBox.gravity = Gravity.CENTER_HORIZONTAL
        ceuBox.setPadding(dp(8), dp(10), dp(8), dp(10))
        ceu = CeuView(this, ORANGE)
        ceu.contentDescription = "Mapa dos satélites. Toque para ver a legenda"
        ceu.setOnClickListener { showLegenda() }
        val ceuArea = FrameLayout(this)
        ceuArea.addView(
            ceu,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        )
        ceuBox.addView(
            ceuArea, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        )
        // Uma barrinha por sistema de satélites
        barras = BarrasSistemas(this)
        barras.contentDescription = "Satélites em uso por sistema"
        val bParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        bParams.setMargins(0, dp(8), 0, 0)
        ceuBox.addView(barras, bParams)
        veredito = TextView(this)
        veredito.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        veredito.setTypeface(Typeface.DEFAULT_BOLD)
        veredito.gravity = Gravity.CENTER
        veredito.maxLines = 2
        val vParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        vParams.setMargins(0, dp(6), 0, 0)
        ceuBox.addView(veredito, vParams)
        linhaAoVivo = TextView(this)
        linhaAoVivo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        linhaAoVivo.gravity = Gravity.CENTER
        linhaAoVivo.maxLines = 1
        val lParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        lParams.setMargins(0, dp(6), 0, 0)
        ceuBox.addView(linhaAoVivo, lParams)
        feedCard.addView(
            ceuBox,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        // Bússola: o mapa gira com o celular (em cima = para onde o celular aponta)
        sensores = getSystemService(SENSOR_SERVICE) as SensorManager
        bussola = sensores?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            ?: sensores?.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR)
        val feedParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        feedParams.setMargins(0, dp(12), 0, 0)
        content.addView(feedCard, feedParams)

        // ===== Embaixo: botão e os 2 atalhos de apps =====
        box = GradientDrawable()
        box.setShape(GradientDrawable.OVAL)
        box.setColor(GREEN)

        btn = TextView(this)
        btn.text = "ON"
        btn.setTextColor(Color.WHITE)
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
        btn.setTypeface(Typeface.DEFAULT_BOLD)
        btn.gravity = Gravity.CENTER
        btn.background = box
        btn.setOnClickListener {
            // Vibração curta para confirmar o toque sem olhar a tela
            it.performHapticFeedback(
                if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM
                else HapticFeedbackConstants.VIRTUAL_KEY
            )
            onToggle()
        }
        // Embaixo: botão centralizado e, logo abaixo dele, o tempo ligado
        val bottom = LinearLayout(this)
        bottom.orientation = LinearLayout.VERTICAL
        bottom.gravity = Gravity.CENTER_HORIZONTAL
        // Linha: espaço | botão | termômetro com a temperatura (botão fica no centro)
        val linhaBotao = LinearLayout(this)
        linhaBotao.orientation = LinearLayout.HORIZONTAL
        linhaBotao.gravity = Gravity.CENTER_VERTICAL
        linhaBotao.addView(View(this), LinearLayout.LayoutParams(dp(108), dp(92)))
        linhaBotao.addView(btn, LinearLayout.LayoutParams(dp(92), dp(92)))
        val termoBox = LinearLayout(this)
        termoBox.orientation = LinearLayout.HORIZONTAL
        termoBox.gravity = Gravity.CENTER_VERTICAL
        termoBox.setPadding(dp(30), 0, 0, 0)
        termometro = Termometro(this)
        termoBox.addView(termometro, LinearLayout.LayoutParams(dp(20), dp(72)))
        val termoTextos = LinearLayout(this)
        termoTextos.orientation = LinearLayout.VERTICAL
        termoTextos.setPadding(dp(6), 0, 0, 0)
        tempValor = TextView(this)
        tempValor.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
        tempValor.setTypeface(Typeface.DEFAULT_BOLD)
        termoTextos.addView(tempValor)
        tempRotulo = TextView(this)
        tempRotulo.text = "celular"
        tempRotulo.setTextColor(Color.rgb(140, 140, 140))
        tempRotulo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        termoTextos.addView(tempRotulo)
        termoBox.addView(termoTextos)
        termoCaixa = termoBox
        linhaBotao.addView(termoBox, LinearLayout.LayoutParams(dp(108), dp(92)))
        // Largura pelo conteúdo (sem isso a linha encolhe para a largura do "tempo ligado")
        bottom.addView(
            linhaBotao,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        val tempoBox = LinearLayout(this)
        tempoBox.orientation = LinearLayout.HORIZONTAL
        tempoBox.gravity = Gravity.CENTER_VERTICAL
        tempoRotulo = TextView(this)
        tempoRotulo.text = "tempo ligado  "
        tempoRotulo.setTextColor(Color.rgb(140, 140, 140))
        tempoRotulo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        tempoBox.addView(tempoRotulo)
        tempoValor = TextView(this)
        tempoValor.setTextColor(Color.rgb(34, 34, 34))
        tempoValor.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        tempoValor.setTypeface(Typeface.DEFAULT_BOLD)
        tempoBox.addView(tempoValor)
        val tempoParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        tempoParams.setMargins(0, dp(6), 0, 0)
        bottom.addView(tempoBox, tempoParams)
        val bottomParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        bottomParams.gravity = Gravity.CENTER_HORIZONTAL
        bottomParams.setMargins(0, dp(12), 0, 0)
        content.addView(bottom, bottomParams)

        // ===== Tela de permissão: só o aviso, até ativar "o tempo todo" =====
        gate = FrameLayout(this)
        gate.setBackgroundColor(Color.WHITE)
        gate.isClickable = true
        val gateBox = LinearLayout(this)
        gateBox.orientation = LinearLayout.VERTICAL
        gateBox.gravity = Gravity.CENTER_HORIZONTAL

        // Cartão azul, no estilo dos avisos clássicos de rede social
        banner = TextView(this)
        banner.text = "O app só funciona com a localização precisa ativada.\n\n" +
            "Toque aqui para ativar."
        banner.setTextColor(Color.WHITE)
        banner.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
        banner.setTypeface(Typeface.DEFAULT_BOLD)
        banner.gravity = Gravity.CENTER
        banner.setPadding(dp(22), dp(22), dp(22), dp(22))
        banner.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(12).toFloat()
            setColor(BLUE)
            setStroke(dp(2), BLUE_BORDER)
        }
        banner.elevation = dp(6).toFloat()
        banner.setOnClickListener { onGateTap() }
        gateBox.addView(
            banner,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        val gateLogo = ImageView(this)
        gateLogo.setImageResource(R.drawable.logo_inicio)
        gateLogo.scaleType = ImageView.ScaleType.CENTER_CROP
        gateLogo.background = GradientDrawable().apply { shape = GradientDrawable.OVAL }
        gateLogo.clipToOutline = true
        gateLogo.contentDescription = "GPS Delivery"
        val gateLogoParams = LinearLayout.LayoutParams(dp(88), dp(88))
        gateLogoParams.setMargins(0, dp(28), 0, 0)
        gateBox.addView(gateLogo, gateLogoParams)

        val gateParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER
        )
        gateParams.setMargins(dp(24), 0, dp(24), 0)
        gate.addView(gateBox, gateParams)
        root.addView(
            gate,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        // Abertura 2: logo laranja por 3 s (fica embaixo da abertura 1)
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

        // Abertura 1: fundo preto, logo da Blvck Bloc e "criado por Blvck Bloc" ao lado, 3 s
        val intro = LinearLayout(this)
        intro.orientation = LinearLayout.HORIZONTAL
        intro.gravity = Gravity.CENTER
        intro.setBackgroundColor(Color.BLACK)
        intro.isClickable = true
        val introLogo = ImageView(this)
        introLogo.setImageResource(R.drawable.logo_blvck_bloc)
        introLogo.scaleType = ImageView.ScaleType.FIT_CENTER
        introLogo.contentDescription = "Blvck Bloc"
        intro.addView(introLogo, LinearLayout.LayoutParams(dp(84), dp(84)))
        val credit = TextView(this)
        credit.text = "criado por\nBlvck Bloc"
        credit.setTextColor(Color.WHITE)
        credit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        credit.letterSpacing = 0.06f
        val creditParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        creditParams.setMargins(dp(18), 0, 0, 0)
        intro.addView(credit, creditParams)
        root.addView(
            intro,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        // A tela vai até as bordas; o conteúdo fica longe das barras do sistema
        val pad = dp(12)
        root.setOnApplyWindowInsetsListener { _, insets ->
            val (l, t, r, b) = barInsets(insets)
            content.setPadding(pad + l, pad + t, pad + r, dp(6) + b)
            gate.setPadding(l, t, r, b)
            insets
        }

        setContentView(root)
        setLightBars(false)
        aplicarTema()

        // Abertura: com o GPS já ligado, pula tudo; na 1ª vez, Blvck Bloc + laranja (6 s);
        // nas outras, só a laranja (3 s)
        if (GpsState.running || savedInstanceState != null) {
            intro.visibility = View.GONE
            splash.visibility = View.GONE
            fimDaAbertura()
        } else {
            val primeiraVez = !prefs.getBoolean(KEY_INTRO_VISTA, false)
            prefs.edit().putBoolean(KEY_INTRO_VISTA, true).apply()
            val introMs = if (primeiraVez) INTRO_MS else 0L
            if (primeiraVez) {
                handler.postDelayed({
                    intro.animate().alpha(0f).setDuration(400).withEndAction {
                        intro.visibility = View.GONE
                    }.start()
                }, introMs)
            } else {
                intro.visibility = View.GONE
            }
            handler.postDelayed({
                splash.animate().alpha(0f).setDuration(300).withEndAction {
                    splash.visibility = View.GONE
                    fimDaAbertura()
                }.start()
            }, introMs + SPLASH_MS)
        }
    }

    /** Aplica as cores do dia ou da noite em toda a tela. */
    private fun aplicarTema() {
        root.setBackgroundColor(Tema.fundo)
        gate.setBackgroundColor(Tema.fundo)
        topBg.setColor(Tema.cartao)
        title.setTextColor(Tema.texto)
        stats.setTextColor(Tema.textoSec)
        feedBg.setColor(Tema.cartao)
        feedBg.setStroke(dp(1), Tema.linha)
        linhaAoVivo.setTextColor(Tema.textoLista)
        ceu.invalidate()
        avisoBg.setColor(Tema.avisoFundo)
        avisoBg.setStroke(dp(1), Tema.avisoTexto)
        aviso.setTextColor(Tema.avisoTexto)
        tempoValor.setTextColor(Tema.texto)
        if (aberturaFeita) setLightBars(!Tema.noite)
    }

    /** Depois da abertura: termos, aviso de app fechado ou resumo pendente. */
    private fun fimDaAbertura() {
        if (isFinishing || isDestroyed) return
        aberturaFeita = true
        setLightBars(!Tema.noite)
        if (!prefs.getBoolean(KEY_TERMS, false)) {
            // Primeira vez: só os termos (e guarda a versão, sem mostrar novidades)
            prefs.edit().putLong(KEY_VERSAO_VISTA, versaoAtual()).apply()
            showTerms()
        } else if (GpsService.estavaLigado(this) && !GpsState.running) {
            showFechado()
        } else {
            talvezMostrarNovidades()
        }
    }

    /** Espaço ocupado pelas barras do sistema: esquerda, topo, direita, base. */
    private fun barInsets(insets: WindowInsets): List<Int> {
        if (Build.VERSION.SDK_INT >= 30) {
            val i = insets.getInsets(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
            )
            return listOf(i.left, i.top, i.right, i.bottom)
        }
        @Suppress("DEPRECATION")
        return listOf(
            insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
            insets.systemWindowInsetRight, insets.systemWindowInsetBottom
        )
    }

    /** Desenha atrás das barras do sistema (obrigatório no Android 15+). */
    @Suppress("DEPRECATION")
    private fun enableEdgeToEdge() {
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 29) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
        } else {
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
    }

    /** Ícones das barras escuros (fundo branco) ou claros (abertura laranja). */
    @Suppress("DEPRECATION")
    private fun setLightBars(light: Boolean) {
        if (Build.VERSION.SDK_INT >= 30) {
            val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(if (light) mask else 0, mask)
        } else {
            val dv = window.decorView
            val flags = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
                View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            dv.systemUiVisibility = if (light) {
                dv.systemUiVisibility or flags
            } else {
                dv.systemUiVisibility and flags.inv()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        ticks = 0
        bussola?.let { sensores?.registerListener(ouvinteBussola, it, SensorManager.SENSOR_DELAY_UI) }
        handler.post(ticker)
    }

    override fun onPause() {
        handler.removeCallbacks(ticker)
        sensores?.unregisterListener(ouvinteBussola)
        super.onPause()
    }

    override fun onDestroy() {
        // Cancela a abertura pendente: fechar o app durante a abertura não pode travar
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun statsText(used: String, precision: String): CharSequence {
        val sb = SpannableStringBuilder()
        val iconPx = (stats.textSize * 1.15f).toInt()
        fun item(tipo: Int, texto: String, ultimo: Boolean) {
            val start = sb.length
            sb.append("\u00A0")
            val icone = Icones.Desenho(tipo, GREEN, Color.WHITE)
            icone.setBounds(0, 0, iconPx, iconPx)
            sb.setSpan(ImageSpan(icone, ImageSpan.ALIGN_BOTTOM), start, start + 1, 0)
            sb.append(" ").append(texto)
            if (!ultimo) sb.append("   ")
        }
        item(Icones.BARRAS, "Satélites em uso: $used", false)
        item(Icones.PINO, "Precisão: $precision", true)
        return sb
    }

    /** Diminui a letra dos dados se não couberem numa linha. */
    private fun fitStats() {
        val avail = stats.width - stats.paddingLeft - stats.paddingRight
        if (avail <= 0) return
        val p = Paint(stats.paint)
        var sp = 13f
        val pxPorSp = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP, 1f, resources.displayMetrics
        )
        while (sp > 8f) {
            p.textSize = sp * pxPorSp
            val w = p.measureText(" Satélites em uso: 99   Precisão: 99 m") +
                2 * p.textSize * 1.15f
            if (w <= avail) break
            sp -= 0.5f
        }
        stats.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        syncPanel()
    }

    private fun syncPanel() {
        val on = GpsState.running
        val acc = GpsState.accuracy
        val used = if (on) GpsState.used.toString() else "--"
        val precision = if (on && acc >= 0) {
            String.format(Locale.US, "%.0f m", acc)
        } else {
            "--"
        }
        stats.text = statsText(used, precision)

        // Qualidade do sinal ao lado do modelo do celular
        val idade = GpsState.idadeFixMs()
        when {
            !on -> {
                quality.text = "Desligado"
                quality.setTextColor(Color.GRAY)
            }
            idade < 0 || idade > ALERTA_SEM_POSICAO_MS -> {
                quality.text = "Buscando sinal"
                quality.setTextColor(Color.GRAY)
            }
            else -> {
                val q = qualidadeGps(acc, GpsState.used)
                quality.text = q.texto
                quality.setTextColor(
                    when (q) {
                        Qualidade.OTIMO, Qualidade.BOM -> GREEN
                        Qualidade.REGULAR -> ORANGE
                        Qualidade.FRACO -> RED
                    }
                )
            }
        }
    }

    /** Termômetro: temperatura da bateria, com a cor do nível (verde, amarelo, vermelho). */
    private fun syncTemperatura() {
        val t = Calor.tempBateria(this)
        termometro.temp = t
        if (t < 0f) {
            tempValor.text = "-- °C"
            tempValor.setTextColor(Tema.dica)
        } else {
            tempValor.text = String.format(Locale.US, "%.0f °C", t)
            tempValor.setTextColor(Calor.cor(t))
        }
        // Leitor de tela fala a temperatura
        termoCaixa.contentDescription = if (t < 0f) "Temperatura do celular desconhecida"
        else String.format(Locale.US, "Temperatura do celular: %.0f graus", t)
        tempRotulo.text = when {
            t >= Calor.TEMP_QUENTE || Calor.sistemaQuente(this) -> "quente!"
            t >= Calor.TEMP_ATENCAO -> "morno"
            else -> "celular"
        }
    }

    /** Mostra o primeiro problema do celular que atrapalha o GPS, com o atalho para corrigir. */
    private fun checkDiagnostico() {
        val lm = getSystemService(LOCATION_SERVICE) as LocationManager
        val nm = getSystemService(NotificationManager::class.java)
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        var texto: String? = null
        var acao: (() -> Unit)? = null
        if (!lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            texto = "Localização do celular desligada. Toque para ligar."
            acao = { startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
        } else if (!nm.areNotificationsEnabled()) {
            texto = "Notificações desativadas: você não verá os alertas de GPS fraco. " +
                "Toque para ativar."
            acao = {
                startActivity(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                )
            }
        } else if (pm.isPowerSaveMode) {
            texto = "Economia de bateria ligada: pode atrasar ou piorar a localização. " +
                "Toque para desativar."
            acao = { startActivity(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)) }
        }
        aviso.text = texto
        aviso.visibility = if (texto == null) View.GONE else View.VISIBLE
        avisoAcao = acao
    }

    /** Resumo do turno, mostrado ao desligar. Não é salvo. */
    private fun showResumo(turnoMs: Long, bomMs: Long, alertas: Int) {
        if (turnoMs < 60_000L) return
        val min = turnoMs / 60_000L
        val tempo = if (min >= 60) "${min / 60} h ${min % 60} min" else "$min min"
        val pct = (bomMs * 100 / turnoMs).coerceIn(0L, 100L)
        Tema.dialogo(this)
            .setTitle("Resumo do turno")
            .setMessage(
                "Tempo ligado: $tempo\n" +
                    "GPS bom (até ${STATUS_REGULAR_M.toInt()} m): $pct% do tempo\n" +
                    "Alertas de GPS fraco: $alertas\n\n" +
                    "Este resumo não é salvo."
            )
            .setPositiveButton("OK", null)
            .setOnDismissListener { talvezPedirAvaliacao(turnoMs) }
            .show()
    }

    /**
     * Pede a avaliação na Play Store depois de alguns turnos de verdade (30 min ou mais).
     * Aparece igual para todos, sem perguntar antes se gostou e sem prêmio (regras do Google).
     */
    private fun talvezPedirAvaliacao(turnoMs: Long) {
        if (turnoMs < TURNO_LONGO_MS || isFinishing || isDestroyed) return
        val turnos = prefs.getInt(KEY_TURNOS_LONGOS, 0) + 1
        prefs.edit().putInt(KEY_TURNOS_LONGOS, turnos).apply()
        val proxima = prefs.getInt(KEY_PROXIMA_AVALIACAO, TURNOS_ATE_AVALIAR)
        if (proxima < 0 || turnos < proxima) return
        Tema.dialogo(this)
            .setTitle("Avalie o GPS Delivery")
            .setMessage(
                "Sua avaliação na Play Store ajuda outros motoboys a encontrarem o app " +
                    "e ajuda a gente a melhorar."
            )
            .setPositiveButton("AVALIAR AGORA") { _, _ ->
                prefs.edit().putInt(KEY_PROXIMA_AVALIACAO, -1).apply()
                abrirLoja()
            }
            .setNeutralButton("MAIS TARDE") { _, _ ->
                prefs.edit().putInt(KEY_PROXIMA_AVALIACAO, turnos + TURNOS_ATE_AVALIAR).apply()
            }
            .setNegativeButton("NÃO, OBRIGADO") { _, _ ->
                prefs.edit().putInt(KEY_PROXIMA_AVALIACAO, -1).apply()
            }
            .show()
    }

    /** Abre a página do app na Play Store (pelo app da loja; sem internet no GPS Delivery). */
    private fun abrirLoja() {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$packageName")))
        } catch (e: Exception) {
            abrirLink("https://play.google.com/store/apps/details?id=$packageName")
        }
    }

    /** Indicar para um colega: manda o link da loja pelo WhatsApp ou outro app. */
    private fun indicar() {
        val texto = "Uso o GPS Delivery no meu turno: ele mantém o GPS do celular ativo e " +
            "mostra de onde vem o sinal. Baixe na Play Store: " +
            "https://play.google.com/store/apps/details?id=$packageName"
        val envio = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, texto)
        try {
            startActivity(Intent.createChooser(envio, "Indicar para um colega"))
        } catch (e: Exception) {
            Toast.makeText(this, "Nenhum app para compartilhar", Toast.LENGTH_LONG).show()
        }
    }

    /** Depois de uma atualização, mostra uma vez o que mudou. */
    private fun talvezMostrarNovidades(): Boolean {
        val atual = versaoAtual()
        val vista = prefs.getLong(KEY_VERSAO_VISTA, 0L)
        prefs.edit().putLong(KEY_VERSAO_VISTA, atual).apply()
        // Primeira instalação (vista = 0) ou mesma versão: não mostra
        if (vista == 0L || vista >= atual) return false
        Tema.dialogo(this)
            .setTitle("Novidades desta versão")
            .setMessage(NOVIDADES)
            .setPositiveButton("OK", null)
            .show()
        return true
    }

    private fun versaoAtual(): Long {
        val info = packageManager.getPackageInfo(packageName, 0)
        @Suppress("DEPRECATION")
        return if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
    }

    private fun refreshBanner() {
        val ok = hasFine()
        gate.visibility = if (ok) {
            View.GONE
        } else {
            View.VISIBLE
        }
        btn.alpha = if (GpsState.running || ok) 1f else 0.5f
    }

    private fun openAppSettings() {
        Toast.makeText(
            this,
            "Toque em Permissões > Localização > Permitir durante o uso do app " +
                "e ative \"Usar local exato\"",
            Toast.LENGTH_LONG
        ).show()
        startActivity(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:$packageName")
            )
        )
    }

    /** O GPS estava ligado e o celular fechou o app: avisa e oferece o ajuste da bateria. */
    private fun showFechado() {
        GpsService.marcarLigado(this, false)
        Tema.dialogo(this)
            .setTitle("O GPS Delivery foi fechado")
            .setMessage(
                "Ele estava ligado, mas foi fechado, provavelmente pelo próprio celular " +
                    "para economizar bateria. Toque em ON para religar.\n\n" +
                    "Para evitar, deixe a bateria do GPS Delivery como \"Sem restrição\"."
            )
            .setPositiveButton("OK", null)
            .setNeutralButton("AJUSTAR BATERIA") { _, _ -> openBatterySettings() }
            .show()
    }

    private fun openBatterySettings() {
        if (Build.VERSION.SDK_INT >= 31) {
            Toast.makeText(
                this, "Toque em Bateria e escolha \"Sem restrição\"", Toast.LENGTH_LONG
            ).show()
            startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:$packageName")
                )
            )
        } else {
            Toast.makeText(
                this, "Procure GPS Delivery e escolha \"Não otimizar\"", Toast.LENGTH_LONG
            ).show()
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    /** Atualiza o mapa, a análise do céu e a linha ao vivo. */
    private fun syncCeu() {
        ceu.rumo = rumo
        ceu.invalidate()
        barras.invalidate()
        if (!GpsState.running) {
            veredito.text = "Toque em ON para começar"
            veredito.setTextColor(Tema.dica)
            linhaAoVivo.text = ""
            return
        }
        val analise = AnaliseCeu.analisar(GpsState.satelites, rumo)
        veredito.text = analise.texto
        veredito.setTextColor(
            when (analise.estado) {
                AnaliseCeu.Estado.LIVRE -> GREEN
                AnaliseCeu.Estado.OBSTACULO -> ORANGE
                AnaliseCeu.Estado.COBERTO -> RED
                AnaliseCeu.Estado.PROCURANDO -> Tema.dica
            }
        )
        // Uma linha só: hora da última posição, coordenadas e precisão
        val idade = GpsState.idadeFixMs()
        if (idade < 0 || idade > ALERTA_SEM_POSICAO_MS) {
            linhaAoVivo.text = "Buscando sinal... ${GpsState.total} satélites vistos"
            return
        }
        val sb = SpannableStringBuilder()
        val px = (linhaAoVivo.textSize * 1.1f).toInt()
        fun icone(tipo: Int, cor: Int) {
            val ini = sb.length
            sb.append("\u00A0")
            val ic = Icones.Desenho(tipo, cor, Tema.cartao)
            ic.setBounds(0, 0, px, px)
            sb.setSpan(ImageSpan(ic, ImageSpan.ALIGN_BOTTOM), ini, ini + 1, 0)
            sb.append(" ")
        }
        icone(Icones.RELOGIO, ORANGE)
        sb.append(clock.format(Date(GpsState.lastFixMs))).append("   ")
        icone(Icones.PINO, Color.rgb(158, 158, 158))
        sb.append(String.format(Locale.US, "%.6f %.6f", GpsState.lat, GpsState.lon))
        sb.append(String.format(Locale.US, "   ±%.0f m", GpsState.accuracy))
        linhaAoVivo.text = sb
    }

    /** Lê a bússola e calcula para onde o celular aponta. */
    private val ouvinteBussola = object : SensorEventListener {
        private val m = FloatArray(9)
        override fun onSensorChanged(e: SensorEvent) {
            SensorManager.getRotationMatrixFromVector(m, e.values)
            // Deitado: frente = topo do celular; em pé (suporte): frente = traseira do celular
            val deitado = abs(m[8]) > 0.7f
            val leste = if (deitado) m[1] else -m[2]
            val norte = if (deitado) m[4] else -m[5]
            if (hypot(leste, norte) < 0.1f) return
            val h = ((Math.toDegrees(atan2(leste, norte).toDouble()).toFloat() + declinacao) + 360f) % 360f
            // Suaviza para o mapa não tremer
            rumo = rumo?.let { ant ->
                val dif = ((h - ant + 540f) % 360f) - 180f
                (ant + dif * 0.15f + 360f) % 360f
            } ?: h
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }

    /** Legenda do mapa dos satélites. */
    private fun showLegenda() {
        if (GpsState.lastFixMs > 0) {
            declinacao = GeomagneticField(
                GpsState.lat.toFloat(), GpsState.lon.toFloat(), 0f, System.currentTimeMillis()
            ).declination
        }
        val l5 = when {
            !GpsState.running -> "ligue o GPS para verificar"
            GpsState.l5 -> "sim, o celular está recebendo"
            else -> "não detectado agora"
        }
        Tema.dialogo(this)
            .setTitle("Como ler o mapa")
            .setMessage(
                "• O centro é em cima da sua cabeça; a borda é o horizonte.\n" +
                    (if (bussola != null) {
                        "• O mapa gira com o celular, como uma bússola: em cima é para onde " +
                            "o celular aponta (Frente). O N laranja mostra o norte.\n"
                    } else {
                        "• Este celular não tem bússola: o norte (N) fica sempre em cima.\n"
                    }) +
                    "• Verde: satélite usado na posição. Cinza: visto, mas não usado.\n" +
                    "• Bolinha maior: sinal mais forte. Anel laranja: GPS de duas " +
                    "frequências (L5).\n" +
                    "• G GPS · R GLONASS · E Galileo · C BeiDou\n" +
                    "• Barrinhas: satélites de cada sistema em uso (cor forte) e vistos " +
                    "(cor clara). Vermelho: 0 a 2 em uso; amarelo: 3 a 5; verde: 6 ou mais.\n" +
                    "• Faixa vermelha: direção com sinal fraco, provável prédio, parede ou " +
                    "árvore. Faixa verde: direção com sinal bom.\n\n" +
                    "A análise é uma estimativa feita com a força real do sinal de cada " +
                    "satélite. Suporte magnético pode atrapalhar a bússola.\n\n" +
                    "Satélites agora: ${GpsState.total} vistos, ${GpsState.used} em uso\n" +
                    "GPS de duas frequências (L5): $l5"
            )
            .setPositiveButton("FECHAR", null)
            .show()
    }

    /** Dicas práticas para o GPS funcionar melhor. */
    private fun showDicas() {
        Tema.dialogo(this)
            .setTitle("Dicas para melhorar o GPS")
            .setMessage(
                "1. Céu aberto\n" +
                    "O sinal vem de satélites muito altos e é fraco. Prédios altos, túneis, " +
                    "viadutos, garagens e árvores fechadas atrapalham. O mapa mostra de que " +
                    "lado está o bloqueio.\n\n" +
                    "2. Onde fica o celular\n" +
                    "O melhor é no suporte da moto, com a tela para o céu. No bolso, na " +
                    "mochila ou no baú o sinal piora. Capinha com metal também atrapalha.\n\n" +
                    "3. Suporte com ímã\n" +
                    "O ímã atrapalha a bússola (a direção da seta no mapa), não o GPS.\n\n" +
                    "4. Economia de bateria\n" +
                    "Pode atrasar ou desligar o GPS. Deixe desligada durante o turno e a " +
                    "bateria do GPS Delivery como \"Sem restrição\".\n\n" +
                    "5. Dados móveis e Wi-Fi ligados\n" +
                    "Ajudam o celular a achar o primeiro sinal bem mais rápido, e os apps de " +
                    "entrega usam Wi-Fi junto com o GPS.\n\n" +
                    "6. Carregador na moto\n" +
                    "Carregadores USB muito baratos podem gerar interferência e derrubar o " +
                    "GPS. Se o sinal cair sempre que carrega, troque o carregador.\n\n" +
                    "7. Perto de caminhões de carga\n" +
                    "Alguns usam bloqueador de sinal contra roubo; o GPS pode sumir por " +
                    "alguns segundos perto deles.\n\n" +
                    "8. Chuva e nuvens\n" +
                    "Quase não atrapalham o GPS.\n\n" +
                    "9. Calor\n" +
                    "Celular quente fica lento, pode parar de carregar e atrasar o GPS. " +
                    "Evite sol direto na tela, capa grossa e carregar no sol. O termômetro " +
                    "ao lado do botão mostra a temperatura e o app avisa quando esquentar.\n\n" +
                    "O GPS Delivery não aumenta a potência do sinal: ele mantém o GPS ativo e " +
                    "mostra o que o seu celular está recebendo."
            )
            .setPositiveButton("FECHAR", null)
            .show()
    }

    /** Menu do ⋮: dicas, termos e privacidade, fale conosco e sobre. */
    private fun showMenu(anchor: View) {
        val pop = PopupMenu(
            ContextThemeWrapper(
                this,
                if (Tema.noite) android.R.style.Theme_Material else android.R.style.Theme_Material_Light
            ),
            anchor
        )
        pop.menu.add(0, 1, 0, "Dicas para melhorar o GPS")
        pop.menu.add(0, 2, 1, "Termos e privacidade")
        pop.menu.add(0, 3, 2, "Fale conosco")
        pop.menu.add(0, 5, 3, "Indicar para um colega")
        pop.menu.add(0, 6, 4, "Avaliar na Play Store")
        pop.menu.add(0, 4, 5, "Sobre o app")
        pop.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> showDicas()
                2 -> showTermosLeitura()
                3 -> showContato()
                4 -> showSobre()
                5 -> indicar()
                6 -> abrirLoja()
            }
            true
        }
        pop.show()
    }

    /** Termos para reler a qualquer momento (e o link da política completa). */
    private fun showTermosLeitura() {
        Tema.dialogo(this)
            .setTitle("Termos de uso e privacidade")
            .setMessage(TERMS.substringBefore("\n\nAo tocar em ACEITAR"))
            .setPositiveButton("FECHAR", null)
            .setNeutralButton("POLÍTICA COMPLETA") { _, _ -> abrirLink(URL_PRIVACIDADE) }
            .show()
    }

    /** Contato: abre o WhatsApp, o Instagram ou o e-mail (pelos próprios apps). */
    private fun showContato() {
        val opcoes = arrayOf(
            "WhatsApp: (19) 99517-1628",
            "Instagram: @blvckbloc",
            "E-mail: blvckbloc@outlook.com"
        )
        Tema.dialogo(this)
            .setTitle("Fale conosco")
            .setItems(opcoes) { _, i ->
                when (i) {
                    0 -> abrirLink("https://wa.me/5519995171628")
                    1 -> abrirLink("https://www.instagram.com/blvckbloc")
                    else -> abrirLink("mailto:blvckbloc@outlook.com")
                }
            }
            .setNegativeButton("FECHAR", null)
            .show()
    }

    private fun showSobre() {
        val info = packageManager.getPackageInfo(packageName, 0)
        @Suppress("DEPRECATION")
        val codigo = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        Tema.dialogo(this)
            .setTitle("GPS Delivery")
            .setMessage(
                "Versão ${info.versionName} ($codigo)\n\n" +
                    "Mantém o GPS do celular ativo durante o turno e mostra os dados reais " +
                    "do sinal. Sem internet, sem anúncios e sem guardar sua localização.\n\n" +
                    "criado por Blvck Bloc\n" +
                    "Blvck Bloc Inova Simples\nCNPJ 70.653.829/0001-79"
            )
            .setPositiveButton("FECHAR", null)
            .show()
    }

    /** Abre um link ou e-mail com o app do celular (o GPS Delivery não usa internet). */
    private fun abrirLink(uri: String) {
        val intent = if (uri.startsWith("mailto:")) {
            Intent(Intent.ACTION_SENDTO, Uri.parse(uri))
        } else {
            Intent(Intent.ACTION_VIEW, Uri.parse(uri))
        }
        try {
            startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(this, "Nenhum app para abrir este contato", Toast.LENGTH_LONG).show()
        }
    }

    private fun showTerms() {
        Tema.dialogo(this)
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
            btn.text = "OFF"
            btn.contentDescription = "Desligar GPS"
        } else {
            box.setColor(GREEN)
            btn.text = "ON"
            btn.contentDescription = "Ligar GPS"
        }

        // Tempo ligado (dado do serviço, atualizado a cada segundo)
        if (GpsState.running) {
            val seg = GpsState.turnoMs / 1000L
            tempoValor.text = String.format(
                Locale.US, "%d:%02d:%02d", seg / 3600, (seg / 60) % 60, seg % 60
            )
            tempoRotulo.visibility = View.VISIBLE
            tempoValor.visibility = View.VISIBLE
        } else {
            tempoRotulo.visibility = View.INVISIBLE
            tempoValor.visibility = View.INVISIBLE
        }

    }

    private fun onToggle() {
        if (GpsState.running) {
            val turnoMs = GpsState.turnoMs
            val bomMs = GpsState.turnoBomMs
            val alertas = GpsState.turnoAlertas
            GpsService.marcarLigado(this, false)
            GpsState.resumoPendente = null
            stopService(Intent(this, GpsService::class.java))
            GpsState.reset()
            showResumo(turnoMs, bomMs, alertas)
            syncButton()
            return
        }
        if (!prefs.getBoolean(KEY_TERMS, false)) {
            showTerms()
            return
        }
        if (!askPermissions()) return
        startGps()
    }

    private fun onGateTap() {
        if (!prefs.getBoolean(KEY_TERMS, false)) {
            showTerms()
            return
        }
        askPermissions()
    }

    /** Pede as permissões que faltam; devolve true se já estão todas ativas. */
    private fun askPermissions(): Boolean {
        if (hasFine()) return true
        val askedBefore = prefs.getBoolean(KEY_ASKED_FINE, false)
        if (askedBefore &&
            !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION)
        ) {
            // O Android não mostra mais a pergunta: só pelas configurações
            openAppSettings()
            return false
        }
        prefs.edit().putBoolean(KEY_ASKED_FINE, true).apply()
        val perms = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        if (Build.VERSION.SDK_INT >= 33) perms.add(Manifest.permission.POST_NOTIFICATIONS)
        requestPermissions(perms.toTypedArray(), 1)
        return false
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
        if (!hasFine()) {
            Toast.makeText(
                this, "Permita a localização com \"local exato\" ativado", Toast.LENGTH_LONG
            ).show()
        }
    }

    companion object {
        private val ORANGE = Color.rgb(0xFC, 0x5C, 0x01)
        private val GREEN = Color.rgb(0, 160, 50)
        private val RED = Color.rgb(210, 20, 20)
        private val BLUE = Color.rgb(59, 89, 152)
        private val BLUE_BORDER = Color.rgb(41, 65, 117)
        /** Abertura preta (Blvck Bloc) e abertura laranja (GPS Delivery). */
        private const val INTRO_MS = 3_000L
        private const val SPLASH_MS = 3_000L
        private const val TICK_MS = 100L
        private const val KEY_TERMS = "terms_ok"
        private const val KEY_ASKED_FINE = "asked_fine"
        private const val KEY_INTRO_VISTA = "intro_vista"
        private const val KEY_TURNOS_LONGOS = "turnos_longos"
        private const val KEY_PROXIMA_AVALIACAO = "proxima_avaliacao"
        private const val KEY_VERSAO_VISTA = "versao_vista"
        /** Turno que conta para o pedido de avaliação, e de quantos em quantos perguntar. */
        private const val TURNO_LONGO_MS = 30 * 60 * 1000L
        private const val TURNOS_ATE_AVALIAR = 3

        /** O que mudou nesta versão (atualize a cada versão enviada à loja). */
        private const val NOVIDADES =
            "• Mapa dos satélites no centro da tela, girando com o celular\n" +
                "• Detecção de obstáculo provável e de local coberto\n" +
                "• Barrinhas por sistema: GPS, GLONASS, Galileo e BeiDou\n" +
                "• Dicas para melhorar o GPS no menu\n" +
                "• Modo noturno automático e tempo ligado\n" +
                "• Termômetro do celular e aviso quando ele esquentar"
        private const val URL_PRIVACIDADE =
            "https://github.com/Mizaelyanse/GPSDelivery/blob/main/PRIVACIDADE.md"

        private val TERMS = """
1. O que o app faz
O GPS Delivery mantém o GPS do seu aparelho ativo e atualizado enquanto estiver ligado, para ajudar a manter o sinal estável.

2. Dados utilizados
Sua localização (latitude, longitude e precisão), informações do sinal de GPS, como o número de satélites, a direção para onde o celular aponta (bússola) e a temperatura da bateria. O modelo do seu aparelho é exibido apenas na sua tela e não é coletado.

3. Finalidade
Somente manter o GPS estável e mostrar essas informações na tela do app.

4. Armazenamento e compartilhamento
Os dados são usados apenas no seu aparelho, em tempo real. A posição atual e os dados dos satélites ficam apenas na memória, para a tela, e são apagados ao desligar. O resumo do turno (tempo ligado e qualidade do sinal) também é calculado só na memória e não é salvo. O app não grava histórico, não envia sua localização a servidores e não a compartilha com terceiros.

5. Localização com a tela bloqueada
Enquanto estiver ligado, o app continua lendo a localização com a tela bloqueada ou com outro app aberto, por meio de um serviço em primeiro plano. Uma notificação fixa informa que ele está ativo.

6. Seu controle
Você pode desligar o app a qualquer momento pelo botão OFF, retirar a permissão nas configurações do Android ou desinstalar o aplicativo.

7. Sem garantias
O app não aumenta a potência do sinal de GPS e não garante mais corridas, entregas ou ganhos em aplicativos de terceiros. O resultado depende do aparelho, do local e desses aplicativos.

8. Responsável e contato
blvckbloc
Blvck Bloc Inova Simples - CNPJ 70.653.829/0001-79
E-mail: blvckbloc@outlook.com
WhatsApp: (19) 99517-1628
Instagram: @blvckbloc

Ao tocar em ACEITAR, você autoriza a coleta e o uso da sua localização para as finalidades acima, conforme a Lei Geral de Proteção de Dados (Lei 13.709/2018).
        """.trimIndent()
    }
}
