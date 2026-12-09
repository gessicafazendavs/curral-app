package com.fazendavs.curral

import android.content.Context

/** Guarda o usuario logado no app (valida online uma vez, depois funciona offline). */
object Session {
    // Endereco do portal Fazenda VS (publico; nenhuma senha fica no app)
    const val LOGIN_URL = "https://fazenda-vs.gessicafazendavs.workers.dev/api/app-login"

    private fun prefs(ctx: Context) =
        ctx.getSharedPreferences("sessao", Context.MODE_PRIVATE)

    fun logado(ctx: Context): Boolean = prefs(ctx).getString("cpf", "").orEmpty().isNotBlank()

    fun nome(ctx: Context): String = prefs(ctx).getString("nome", "").orEmpty()

    fun cpf(ctx: Context): String = prefs(ctx).getString("cpf", "").orEmpty()

    fun salvar(ctx: Context, cpf: String, nome: String) {
        prefs(ctx).edit().putString("cpf", cpf).putString("nome", nome).apply()
    }

    fun sair(ctx: Context) {
        prefs(ctx).edit().remove("cpf").remove("nome").apply()
    }
}
