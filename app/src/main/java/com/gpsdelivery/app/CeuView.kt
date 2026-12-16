package com.gpsdelivery.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.location.GnssStatus
import android.view.View
import kotlin.math.cos
import kotlin.math.sin

/**
 * Lê o céu: em quais direções o sinal dos satélites chega forte ou fraco.
 * Prédios, paredes e árvores enfraquecem o sinal de quem está atrás deles, então uma
 * direção onde todos os satélites chegam fracos indica um obstáculo provável.
 * Satélites altos (quase em cima da cabeça) fracos indicam teto: local coberto.
 * É uma estimativa feita com a força real do sinal de cada satélite (C/N0).
 */
object AnaliseCeu {
    /** Sinal (dB-Hz) a partir do qual a direção é considerada livre. */
    const val SINAL_BOM = 30f
    /** Sinal (dB-Hz) abaixo do qual a direção é considerada bloqueada. */
    const val SINAL_FRACO = 25f
    /** Altura (graus) a partir da qual o satélite está "em cima" (teto). */
    const val ELEVACAO_TETO = 50f
    /** Sinal médio (dB-Hz) abaixo do qual o lugar parece coberto. */
    const val SINAL_COBERTO = 22f

    enum class Estado { PROCURANDO, LIVRE, OBSTACULO, COBERTO }

    class Resultado(
        val fracos: BooleanArray,
        val bons: BooleanArray,
        val estado: Estado,
        val texto: String
    )

    private val RELATIVO = arrayOf(
        "à frente", "à frente e à direita", "à direita", "atrás e à direita",
        "atrás", "atrás e à esquerda", "à esquerda", "à frente e à esquerda"
    )
    private val ABSOLUTO = arrayOf(
        "ao norte", "a nordeste", "a leste", "a sudeste",
        "ao sul", "a sudoeste", "a oeste", "a noroeste"
    )

    /** Setor de 45° (0 = norte, sentido horário) de um ângulo. */
    fun setor(graus: Float): Int =
        ((((graus + 22.5f) % 360f) + 360f) % 360f / 45f).toInt().coerceIn(0, 7)

    /** rumo = para onde o celular aponta (graus do norte); null = sem bússola. */
    fun analisar(sats: List<Satelite>, rumo: Float?): Resultado {
        val rastreados = sats.filter { it.sinal > 0f && it.elevacao >= 0f }
        val melhor = FloatArray(8) { -1f }
        for (s in rastreados) {
            if (s.elevacao < 5f || s.elevacao > 70f) continue
            val i = setor(s.azimute)
            if (s.sinal > melhor[i]) melhor[i] = s.sinal
        }
        val fracos = BooleanArray(8) { melhor[it] in 0f..SINAL_FRACO }
        val bons = BooleanArray(8) { melhor[it] >= SINAL_BOM }

        val altos = rastreados.filter { it.elevacao >= ELEVACAO_TETO }
        val sinais = rastreados.map { it.sinal }.sorted()
        val mediana = if (sinais.isEmpty()) 0f else sinais[sinais.size / 2]
        val coberto = rastreados.isNotEmpty() &&
            ((altos.isNotEmpty() && altos.maxOf { it.sinal } < SINAL_FRACO) || mediana < SINAL_COBERTO)

        return when {
            rastreados.isEmpty() ->
                Resultado(fracos, bons, Estado.PROCURANDO, "Procurando satélites...")
            coberto -> Resultado(
                fracos, bons, Estado.COBERTO,
                "Parece local coberto (casa, garagem, baú). Vá para um lugar aberto."
            )
            fracos.any { it } -> {
                // Junta as direções bloqueadas em texto (no máximo 3)
                val nomes = (0 until 8).filter { fracos[it] }.map { i ->
                    if (rumo != null) RELATIVO[setor(i * 45f - rumo)] else ABSOLUTO[i]
                }.distinct().take(3)
                val lista = if (nomes.size == 1) nomes[0]
                else nomes.dropLast(1).joinToString(", ") + " e " + nomes.last()
                Resultado(
                    fracos, bons, Estado.OBSTACULO,
                    "Obstáculo provável $lista (prédio, parede ou árvore)"
                )
            }
            else -> Resultado(
                fracos, bons, Estado.LIVRE, "Céu aberto: nenhum obstáculo forte detectado"
            )
        }
    }
}

/**
 * Mapa do céu. Centro = em cima da sua cabeça; borda = horizonte.
 * Com bússola, gira com o celular: em cima é para onde o celular aponta (Frente).
 * Verde = usado na posição; cinza = visto, não usado; bolinha maior = sinal mais forte;
 * anel laranja = L5. Faixa vermelha = direção com sinal fraco (obstáculo provável).
 */
class CeuView(context: Context, private val laranja: Int) : View(context) {

    /** Para onde o celular aponta (graus do norte verdadeiro); null = norte para cima. */
    var rumo: Float? = null

    private val d = resources.displayMetrics.density
    private val linha = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * d
    }
    private val texto = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 12f * d
        textAlign = Paint.Align.CENTER
    }
    private val norte = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = laranja
        textSize = 12f * d
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val faixa = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ponto = Paint(Paint.ANTI_ALIAS_FLAG)
    private val anel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * d
        color = laranja
    }
    private val letra = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 9f * d
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val oval = RectF()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // Quadrado do maior tamanho que couber
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val lado = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) w
        else minOf(w, h)
        setMeasuredDimension(lado, lado)
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(width, height) / 2f - 22f * d
        val giro = rumo ?: 0f
        val sats = GpsState.satelites
        val analise = AnaliseCeu.analisar(sats, rumo)

        // Faixas: vermelha = sinal fraco naquela direção; verde = sinal bom
        oval.set(cx - r, cy - r, cx + r, cy + r)
        for (i in 0 until 8) {
            val cor = when {
                analise.fracos[i] -> Color.argb(60, 220, 40, 40)
                analise.bons[i] -> Color.argb(28, 0, 160, 50)
                else -> continue
            }
            faixa.color = cor
            // 0° da tela = em cima; o Android desenha arcos a partir das 3 h
            val centro = i * 45f - giro
            canvas.drawArc(oval, centro - 22.5f - 90f, 45f, true, faixa)
        }

        // Anéis: horizonte, 30° e 60° de altura
        linha.color = if (Tema.noite) Color.rgb(80, 80, 80) else Color.rgb(215, 215, 215)
        canvas.drawCircle(cx, cy, r, linha)
        canvas.drawCircle(cx, cy, r * 2f / 3f, linha)
        canvas.drawCircle(cx, cy, r / 3f, linha)
        canvas.drawLine(cx - r, cy, cx + r, cy, linha)
        canvas.drawLine(cx, cy - r, cx, cy + r, linha)

        texto.color = if (Tema.noite) Color.rgb(160, 160, 160) else Color.rgb(110, 110, 110)
        if (rumo != null) {
            canvas.drawText("Frente", cx, cy - r - 7f * d, texto)
            canvas.drawText("Atrás", cx, cy + r + 16f * d, texto)
            canvas.save()
            canvas.rotate(-90f, cx - r - 10f * d, cy)
            canvas.drawText("Esquerda", cx - r - 10f * d, cy, texto)
            canvas.restore()
            canvas.save()
            canvas.rotate(90f, cx + r + 10f * d, cy)
            canvas.drawText("Direita", cx + r + 10f * d, cy, texto)
            canvas.restore()
            // "N" laranja na borda, mostrando o norte
            val a = Math.toRadians((-giro).toDouble())
            canvas.drawText(
                "N",
                cx + (r - 10f * d) * sin(a).toFloat(),
                cy - (r - 10f * d) * cos(a).toFloat() + 4f * d,
                norte
            )
        } else {
            canvas.drawText("N", cx, cy - r - 7f * d, texto)
            canvas.drawText("S", cx, cy + r + 16f * d, texto)
            canvas.drawText("L", cx + r + 10f * d, cy + 4f * d, texto)
            canvas.drawText("O", cx - r - 10f * d, cy + 4f * d, texto)
        }

        // Você, no centro
        ponto.color = laranja
        canvas.drawCircle(cx, cy, 4f * d, ponto)

        // Satélites
        for (s in sats) {
            if (s.elevacao < 0f) continue
            val dist = r * (90f - s.elevacao) / 90f
            val a = Math.toRadians((s.azimute - giro).toDouble())
            val x = cx + dist * sin(a).toFloat()
            val y = cy - dist * cos(a).toFloat()
            val raio = (4f + (s.sinal.coerceIn(10f, 45f) - 10f) / 35f * 6f) * d
            ponto.color = if (s.emUso) Color.rgb(0, 160, 50) else Color.rgb(160, 160, 160)
            canvas.drawCircle(x, y, raio, ponto)
            if (s.l5) canvas.drawCircle(x, y, raio + 3f * d, anel)
            canvas.drawText(sigla(s.sistema), x, y + 3f * d, letra)
        }
    }

    private fun sigla(sistema: Int) = when (sistema) {
        GnssStatus.CONSTELLATION_GPS -> "G"
        GnssStatus.CONSTELLATION_GLONASS -> "R"
        GnssStatus.CONSTELLATION_GALILEO -> "E"
        GnssStatus.CONSTELLATION_BEIDOU -> "C"
        GnssStatus.CONSTELLATION_QZSS -> "J"
        GnssStatus.CONSTELLATION_SBAS -> "S"
        else -> ""
    }
}

/**
 * Uma barrinha por sistema de satélites (GPS, GLONASS, Galileo, BeiDou).
 * Cor forte = satélites em uso na posição; cor clara = satélites vistos.
 * Vermelho: poucos em uso; amarelo: médio; verde: bastante. A barra sobe suave.
 */
class BarrasSistemas(context: Context) : View(context) {

    companion object {
        /** Satélites em uso para a barra ficar cheia. */
        const val BARRA_CHEIA = 12f
        /** A partir de quantos em uso a barra fica amarela e verde. */
        const val AMARELO_A_PARTIR = 3
        const val VERDE_A_PARTIR = 6
    }

    private val sistemas = intArrayOf(
        GnssStatus.CONSTELLATION_GPS, GnssStatus.CONSTELLATION_GLONASS,
        GnssStatus.CONSTELLATION_GALILEO, GnssStatus.CONSTELLATION_BEIDOU
    )
    private val nomes = arrayOf("GPS", "GLONASS", "Galileo", "BeiDou")
    private val mostraUso = FloatArray(4)
    private val mostraVistos = FloatArray(4)
    private val d = resources.displayMetrics.density
    private val nome = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11f * d }
    private val numero = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 12f * d
        isFakeBoldText = true
        textAlign = Paint.Align.RIGHT
    }
    private val trilho = Paint(Paint.ANTI_ALIAS_FLAG)
    private val barra = Paint(Paint.ANTI_ALIAS_FLAG)
    private val caixa = RectF()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), (34f * d).toInt())
    }

    private fun cor(uso: Int) = when {
        uso >= VERDE_A_PARTIR -> Color.rgb(0, 160, 50)
        uso >= AMARELO_A_PARTIR -> Color.rgb(235, 170, 0)
        else -> Color.rgb(210, 20, 20)
    }

    override fun onDraw(canvas: Canvas) {
        val sats = if (GpsState.running) GpsState.satelites else emptyList()
        val coluna = width / 4f
        val alturaBarra = 8f * d
        val topoBarra = 18f * d
        var animando = false
        nome.color = if (Tema.noite) Color.rgb(190, 190, 190) else Color.rgb(90, 90, 90)
        trilho.color = if (Tema.noite) Color.rgb(55, 55, 55) else Color.rgb(232, 232, 232)

        for (i in 0 until 4) {
            val uso = sats.count { it.sistema == sistemas[i] && it.emUso }
            val vistos = sats.count { it.sistema == sistemas[i] }
            // Anda um pouco por quadro até o valor real (a barra "sobe")
            mostraUso[i] += (uso - mostraUso[i]) * 0.2f
            mostraVistos[i] += (vistos - mostraVistos[i]) * 0.2f
            if (kotlin.math.abs(uso - mostraUso[i]) > 0.02f ||
                kotlin.math.abs(vistos - mostraVistos[i]) > 0.02f
            ) animando = true

            val x0 = i * coluna + 6f * d
            val x1 = (i + 1) * coluna - 6f * d
            canvas.drawText(nomes[i], x0, 12f * d, nome)
            val c = cor(uso)
            numero.color = if (GpsState.running) c else nome.color
            canvas.drawText(if (GpsState.running) "$uso" else "–", x1, 12f * d, numero)

            val raio = alturaBarra / 2f
            caixa.set(x0, topoBarra, x1, topoBarra + alturaBarra)
            canvas.drawRoundRect(caixa, raio, raio, trilho)
            val largura = x1 - x0
            // Vistos: cor clara
            val wv = largura * (mostraVistos[i] / BARRA_CHEIA).coerceIn(0f, 1f)
            if (wv > 1f) {
                barra.color = Color.argb(70, Color.red(c), Color.green(c), Color.blue(c))
                caixa.set(x0, topoBarra, x0 + maxOf(wv, alturaBarra), topoBarra + alturaBarra)
                canvas.drawRoundRect(caixa, raio, raio, barra)
            }
            // Em uso: cor forte
            val wu = largura * (mostraUso[i] / BARRA_CHEIA).coerceIn(0f, 1f)
            if (wu > 1f) {
                barra.color = c
                caixa.set(x0, topoBarra, x0 + maxOf(wu, alturaBarra), topoBarra + alturaBarra)
                canvas.drawRoundRect(caixa, raio, raio, barra)
            }
        }
        if (animando) postInvalidateOnAnimation()
    }
}
