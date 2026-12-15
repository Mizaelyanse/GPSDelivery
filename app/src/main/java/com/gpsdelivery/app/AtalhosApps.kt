package com.gpsdelivery.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * Os 2 apps escolhidos pelo motoboy (corrida e navegação).
 * Ficam só na memória e são apagados ao desligar. São apenas atalhos:
 * o GPS do Android é o mesmo para todos os apps.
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

/** Quadradinho com o ícone de um app escolhido (ou o convite para escolher). */
class SlotApp(
    private val activity: Activity,
    private val titulo: String,
    private val laranja: Int,
    private val ler: () -> String?,
    private val gravar: (String?) -> Unit
) : LinearLayout(activity) {

    private val icone = ImageView(activity)
    private val nome = TextView(activity)
    private val status = TextView(activity)

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        setPadding(dp(4), dp(6), dp(4), dp(6))
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(6).toFloat()
            setColor(Color.WHITE)
            setStroke(dp(2), laranja)
        }

        addView(icone, LayoutParams(dp(36), dp(36)))

        nome.setTextColor(Color.BLACK)
        nome.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        nome.gravity = Gravity.CENTER
        nome.maxLines = 1
        nome.ellipsize = TextUtils.TruncateAt.END
        addView(nome, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
        status.setTypeface(Typeface.DEFAULT_BOLD)
        status.gravity = Gravity.CENTER
        addView(status, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        setOnClickListener { abrirOuEscolher() }
        setOnLongClickListener { escolher(); true }
        atualizar()
    }

    /** Redesenha o slot com o app escolhido e a permissão atual dele. */
    fun atualizar() {
        val pm = activity.packageManager
        val pacote = ler()
        val info = pacote?.let {
            try { pm.getApplicationInfo(it, 0) } catch (e: Exception) { null }
        }
        if (pacote == null || info == null) {
            if (pacote != null) gravar(null) // desinstalado
            icone.setImageResource(android.R.drawable.ic_input_add)
            icone.setColorFilter(laranja)
            nome.text = titulo
            status.text = "toque p/ escolher"
            status.setTextColor(Color.GRAY)
            return
        }
        icone.clearColorFilter()
        icone.setImageDrawable(pm.getApplicationIcon(info))
        nome.text = pm.getApplicationLabel(info)
        // Dado real do Android: o app escolhido tem localização precisa?
        val fine = pm.checkPermission(Manifest.permission.ACCESS_FINE_LOCATION, pacote) ==
            PackageManager.PERMISSION_GRANTED
        val coarse = pm.checkPermission(Manifest.permission.ACCESS_COARSE_LOCATION, pacote) ==
            PackageManager.PERMISSION_GRANTED
        when {
            fine -> {
                status.text = "✓ loc. precisa"
                status.setTextColor(Color.rgb(0, 160, 50))
            }
            coarse -> {
                status.text = "✗ loc. aproximada"
                status.setTextColor(Color.rgb(210, 20, 20))
            }
            else -> {
                status.text = "✗ sem localização"
                status.setTextColor(Color.rgb(210, 20, 20))
            }
        }
    }

    private fun abrirOuEscolher() {
        val pacote = ler()
        if (pacote == null) {
            escolher()
            return
        }
        val intent = activity.packageManager.getLaunchIntentForPackage(pacote)
        if (intent == null) {
            gravar(null)
            atualizar()
            escolher()
            return
        }
        activity.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun escolher() {
        val apps = listarApps(activity)
        val adapter = object : ArrayAdapter<AppInstalado>(activity, 0, apps) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val linha = (convertView as? LinearLayout) ?: LinearLayout(context).apply {
                    orientation = HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(16), dp(10), dp(16), dp(10))
                    addView(ImageView(context), LayoutParams(dp(32), dp(32)))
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
                return linha
            }
        }
        val dialog = AlertDialog.Builder(activity)
            .setTitle("Escolha: $titulo")
            .setAdapter(adapter) { _, which ->
                gravar(apps[which].pacote)
                atualizar()
            }
            .setNegativeButton("CANCELAR", null)
        if (ler() != null) {
            dialog.setNeutralButton("REMOVER") { _, _ ->
                gravar(null)
                atualizar()
            }
        }
        if (apps.isEmpty()) {
            Toast.makeText(activity, "Nenhum app encontrado", Toast.LENGTH_SHORT).show()
            return
        }
        dialog.show()
    }

    companion object {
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
}
