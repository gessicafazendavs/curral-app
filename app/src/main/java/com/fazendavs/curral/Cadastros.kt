package com.fazendavs.curral

import android.app.Activity
import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Baixa os cadastros (comprador / vendedor / raça / ...) feitos no painel do Curral
 * e guarda no cache local, pra o app oferecer nas telas de entrada/saída/nascimento.
 */
object Cadastros {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("curral", Context.MODE_PRIVATE)
    private fun baseUrl(ctx: Context) =
        ((prefs(ctx).getString("syncUrl", "") ?: "").ifBlank { Sync.URL_PADRAO }).trimEnd('/')

    fun atualizar(ctx: Context, aoTerminar: (() -> Unit)? = null) {
        Thread {
            try {
                val f = URLEncoder.encode(Sync.fazenda(ctx), "UTF-8")
                val conn = (URL(baseUrl(ctx) + "/cadastros?fazenda=" + f)
                    .openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10000; readTimeout = 10000
                }
                if (conn.responseCode in 200..299) {
                    val resp = conn.inputStream.bufferedReader().use { it.readText() }
                    val j = JSONObject(resp)
                    if (j.optBoolean("ok")) {
                        val ed = prefs(ctx).edit()
                            .putString("cadastrosCache", j.optJSONArray("cadastros")?.toString() ?: "[]")
                        // v9.38: motivos de SAIDA (os mesmos do DAR SAIDA do computador), pro botao MOTIVO da tela de SAIDA
                        j.optJSONArray("motivosSaida")?.let { ed.putString("motivosSaidaCache", it.toString()) }
                        ed.apply()
                    }
                }
                conn.disconnect()
            } catch (_: Exception) {}
            (ctx as? Activity)?.runOnUiThread { aoTerminar?.invoke() } ?: aoTerminar?.invoke()
        }.start()
    }

    /** v9.38: motivos de SAIDA oferecidos no tablet (os mais usados primeiro). Sem lista guardada: VENDA e MORTE. */
    fun motivosSaida(ctx: Context): List<String> {
        val out = ArrayList<String>()
        try {
            val arr = JSONArray(prefs(ctx).getString("motivosSaidaCache", "[]") ?: "[]")
            for (i in 0 until arr.length()) {
                val m = arr.optString(i).trim().uppercase()
                if (m.isNotBlank() && !out.contains(m)) out.add(m)
            }
        } catch (_: Exception) {}
        if (out.isEmpty()) { out.add("VENDA"); out.add("MORTE") }
        return out
    }

    /** Nomes cadastrados de um tipo (ex: "COMPRADOR", "RAÇA"). */
    fun lista(ctx: Context, tipo: String): List<String> {
        val out = ArrayList<String>()
        try {
            val arr = JSONArray(prefs(ctx).getString("cadastrosCache", "[]") ?: "[]")
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (o.optString("tipo").equals(tipo, true)) {
                    val nome = o.optString("nome").trim()
                    if (nome.isNotBlank() && !out.contains(nome)) out.add(nome)
                }
            }
        } catch (_: Exception) {}
        return out
    }
}
