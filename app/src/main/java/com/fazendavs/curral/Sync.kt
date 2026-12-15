package com.fazendavs.curral

import android.app.Activity
import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Fala com o servidor compartilhado (curral-sync): manda os manejos e puxa o estado,
 * pra todos os celulares trabalharem juntos.
 */
object Sync {
    const val URL_PADRAO = "https://curral-sync.gessicafazendavs.workers.dev"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("curral", Context.MODE_PRIVATE)
    private fun baseUrl(ctx: Context) =
        ((prefs(ctx).getString("syncUrl", "") ?: "").ifBlank { URL_PADRAO }).trimEnd('/')
    private fun token(ctx: Context) = prefs(ctx).getString("token", "") ?: ""
    // Travado em VS: todos os celulares mandam pro mesmo lugar (nao digitar nome de fazenda).
    fun fazenda(ctx: Context) = "VS"

    fun temToken(ctx: Context) = token(ctx).isNotBlank()

    private fun uiThread(ctx: Context, run: () -> Unit) {
        (ctx as? Activity)?.runOnUiThread(run) ?: run()
    }

    /** Manda um manejo pro servidor. cb(ok) na thread da tela. */
    fun enviarManejo(ctx: Context, body: JSONObject, cb: (Boolean) -> Unit) {
        try { body.put("fazenda", fazenda(ctx)) } catch (_: Exception) {}
        Thread {
            val ok = try {
                val conn = (URL(baseUrl(ctx) + "/manejo")
                    .openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"; connectTimeout = 15000; readTimeout = 15000; doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("Authorization", "Bearer " + token(ctx))
                }
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode; conn.disconnect(); code in 200..299
            } catch (e: Exception) { false }
            uiThread(ctx) { cb(ok) }
        }.start()
    }

    /** Chips cadastrados pelo app no servidor (entradas ativas). Chamar DE DENTRO de uma thread. */
    fun chipsDoServidorSync(ctx: Context): Set<String> {
        val set = HashSet<String>()
        try {
            val tk = token(ctx)
            if (tk.isBlank()) return set
            val f = URLEncoder.encode(fazenda(ctx), "UTF-8")
            val conn = (URL(baseUrl(ctx) + "/chips?fazenda=" + f)
                .openConnection() as HttpURLConnection).apply {
                connectTimeout = 12000; readTimeout = 12000
                setRequestProperty("Authorization", "Bearer " + tk)
            }
            if (conn.responseCode in 200..299) {
                val resp = conn.inputStream.bufferedReader().use { it.readText() }
                val arr = JSONObject(resp).optJSONArray("chips")
                if (arr != null) for (i in 0 until arr.length()) {
                    val c = arr.getString(i); if (c.isNotBlank()) set.add(c)
                }
            }
            conn.disconnect()
        } catch (_: Exception) { }
        return set
    }

    /** Chips que ja deram SAIDA (nao fazem mais parte do rebanho). Chamar DE DENTRO de uma thread. */
    fun chipsSaidaSync(ctx: Context): Set<String> {
        val set = HashSet<String>()
        try {
            val tk = token(ctx)
            if (tk.isBlank()) return set
            val f = URLEncoder.encode(fazenda(ctx), "UTF-8")
            val conn = (URL(baseUrl(ctx) + "/chips-saida?fazenda=" + f)
                .openConnection() as HttpURLConnection).apply {
                connectTimeout = 12000; readTimeout = 12000
                setRequestProperty("Authorization", "Bearer " + tk)
            }
            if (conn.responseCode in 200..299) {
                val resp = conn.inputStream.bufferedReader().use { it.readText() }
                val arr = JSONObject(resp).optJSONArray("chips")
                if (arr != null) for (i in 0 until arr.length()) {
                    val c = arr.getString(i); if (c.isNotBlank()) set.add(c)
                }
            }
            conn.disconnect()
        } catch (_: Exception) { }
        return set
    }

    /** Quantas vezes o chip deu VAZIA nos ultimos `meses` meses (servidor). cb na thread da tela; -1 se falhou. */
    fun vaziasDoChip(ctx: Context, chip: String, meses: Int, cb: (Int) -> Unit) {
        Thread {
            var n = -1
            try {
                val tk = token(ctx)
                if (tk.isNotBlank()) {
                    val f = URLEncoder.encode(fazenda(ctx), "UTF-8")
                    val ch = URLEncoder.encode(chip, "UTF-8")
                    val conn = (URL(baseUrl(ctx) + "/ultra-chip?fazenda=$f&chip=$ch&meses=$meses")
                        .openConnection() as HttpURLConnection).apply {
                        connectTimeout = 12000; readTimeout = 12000
                        setRequestProperty("Authorization", "Bearer $tk")
                    }
                    if (conn.responseCode in 200..299) {
                        val resp = conn.inputStream.bufferedReader().use { it.readText() }
                        n = JSONObject(resp).optInt("vazias", -1)
                    }
                    conn.disconnect()
                }
            } catch (_: Exception) { }
            uiThread(ctx) { cb(n) }
        }.start()
    }

    /** Puxa o estado (protocolo IATF) do servidor, atualiza o cache local e devolve os alertas. */
    fun puxarEstado(ctx: Context, cb: (List<String>) -> Unit) {
        Thread {
            var alertas: List<String> = emptyList()
            var usouServidor = false
            try {
                val f = URLEncoder.encode(fazenda(ctx), "UTF-8")
                val conn = (URL(baseUrl(ctx) + "/estado?fazenda=" + f)
                    .openConnection() as HttpURLConnection).apply {
                    connectTimeout = 12000; readTimeout = 12000
                    setRequestProperty("Authorization", "Bearer " + token(ctx))
                }
                if (conn.responseCode in 200..299) {
                    val resp = conn.inputStream.bufferedReader().use { it.readText() }
                    val o = JSONObject(resp)
                    IatfStore.substituirDoServidor(ctx, o.optJSONObject("iatf"))
                    val arr = o.optJSONArray("alertas")
                    if (arr != null) {
                        val l = ArrayList<String>()
                        for (i in 0 until arr.length()) l.add(arr.getString(i))
                        alertas = l
                    }
                    usouServidor = true
                }
                conn.disconnect()
            } catch (_: Exception) { }
            if (!usouServidor) alertas = IatfStore.alertas(ctx) // offline: usa o cache local
            uiThread(ctx) { cb(alertas) }
        }.start()
    }
}
