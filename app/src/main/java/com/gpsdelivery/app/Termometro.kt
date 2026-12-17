package com.gpsdelivery.app

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.view.View

/**
 * Temperatura do celular: a da bateria (em °C), que todo Android informa sem permissão,
 * e o nível de aquecimento do sistema (Android 10+). Nada é guardado.
 */
object Calor {
    /** A partir daqui o termômetro fica amarelo. */
    const val TEMP_ATENCAO = 38f
    /** A partir daqui fica vermelho e avisa por notificação. */
    const val TEMP_QUENTE = 42f
    /** Abaixo disso o aviso some (evita ficar liga/desliga perto do limite). */
    const val TEMP_ALIVIO = 40f

    /** Temperatura da bateria em °C; -1 se o celular não informar. */
    fun tempBateria(ctx: Context): Float {
        val i: Intent = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?: return -1f
        val dec = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        return if (dec == Int.MIN_VALUE || dec <= 0) -1f else dec / 10f
    }

    /** O próprio Android já está esquentando a ponto de se proteger (moderado ou pior). */
    fun sistemaQuente(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < 29) return false
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.currentThermalStatus >= PowerManager.THERMAL_STATUS_MODERATE
    }

    fun cor(temp: Float): Int = when {
        temp < 0f -> Color.rgb(160, 160, 160)
        temp >= TEMP_QUENTE -> Color.rgb(210, 20, 20)
        temp >= TEMP_ATENCAO -> Color.rgb(235, 170, 0)
        else -> Color.rgb(0, 160, 50)
    }
}

/**
 * Termômetro colorido: o líquido sobe conforme a temperatura (20 °C a 50 °C),
 * passando do verde ao amarelo e ao vermelho; o bulbo tem a cor de agora.
 */
class Termometro(context: Context) : View(context) {

    /** Temperatura em °C (-1 = desconhecida). */
    var temp = -1f
        set(v) {
            field = v
            invalidate()
        }

    private val d = resources.displayMetrics.density
    private val tubo = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borda = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * d
    }
    private val liquido = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bulbo = Paint(Paint.ANTI_ALIAS_FLAG)
    private val marca = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 1f * d }
    private val r = RectF()
    private var mostrada = 20f

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val raioBulbo = minOf(w / 2f, 11f * d)
        val largTubo = raioBulbo * 0.9f
        val topo = 2f * d
        val baseTubo = h - raioBulbo * 1.6f

        // Sobe/desce suave até o valor real
        val alvo = if (temp < 0f) 20f else temp.coerceIn(20f, 50f)
        mostrada += (alvo - mostrada) * 0.15f
        val animando = kotlin.math.abs(alvo - mostrada) > 0.05f

        tubo.color = if (Tema.noite) Color.rgb(55, 55, 55) else Color.rgb(235, 235, 235)
        borda.color = if (Tema.noite) Color.rgb(90, 90, 90) else Color.rgb(200, 200, 200)
        r.set(cx - largTubo / 2f, topo, cx + largTubo / 2f, baseTubo + raioBulbo)
        canvas.drawRoundRect(r, largTubo / 2f, largTubo / 2f, tubo)
        canvas.drawRoundRect(r, largTubo / 2f, largTubo / 2f, borda)

        // Marcas de 38 °C e 42 °C
        marca.color = borda.color
        for (t in floatArrayOf(Calor.TEMP_ATENCAO, Calor.TEMP_QUENTE)) {
            val y = baseTubo - (t - 20f) / 30f * (baseTubo - topo)
            canvas.drawLine(cx + largTubo / 2f, y, cx + largTubo / 2f + 4f * d, y, marca)
        }

        // Líquido: degradê verde -> amarelo -> vermelho, até a altura da temperatura
        val yNivel = baseTubo - (mostrada - 20f) / 30f * (baseTubo - topo)
        liquido.shader = LinearGradient(
            0f, baseTubo, 0f, topo,
            intArrayOf(Color.rgb(0, 160, 50), Color.rgb(235, 170, 0), Color.rgb(210, 20, 20)),
            floatArrayOf(0f, 0.55f, 0.85f), Shader.TileMode.CLAMP
        )
        val m = largTubo * 0.28f
        if (temp >= 0f) {
            r.set(cx - largTubo / 2f + m, yNivel, cx + largTubo / 2f - m, baseTubo + raioBulbo)
            canvas.drawRoundRect(r, largTubo / 2f, largTubo / 2f, liquido)
        }

        // Bulbo com a cor de agora
        bulbo.color = Calor.cor(temp)
        val cyBulbo = h - raioBulbo - 1f * d
        canvas.drawCircle(cx, cyBulbo, raioBulbo, bulbo)
        borda.color = Color.WHITE
        borda.alpha = 120
        canvas.drawCircle(cx, cyBulbo, raioBulbo - 2f * d, borda)
        borda.alpha = 255

        if (animando) postInvalidateOnAnimation()
    }
}
