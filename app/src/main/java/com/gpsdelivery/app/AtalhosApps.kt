package com.gpsdelivery.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import kotlin.math.cos
import kotlin.math.sin

/**
 * Os 2 apps escolhidos pelo motoboy (trabalho e navegação).
 * Ficam só na memória e são apagados ao desligar.
 */
object AppsEscolhidos {
    @Volatile var corrida: String? = null
    @Volatile var navegacao: String? = null

    fun limpar() {
        corrida = null
        navegacao = null
    }
}

/** Um app que aparece na lista de escolha. */
class AppInstalado(val pacote: String, val nome: String)

/** Lista de escolha de apps instalados. */
object EscolhaApp {

    const val PERGUNTA_TRABALHO = "Selecione seu app de trabalho"
    const val EXEMPLOS_TRABALHO = "Ex.: iFood, 99Food, Keeta, Uber"
    const val PERGUNTA_NAVEGACAO = "Escolha seu app de navegação padrão"
    const val EXEMPLOS_NAVEGACAO = "Ex.: Google Maps, Waze"

    /** Escolhe o app de trabalho e, em seguida, o de navegação. */
    fun escolherOsDois(activity: Activity, mudou: () -> Unit) {
        abrir(activity, PERGUNTA_TRABALHO, EXEMPLOS_TRABALHO) { p ->
            AppsEscolhidos.corrida = p
            mudou()
            abrir(activity, PERGUNTA_NAVEGACAO, EXEMPLOS_NAVEGACAO) { n ->
                AppsEscolhidos.navegacao = n
                mudou()
            }
        }
    }

    /** Abre a lista de apps e chama escolhido(pacote) ao tocar em um. */
    fun abrir(
        activity: Activity,
        pergunta: String,
        exemplos: String,
        escolhido: (String) -> Unit
    ) {
        val d = activity.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        val apps = listarApps(activity)
        if (apps.isEmpty()) {
            Toast.makeText(activity, "Nenhum app encontrado", Toast.LENGTH_SHORT).show()
            return
        }
        val adapter = object : ArrayAdapter<AppInstalado>(activity, 0, apps) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val linha = (convertView as? LinearLayout) ?: LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(16), dp(10), dp(16), dp(10))
                    addView(ImageView(context), LinearLayout.LayoutParams(dp(32), dp(32)))
                    addView(TextView(context).apply {
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                        setPadding(dp(14), 0, 0, 0)
                    })
                }
                val app = getItem(position)!!
                val pm = context.packageManager
                val img = linha.getChildAt(0) as ImageView
                val txt = linha.getChildAt(1) as TextView
                img.setImageDrawable(
                    try { pm.getApplicationIcon(app.pacote) } catch (e: Exception) { null }
                )
                txt.text = app.nome
                txt.setTextColor(Tema.texto)
                return linha
            }
        }
        val cabecalho = TextView(activity)
        cabecalho.text = "$pergunta\n$exemplos"
        cabecalho.setTextColor(Tema.texto)
        cabecalho.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
        cabecalho.setPadding(dp(20), dp(18), dp(20), dp(8))
        Tema.dialogo(activity)
            .setCustomTitle(cabecalho)
            .setAdapter(adapter) { _, which -> escolhido(apps[which].pacote) }
            .setNegativeButton("CANCELAR", null)
            .show()
    }

    /** Apps instalados que abrem pela tela inicial, em ordem alfabética. */
    fun listarApps(context: Context): List<AppInstalado> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(intent, 0)
            .map { it.activityInfo.packageName }
            .distinct()
            .filter { it != context.packageName }
            .mapNotNull { p ->
                try {
                    AppInstalado(p, pm.getApplicationLabel(pm.getApplicationInfo(p, 0)).toString())
                } catch (e: Exception) {
                    null
                }
            }
            .sortedBy { it.nome.lowercase() }
    }
}

/**
 * Os ícones dos 2 apps escolhidos, girando em círculo enquanto o GPS está ligado.
 * Toque simples só mostra uma dica; tocar e segurar troca os apps.
 */
class OrbitaApps(context: Context, private val laranja: Int) : View(context) {

    private var iconeTrabalho: Drawable? = null
    private var iconeNavegacao: Drawable? = null
    private val d = resources.displayMetrics.density
    private val anel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * d
        color = Color.argb(70, Color.red(laranja), Color.green(laranja), Color.blue(laranja))
    }
    private val vazio = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * d
        color = laranja
        strokeCap = Paint.Cap.ROUND
    }
    private val clip = Path()

    /** Gira enquanto o GPS está ligado. */
    var girando = false
        set(v) {
            if (field == v) return
            if (v) inicio = SystemClock.uptimeMillis() - (anguloParado / 360f * VOLTA_MS).toLong()
            else anguloParado = anguloAtual()
            field = v
            invalidate()
        }
    private var inicio = 0L
    private var anguloParado = -90f

    /** Recarrega os ícones dos apps escolhidos. */
    fun atualizar() {
        iconeTrabalho = icone(AppsEscolhidos.corrida)
        iconeNavegacao = icone(AppsEscolhidos.navegacao)
        if (AppsEscolhidos.corrida != null && iconeTrabalho == null) AppsEscolhidos.corrida = null
        if (AppsEscolhidos.navegacao != null && iconeNavegacao == null) AppsEscolhidos.navegacao = null
        invalidate()
    }

    private fun icone(pacote: String?): Drawable? = pacote?.let {
        try { context.packageManager.getApplicationIcon(it) } catch (e: Exception) { null }
    }

    private fun anguloAtual(): Float =
        if (girando) ((SystemClock.uptimeMillis() - inicio) % VOLTA_MS) * 360f / VOLTA_MS
        else anguloParado

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val tam = minOf(width, height) * 0.40f
        val raio = minOf(width, height) / 2f - tam / 2f - 2f * d
        canvas.drawCircle(cx, cy, raio, anel)

        val a = Math.toRadians(anguloAtual().toDouble())
        desenhar(canvas, iconeTrabalho, cx + raio * cos(a).toFloat(), cy + raio * sin(a).toFloat(), tam)
        desenhar(
            canvas, iconeNavegacao,
            cx + raio * cos(a + Math.PI).toFloat(), cy + raio * sin(a + Math.PI).toFloat(), tam
        )
        if (girando) postInvalidateOnAnimation()
    }

    private fun desenhar(canvas: Canvas, icone: Drawable?, x: Float, y: Float, tam: Float) {
        val r = tam / 2f
        if (icone == null) {
            // Ainda não escolhido: círculo laranja com "+"
            canvas.drawCircle(x, y, r - 1f * d, vazio)
            canvas.drawLine(x - r * 0.4f, y, x + r * 0.4f, y, vazio)
            canvas.drawLine(x, y - r * 0.4f, x, y + r * 0.4f, vazio)
            return
        }
        canvas.save()
        clip.reset()
        clip.addCircle(x, y, r, Path.Direction.CW)
        canvas.clipPath(clip)
        icone.setBounds((x - r).toInt(), (y - r).toInt(), (x + r).toInt(), (y + r).toInt())
        icone.draw(canvas)
        canvas.restore()
    }

    companion object {
        /** Tempo de uma volta completa. */
        const val VOLTA_MS = 2400L
    }
}
