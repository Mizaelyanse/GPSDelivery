package com.gpsdelivery.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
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
import android.os.PowerManager
import android.os.SystemClock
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

/** Uma linha da lista ao vivo. */
class FeedLine(val hora: String, val coords: String, val precisao: String)

/** Lista ao vivo: linhas com hora, coordenadas e precisão subindo da base. */
class FeedView(context: Context, private val laranja: Int) : View(context) {

    private class Line(val data: FeedLine, val seq: Long)

    private val lines = ArrayList<Line>()
    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val icon = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rowH = 40f * d
    /** Linhas recebidas (total) e posição da rolagem (em linhas), sempre coladas. */
    private var total = 0L
    private var pos = 0f
    private var lastFrame = 0L
    private val pad = 14f * d
    private var textSize = 14f * d

    private var corTexto = Color.rgb(40, 40, 40)
    private var corDica = Color.rgb(150, 150, 150)

    init {
        paint.typeface = Typeface.DEFAULT
        line.color = Color.rgb(230, 230, 230)
        line.strokeWidth = 1f * d
    }

    /** Cores do texto, das linhas e da dica (dia ou noite). */
    fun cores(texto: Int, linha: Int, dica: Int) {
        corTexto = texto
        line.color = linha
        corDica = dica
        invalidate()
    }

    /** Adiciona uma linha embaixo; ela sobe empurrando as outras. */
    fun push(data: FeedLine) {
        lines.add(Line(data, total))
        total++
        invalidate()
    }

    /** Coloca a rolagem em dia na hora (ao voltar para o app). */
    fun alinhar() {
        pos = total.toFloat()
        invalidate()
    }

    fun clear() {
        lines.clear()
        total = 0L
        pos = 0f
        invalidate()
    }

    /** Texto no meio da lista quando ela está vazia (ex.: app desligado). */
    var dica: String? = null
        set(v) {
            if (field != v) {
                field = v
                invalidate()
            }
        }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // Ajusta o tamanho da letra para caber na largura da tela
        val base = 14f * TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP, 1f, resources.displayMetrics
        )
        paint.textSize = base
        val texto = paint.measureText("00:00:00.0") +
            paint.measureText("-00.000000 -000.000000") + paint.measureText("±999 m")
        val fixo = 2 * pad + 22f * d + 34f * d + 18f * d + 10f * d
        val escala = ((w - fixo) / texto).coerceIn(0.6f, 1f)
        textSize = base * escala
    }

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        val w = width.toFloat()
        val h = height.toFloat()
        paint.textSize = textSize
        val iconS = 16f * d

        // Sobe uma linha a cada LEITURA_MS; se estiver atrasada, acelera um pouco
        val dt = if (lastFrame == 0L) 0L else (now - lastFrame).coerceAtMost(100L)
        lastFrame = now
        val behind = total - pos
        if (behind > 0f) {
            val step = dt.toFloat() / LEITURA_MS * maxOf(1f, behind / 3f)
            pos = minOf(total.toFloat(), pos + step)
        }

        val iter = lines.iterator()
        while (iter.hasNext()) {
            val l = iter.next()
            val top = h - (pos - l.seq) * rowH
            if (top < -rowH) {
                iter.remove()
                continue
            }
            if (top > h) continue
            val cy = top + rowH / 2f
            // Some aos poucos perto do topo
            val alpha = ((cy / (h * 0.35f)).coerceIn(0f, 1f) * 255).toInt()
            val base = cy + textSize * 0.35f

            var x = pad
            icon.color = laranja
            icon.alpha = alpha
            Icones.relogio(canvas, x + iconS / 2f, cy, iconS, icon)
            x += iconS + 6f * d

            paint.color = corTexto
            paint.alpha = alpha
            canvas.drawText(l.data.hora, x, base, paint)
            x += paint.measureText("00:00:00.0") + 12f * d

            line.alpha = alpha
            canvas.drawLine(x, cy - 10f * d, x, cy + 10f * d, line)
            x += 10f * d

            icon.color = Color.rgb(158, 158, 158)
            icon.alpha = alpha
            Icones.pino(canvas, x + iconS / 2f, cy, iconS, icon, Color.WHITE)
            x += iconS + 6f * d

            canvas.drawText(l.data.coords, x, base, paint)
            val pw = paint.measureText(l.data.precisao)
            canvas.drawText(l.data.precisao, w - pad - pw, base, paint)

            canvas.drawLine(pad, top + rowH, w - pad, top + rowH, line)
        }
        if (lines.isNotEmpty()) {
            postInvalidateOnAnimation()
        } else {
            dica?.let {
                paint.color = corDica
                paint.textSize = textSize
                canvas.drawText(it, (w - paint.measureText(it)) / 2f, h / 2f, paint)
            }
        }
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
    private lateinit var gate: FrameLayout
    private lateinit var title: TextView
    private lateinit var quality: TextView
    private lateinit var aviso: TextView
    private var avisoAcao: (() -> Unit)? = null
    private var ticks = 0
    private lateinit var stats: TextView
    private lateinit var orbita: OrbitaApps
    private lateinit var root: FrameLayout
    private lateinit var topBg: GradientDrawable
    private lateinit var feedBg: GradientDrawable
    private lateinit var avisoBg: GradientDrawable
    private lateinit var tempoRotulo: TextView
    private lateinit var tempoValor: TextView
    /** A abertura já terminou (ou foi pulada). */
    private var aberturaFeita = false

    private var lastShownMs = 0L

    private val ticker = object : Runnable {
        override fun run() {
            pushNewReadings()
            syncButton()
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
            if (ticks % 20 == 0) checkDiagnostico()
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
        top.contentDescription = "Dados do GPS. Toque para ver o mapa do céu"
        top.setOnClickListener { showCeu() }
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
        feed = FeedView(this, ORANGE)
        feed.contentDescription = "Leituras do GPS ao vivo"
        feedCard.addView(
            feed,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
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
        // Linha de baixo: apps girando à esquerda e o botão no centro
        orbita = OrbitaApps(this, ORANGE)
        orbita.setOnClickListener {
            Toast.makeText(this, "Aperte e segure para mudar os apps", Toast.LENGTH_SHORT).show()
        }
        orbita.setOnLongClickListener {
            EscolhaApp.escolherOsDois(this) { orbita.atualizar(); refreshBanner() }
            true
        }
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        val orbParams = LinearLayout.LayoutParams(dp(92), dp(92))
        orbParams.setMargins(0, 0, dp(16), 0)
        row.addView(orbita, orbParams)
        row.addView(btn, LinearLayout.LayoutParams(dp(92), dp(92)))
        // À direita (mesma largura dos apps, para o botão ficar no centro): tempo ligado
        val tempoBox = LinearLayout(this)
        tempoBox.orientation = LinearLayout.VERTICAL
        tempoBox.gravity = Gravity.CENTER
        tempoBox.setPadding(dp(16), 0, 0, 0)
        tempoRotulo = TextView(this)
        tempoRotulo.text = "tempo ligado"
        tempoRotulo.setTextColor(Color.rgb(140, 140, 140))
        tempoRotulo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        tempoBox.addView(tempoRotulo)
        tempoValor = TextView(this)
        tempoValor.setTextColor(Color.rgb(34, 34, 34))
        tempoValor.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        tempoValor.setTypeface(Typeface.DEFAULT_BOLD)
        tempoBox.addView(tempoValor)
        row.addView(tempoBox, LinearLayout.LayoutParams(dp(108), dp(92)))
        val rowParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        rowParams.gravity = Gravity.CENTER_HORIZONTAL
        rowParams.setMargins(0, dp(12), 0, 0)
        content.addView(row, rowParams)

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
        if (GpsState.running) {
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
        feed.cores(Tema.textoLista, Tema.linha, Tema.dica)
        avisoBg.setColor(Tema.avisoFundo)
        avisoBg.setStroke(dp(1), Tema.avisoTexto)
        aviso.setTextColor(Tema.avisoTexto)
        tempoValor.setTextColor(Tema.texto)
        if (aberturaFeita) setLightBars(!Tema.noite)
    }

    /** Depois da abertura: termos, aviso de app fechado ou resumo pendente. */
    private fun fimDaAbertura() {
        aberturaFeita = true
        setLightBars(!Tema.noite)
        if (!prefs.getBoolean(KEY_TERMS, false)) {
            showTerms()
        } else if (GpsService.estavaLigado(this) && !GpsState.running) {
            showFechado()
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
        orbita.atualizar()
        ticks = 0
        // Ao voltar, a lista é refeita com as leituras feitas em segundo plano
        feed.clear()
        lastShownMs = 0L
        handler.post(ticker)
    }

    override fun onPause() {
        handler.removeCallbacks(ticker)
        super.onPause()
    }

    private fun statsText(visible: String, used: String, precision: String): CharSequence {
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
        item(Icones.OLHO, "Visíveis: $visible", false)
        item(Icones.BARRAS, "Em uso: $used", false)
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
            val w = p.measureText(" Visíveis: 99   Em uso: 99   Precisão: 99 m") +
                3 * p.textSize * 1.15f
            if (w <= avail) break
            sp -= 0.5f
        }
        stats.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        syncPanel()
    }

    private fun syncPanel() {
        val on = GpsState.running
        val acc = GpsState.accuracy
        val visible = if (on) GpsState.total.toString() else "--"
        val used = if (on) GpsState.used.toString() else "--"
        val precision = if (on && acc >= 0) {
            String.format(Locale.US, "%.0f m", acc)
        } else {
            "--"
        }
        stats.text = statsText(visible, used, precision)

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
            .show()
    }

    private fun refreshBanner() {
        val ok = hasFine()
        gate.visibility = if (ok) {
            View.GONE
        } else {
            View.VISIBLE
        }
        val appsOk = AppsEscolhidos.corrida != null && AppsEscolhidos.navegacao != null
        btn.alpha = if (GpsState.running || (ok && appsOk)) 1f else 0.5f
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

    /** Menu do ⋮: céu do GPS, termos e privacidade, fale conosco e sobre. */
    private fun showMenu(anchor: View) {
        val pop = PopupMenu(
            ContextThemeWrapper(
                this,
                if (Tema.noite) android.R.style.Theme_Material else android.R.style.Theme_Material_Light
            ),
            anchor
        )
        pop.menu.add(0, 1, 0, "Céu do GPS")
        pop.menu.add(0, 2, 1, "Termos e privacidade")
        pop.menu.add(0, 3, 2, "Fale conosco")
        pop.menu.add(0, 4, 3, "Sobre o app")
        pop.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> showCeu()
                2 -> showTermosLeitura()
                3 -> showContato()
                4 -> showSobre()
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

    /** Mapa do céu com os satélites de agora e o indicador de L5. */
    private fun showCeu() {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(8), dp(20), 0)
        val ceu = CeuView(this, ORANGE)
        box.addView(
            ceu,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        val info = TextView(this)
        info.setTextColor(Tema.textoSec)
        info.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        info.setPadding(0, dp(10), 0, 0)
        box.addView(info)

        fun atualizar() {
            val sats = GpsState.satelites
            val emUso = sats.count { it.emUso }
            val l5 = when {
                !GpsState.running -> "ligue o GPS para verificar"
                GpsState.l5 -> "sim, o celular está recebendo"
                else -> "não detectado agora"
            }
            info.text = "Satélites: ${sats.size} vistos, $emUso em uso\n" +
                "GPS de duas frequências (L5): $l5\n\n" +
                "Verde: usado na posição · Cinza: visto, não usado\n" +
                "Bolinha maior = sinal mais forte · Anel laranja = L5\n" +
                "G GPS · R GLONASS · E Galileo · C BeiDou"
            ceu.invalidate()
        }
        atualizar()
        val tick = object : Runnable {
            override fun run() {
                atualizar()
                handler.postDelayed(this, 1000)
            }
        }
        handler.postDelayed(tick, 1000)
        Tema.dialogo(this)
            .setTitle("Céu do GPS")
            .setView(box)
            .setPositiveButton("FECHAR", null)
            .setOnDismissListener { handler.removeCallbacks(tick) }
            .show()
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
        orbita.girando = GpsState.running
        if (GpsState.running) {
            box.setColor(RED)
            btn.text = "OFF"
            btn.contentDescription = "Desligar GPS"
            feed.dica = null
        } else {
            box.setColor(GREEN)
            btn.text = "ON"
            btn.contentDescription = "Ligar GPS"
            feed.dica = if (AppsEscolhidos.corrida == null || AppsEscolhidos.navegacao == null) {
                "Toque em ON e escolha seus 2 apps"
            } else {
                "Toque em ON para começar"
            }
        }
        orbita.contentDescription = "Apps escolhidos. Toque e segure para trocar"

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

    /** Mostra na lista as leituras do serviço que ainda não apareceram. */
    private fun pushNewReadings() {
        if (GpsState.leituras.isEmpty()) {
            lastShownMs = 0L
            return
        }
        val primeira = lastShownMs == 0L
        for (r in GpsState.leituras) {
            if (r.timeMs <= lastShownMs) continue
            feed.push(makeLine(r))
            lastShownMs = r.timeMs
        }
        // Ao abrir/voltar, a lista já aparece cheia, sem esperar a rolagem
        if (primeira) feed.alinhar()
    }

    private fun makeLine(r: Leitura): FeedLine {
        val t = clock.format(Date(r.timeMs))
        return if (r.fix) {
            FeedLine(
                t,
                String.format(Locale.US, "%.6f %.6f", r.lat, r.lon),
                String.format(Locale.US, "%.0f m", r.accuracy)
            )
        } else {
            FeedLine(t, "aguardando sinal...", "${r.used}/${r.total} sat")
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
            feed.clear()
            syncButton()
            // Ao desligar, os apps escolhidos são desconectados
            AppsEscolhidos.limpar()
            orbita.atualizar()
            return
        }
        if (!prefs.getBoolean(KEY_TERMS, false)) {
            showTerms()
            return
        }
        if (!askPermissions()) return
        // Só liga depois de escolher os 2 apps
        val mudou = { orbita.atualizar(); refreshBanner() }
        if (AppsEscolhidos.corrida == null) {
            EscolhaApp.abrir(
                this, EscolhaApp.PERGUNTA_TRABALHO, EscolhaApp.EXEMPLOS_TRABALHO
            ) { p ->
                AppsEscolhidos.corrida = p
                mudou()
                if (AppsEscolhidos.navegacao == null) {
                    EscolhaApp.abrir(
                        this, EscolhaApp.PERGUNTA_NAVEGACAO, EscolhaApp.EXEMPLOS_NAVEGACAO
                    ) { n -> AppsEscolhidos.navegacao = n; mudou() }
                }
            }
            return
        }
        if (AppsEscolhidos.navegacao == null) {
            EscolhaApp.abrir(
                this, EscolhaApp.PERGUNTA_NAVEGACAO, EscolhaApp.EXEMPLOS_NAVEGACAO
            ) { n -> AppsEscolhidos.navegacao = n; mudou() }
            return
        }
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
        private const val URL_PRIVACIDADE =
            "https://github.com/Mizaelyanse/GPSDelivery/blob/main/PRIVACIDADE.md"

        private val TERMS = """
1. O que o app faz
O GPS Delivery mantém o GPS do seu aparelho ativo e atualizado enquanto estiver ligado, para ajudar a manter o sinal estável.

2. Dados utilizados
Sua localização (latitude, longitude e precisão) e informações do sinal de GPS, como o número de satélites. O modelo do seu aparelho é exibido apenas na sua tela e não é coletado. Para você escolher seus 2 apps, o GPS Delivery lê a lista de apps instalados; isso fica só na memória do aparelho e é apagado ao desligar.

3. Finalidade
Somente manter o GPS estável e mostrar essas informações na tela do app.

4. Armazenamento e compartilhamento
Os dados são usados apenas no seu aparelho, em tempo real. As leituras dos últimos 2 minutos ficam apenas na memória, para a lista da tela, e são apagadas ao desligar. O resumo do turno (tempo ligado e qualidade do sinal) também é calculado só na memória e não é salvo. O app não grava histórico, não envia sua localização a servidores e não a compartilha com terceiros.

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
