package com.fazendavs.curral

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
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

    /**
     * v9.34: nao manda mais direto. Guarda o lote no aparelho e tenta mandar; cb(true) quando o lote esta em seguranca
     * (enviado ou guardado pra ir sozinho depois), cb(false) so se nao conseguiu nem guardar.
     */
    fun enviarManejo(ctx: Context, body: JSONObject, cb: (Boolean) -> Unit) {
        enviarOuGuardar(ctx, body) { r -> cb(r != Envio.ERRO) }
    }

    class Resposta(val ok: Boolean, val erro: String, val codigo: String = "")

    /**
     * Manda um manejo pro servidor AGORA e espera a resposta. Chamar de dentro de uma thread (quem usa e a Fila).
     * esperaMs: quanto tempo espera a resposta (v9.40: o envio com foto e maior e espera mais; os outros continuam com 25 segundos).
     */
    fun postarManejo(ctx: Context, body: JSONObject, esperaMs: Int = 25000): Resposta {
        try { body.put("fazenda", fazenda(ctx)) } catch (_: Exception) {}
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(baseUrl(ctx) + "/manejo").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"; connectTimeout = 10000; readTimeout = esperaMs; doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Authorization", "Bearer " + token(ctx))
            }
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code !in 200..299) {
                Resposta(false, "O SERVIDOR RECUSOU ($code)")
            } else {
                // v9.35: so conta como entregue quando o servidor responde que gravou ({"ok":true}). Qualquer outra
                // resposta (pagina de login de um wi-fi, resposta cortada no meio) deixa o lote guardado pra tentar de novo;
                // o servidor reconhece o numero do lote e nao grava duas vezes.
                val txt = try { conn.inputStream.bufferedReader().use { it.readText() } } catch (_: Exception) { "" }
                val j = try { JSONObject(txt) } catch (_: Exception) { null }
                val gravou = j?.optBoolean("ok", false) ?: false
                // v9.38: na SAIDA o numero do lote e dado pelo servidor e vem na resposta ("codigo")
                if (gravou) Resposta(true, "", j?.optString("codigo", "") ?: "") else Resposta(false, "O SERVIDOR NÃO CONFIRMOU")
            }
        } catch (e: Exception) {
            Resposta(false, "SEM INTERNET")
        } finally {
            try { conn?.disconnect() } catch (_: Exception) {}
        }
    }

    enum class Envio { ENVIADO, GUARDADO, ERRO }

    /**
     * Guarda o lote no aparelho e tenta mandar na hora.
     * aoGuardar roda assim que o lote esta guardado (a tela ja pode limpar a lista: nao depende mais da internet).
     * cb, na thread da tela: ENVIADO = o servidor confirmou; GUARDADO = ficou no aparelho e vai sozinho quando tiver
     * internet; ERRO = nao conseguiu nem guardar (a lista continua na tela).
     */
    fun enviarOuGuardar(ctx: Context, body: JSONObject, aoGuardar: (() -> Unit)? = null, cb: (Envio) -> Unit) {
        try { body.put("fazenda", fazenda(ctx)) } catch (_: Exception) {}
        val app = ctx.applicationContext
        val h = Handler(Looper.getMainLooper())
        val id = Fila.guardar(app, body)
        if (id.isBlank()) { h.post { cb(Envio.ERRO) }; return }
        try { aoGuardar?.invoke() } catch (_: Exception) {}
        Fila.iniciar(app)
        val respondeu = java.util.concurrent.atomic.AtomicBoolean(false)
        // Nao segura a tela: se em 8 segundos o servidor nao confirmou, o lote ja esta guardado e continua tentando sozinho
        h.postDelayed({
            if (respondeu.compareAndSet(false, true)) {
                val foi = try { !Fila.tem(app, id) } catch (_: Exception) { false }
                cb(if (foi) Envio.ENVIADO else Envio.GUARDADO)
            }
        }, 8000)
        Thread {
            try { Fila.enviarPendentesAgora(app, true) } catch (_: Exception) {}
            val foi = try { !Fila.tem(app, id) } catch (_: Exception) { false }
            h.post { if (respondeu.compareAndSet(false, true)) cb(if (foi) Envio.ENVIADO else Envio.GUARDADO) }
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
                    Fila.aplicarNoIatf(ctx)   // o que ainda esta guardado pra enviar continua valendo no aparelho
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
