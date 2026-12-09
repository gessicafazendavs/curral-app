package com.fazendavs.curral

import android.content.Context
import java.security.MessageDigest

/**
 * Login do app. Pede a senha TODA VEZ que o app abre (sessao so vale enquanto o app esta aberto).
 * O primeiro acesso valida online; depois funciona offline conferindo contra o ultimo login.
 */
object Session {
    // Endereco do portal Fazenda VS (publico; nenhuma senha fica em texto no app)
    const val LOGIN_URL = "https://fazenda-vs.gessicafazendavs.workers.dev/api/app-login"

    // Autenticado nesta abertura do app. Nao persiste: ao fechar e abrir, pede senha de novo.
    @Volatile private var ativo = false

    private fun prefs(ctx: Context) =
        ctx.getSharedPreferences("sessao", Context.MODE_PRIVATE)

    fun logado(ctx: Context): Boolean = ativo

    fun nome(ctx: Context): String = prefs(ctx).getString("nome", "").orEmpty()

    fun cpf(ctx: Context): String = prefs(ctx).getString("cpf", "").orEmpty()

    private fun hash(cpf: String, senha: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest((cpf + "|" + senha).toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    /** Login online bem-sucedido: marca ativo e guarda o CPF/nome + hash pra permitir acesso offline. */
    fun entrar(ctx: Context, cpf: String, nome: String, senha: String) {
        prefs(ctx).edit()
            .putString("cpf", cpf)
            .putString("nome", nome)
            .putString("ph", hash(cpf, senha))
            .apply()
        ativo = true
    }

    /** Confere o login offline (sem internet) contra o ultimo acesso online. */
    fun conferirOffline(ctx: Context, cpf: String, senha: String): Boolean {
        val ph = prefs(ctx).getString("ph", "").orEmpty()
        return ph.isNotBlank() && ph == hash(cpf, senha)
    }

    /** Marca autenticado nesta abertura (usado quando o login passou offline). */
    fun marcarAtivo() { ativo = true }

    fun sair(ctx: Context) {
        ativo = false
        prefs(ctx).edit().remove("cpf").remove("nome").remove("ph").apply()
    }
}
