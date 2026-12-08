package com.fazendavs.curral

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Baixa a lista de chips cadastrados (animais ativos) do Gado e guarda no cache local.
 * Chamado toda vez que o app abre e tambem ao entrar no Nascimento.
 */
object Chips {
    const val PADRAO = "https://fazenda-vs.gessicafazendavs.workers.dev/api/chips-gado"

    fun atualizar(ctx: Context, aoTerminar: ((Set<String>) -> Unit)? = null) {
        val prefs = ctx.getSharedPreferences("curral", Context.MODE_PRIVATE)
        val url = (prefs.getString("chipsUrl", "") ?: "").ifBlank { PADRAO }
        if (url.isBlank()) return
        Thread {
            try {
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10000; readTimeout = 10000
                }
                if (conn.responseCode in 200..299) {
                    val resp = conn.inputStream.bufferedReader().use { it.readText() }
                    val arr = JSONArray(resp)
                    val novos = HashSet<String>()
                    for (i in 0 until arr.length()) {
                        val c = arr.get(i)
                        val chip = if (c is JSONObject) c.optString("chip") else c.toString()
                        if (chip.isNotBlank()) novos.add(chip)
                    }
                    conn.disconnect()
                    if (novos.isNotEmpty()) {
                        prefs.edit().putString("chipsCache", novos.joinToString(",")).apply()
                        aoTerminar?.invoke(novos)
                    }
                } else conn.disconnect()
            } catch (_: Exception) { }
        }.start()
    }
}
