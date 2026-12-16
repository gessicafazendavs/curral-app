package com.fazendavs.curral

import android.content.Context

/** Código sequencial do lote (01, 02, 03...). Guardado no aparelho e avança a cada lote salvo. */
object Lote {
    private fun prefs(ctx: Context) =
        ctx.getSharedPreferences("lote", Context.MODE_PRIVATE)

    /** Próximo código a usar, com 2 dígitos (01, 02... 10, 11...). */
    fun proximo(ctx: Context): String {
        val n = prefs(ctx).getInt("proximo", 1)
        return n.toString().padStart(2, '0')
    }

    /** Código aleatório (4 dígitos) pra pesagem de rotina. */
    fun aleatorio(): String = (1000..9999).random().toString()

    /** Marca o código como usado: o próximo passa a ser (usado + 1). */
    fun usado(ctx: Context, codigo: String) {
        val n = codigo.filter { it.isDigit() }.toIntOrNull()
            ?: prefs(ctx).getInt("proximo", 1)
        prefs(ctx).edit().putInt("proximo", n + 1).apply()
    }
}
