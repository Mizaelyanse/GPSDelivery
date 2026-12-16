package com.gpsdelivery.app

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import java.util.Calendar

/**
 * Cores do dia e da noite. À noite (pelo horário do celular) a tela fica escura
 * para não ofuscar no suporte da moto. A abertura e as cores da marca não mudam.
 */
object Tema {
    /** Começo e fim da noite (horas do relógio do celular). */
    const val NOITE_INICIO = 18
    const val NOITE_FIM = 6

    @Volatile var noite = false

    /** É noite agora, pelo relógio do celular? */
    fun calcular(): Boolean {
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return h >= NOITE_INICIO || h < NOITE_FIM
    }

    val fundo get() = if (noite) Color.rgb(16, 16, 16) else Color.WHITE
    val cartao get() = if (noite) Color.rgb(30, 30, 30) else Color.WHITE
    val texto get() = if (noite) Color.rgb(236, 236, 236) else Color.rgb(34, 34, 34)
    val textoSec get() = if (noite) Color.rgb(190, 190, 190) else Color.rgb(60, 60, 60)
    val textoLista get() = if (noite) Color.rgb(220, 220, 220) else Color.rgb(40, 40, 40)
    val linha get() = if (noite) Color.rgb(52, 52, 52) else Color.rgb(230, 230, 230)
    val dica get() = if (noite) Color.rgb(130, 130, 130) else Color.rgb(150, 150, 150)
    val avisoFundo get() = if (noite) Color.rgb(60, 24, 24) else Color.rgb(253, 236, 234)
    val avisoTexto get() = if (noite) Color.rgb(255, 138, 128) else Color.rgb(210, 20, 20)

    /** Janela (diálogo) clara de dia e escura à noite, com botões laranja. */
    fun dialogo(ctx: Context): AlertDialog.Builder =
        AlertDialog.Builder(ctx, if (noite) R.style.Dialogo_Escuro else R.style.Dialogo_Claro)
}
