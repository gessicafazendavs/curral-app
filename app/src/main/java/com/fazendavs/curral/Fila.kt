package com.fazendavs.curral

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Fila de envio (v9.34). Tudo que o aplicativo manda pro servidor (lotes de entrada, saida, pesagem de rotina,
 * contagens, nascimento e IATF) e primeiro GUARDADO no aparelho e so sai da fila quando o servidor confirma.
 * Sem internet o lote fica guardado e vai sozinho quando a internet voltar, com o aplicativo aberto ou fechado.
 * Cada lote leva um numero proprio (envioId): se for mandado duas vezes, o servidor grava uma vez so.
 * Nada sai da fila sem a confirmacao do servidor.
 */
object Fila {
    private const val PREFS = "fila_envio"
    private const val KEY = "itens"
    private const val JOB_ID = 7301
    private val main = Handler(Looper.getMainLooper())
    private val travaEnvio = Any()
    @Volatile private var iniciado = false
    /** Motivo da ultima falha de envio (pra mostrar na tela). Vazio quando o ultimo envio deu certo. */
    @Volatile var ultimoErro = ""
    private val ouvintes = CopyOnWriteArrayList<() -> Unit>()
    // v9.38: numero do lote que o SERVIDOR deu a cada envio entregue (na SAIDA o numero do lote e do servidor, o mesmo
    // que aparece na aba SAIDA do computador). So os ultimos, na memoria: a tela mostra depois do ENVIADO E SALVO.
    private val codigos: MutableMap<String, String> = java.util.Collections.synchronizedMap(object : LinkedHashMap<String, String>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > 30
    })
    /** Numero do lote que o servidor deu a este envio ("" se ainda nao foi entregue ou se o servidor nao numerou). */
    fun codigoDoServidor(id: String): String = if (id.isBlank()) "" else (codigos[id] ?: "")

    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun ler(ctx: Context): JSONArray {
        val txt = prefs(ctx).getString(KEY, "[]") ?: "[]"
        return try {
            JSONArray(txt)
        } catch (_: Exception) {
            // Nunca joga fora o que nao conseguiu ler: guarda uma copia do texto antes de recomecar a fila
            try { prefs(ctx).edit().putString("itens_ilegivel_" + System.currentTimeMillis(), txt).commit() } catch (_: Exception) { }
            JSONArray()
        }
    }

    private fun gravar(ctx: Context, arr: JSONArray): Boolean =
        prefs(ctx).edit().putString(KEY, arr.toString()).commit()

    /** Guarda o lote no aparelho. Devolve o numero do envio, ou "" se nao conseguiu guardar. */
    @Synchronized
    fun guardar(ctx: Context, corpo: JSONObject): String {
        return try {
            val id = UUID.randomUUID().toString()
            corpo.put("envioId", id)
            val antes = prefs(ctx).getString(KEY, "[]") ?: "[]"
            val arr = ler(ctx)
            arr.put(JSONObject().put("id", id).put("criado", System.currentTimeMillis()).put("corpo", corpo))
            if (gravar(ctx, arr)) {
                avisar(); id
            } else {
                // v9.35: nao conseguiu gravar no aparelho (sem espaco, por exemplo). Desfaz, pra esse lote nao ficar
                // "meio guardado" e ir em dobro quando a pessoa mandar de novo: a lista dele continua na tela.
                try { prefs(ctx).edit().putString(KEY, antes).apply() } catch (_: Exception) { }
                ""
            }
        } catch (_: Exception) {
            ""
        }
    }

    @Synchronized
    fun pendentes(ctx: Context): List<JSONObject> {
        val arr = ler(ctx)
        val out = ArrayList<JSONObject>()
        for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { out.add(it) }
        return out
    }

    fun quantos(ctx: Context): Int = pendentes(ctx).size

    fun tem(ctx: Context, id: String): Boolean = pendentes(ctx).any { it.optString("id") == id }

    @Synchronized
    private fun remover(ctx: Context, id: String) {
        val arr = ler(ctx)
        val novo = JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("id") != id) novo.put(o)
        }
        gravar(ctx, novo)
    }

    // ---------- envio ----------
    /** Manda o que esta guardado, em ordem, sem travar a tela. aoTerminar(quantos ficaram) na thread da tela. */
    fun enviarPendentes(ctx: Context, aoTerminar: ((Int) -> Unit)? = null) {
        val app = ctx.applicationContext
        Thread {
            val faltam = try { enviarPendentesAgora(app, true) } catch (_: Exception) { quantos(app) }
            if (aoTerminar != null) main.post { aoTerminar(faltam) }
        }.start()
    }

    /**
     * Manda agora (chamar de dentro de uma thread). Uma remessa por vez, na ordem em que os lotes foram guardados;
     * para no primeiro que nao for, pra manter a ordem. Devolve quantos ainda ficaram guardados.
     */
    fun enviarPendentesAgora(app: Context, reagendar: Boolean): Int {
        synchronized(travaEnvio) {
            var mudou = false
            // v9.40: o NASCIMENTO COM FOTO e um envio grande (leva as fotos). Se ele nao for (sinal fraco), NAO segura os outros
            // lotes: os envios com foto ficam pra proxima tentativa e os outros lotes seguem, em ordem, como sempre.
            var fotoFalhou = false
            while (true) {
                val item = pendentes(app).firstOrNull { !(fotoFalhou && it.optJSONObject("corpo")?.optString("tipo") == FotoNasc.TIPO) } ?: break
                val corpo = item.optJSONObject("corpo")
                if (corpo == null) { remover(app, item.optString("id")); mudou = true; continue }   // item vazio: nada a mandar
                val comFoto = corpo.optString("tipo") == FotoNasc.TIPO
                val r = if (comFoto) Sync.postarManejo(app, FotoNasc.corpoComFotos(app, corpo), 90000) else Sync.postarManejo(app, corpo)
                if (r.ok) {
                    if (r.codigo.isNotBlank()) codigos[item.optString("id")] = r.codigo
                    if (comFoto) FotoNasc.aoEnviar(app, item.optString("id"), corpo)
                    remover(app, item.optString("id"))
                    ultimoErro = ""
                    mudou = true
                } else {
                    ultimoErro = r.erro
                    if (comFoto) { fotoFalhou = true; continue }
                    break
                }
            }
            val faltam = quantos(app)
            if (mudou) avisar()
            if (faltam > 0 && reagendar) agendar(app)
            return faltam
        }
    }

    // ---------- avisos pras telas ----------
    fun ouvir(f: () -> Unit) { if (!ouvintes.contains(f)) ouvintes.add(f) }
    fun parar(f: () -> Unit) { ouvintes.remove(f) }
    private fun avisar() { main.post { for (f in ouvintes) { try { f() } catch (_: Exception) { } } } }

    // ---------- quando tentar ----------
    /** Liga as tentativas automaticas: quando a internet volta, a cada 30 segundos com o aplicativo aberto, e em segundo plano. */
    fun iniciar(ctx: Context) {
        if (iniciado) return
        iniciado = true
        val app = ctx.applicationContext
        try {
            val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    try { if (quantos(app) > 0) enviarPendentes(app) } catch (_: Exception) { }
                }
            })
        } catch (_: Exception) { }
        val repetir = object : Runnable {
            override fun run() {
                try { if (quantos(app) > 0) enviarPendentes(app) } catch (_: Exception) { }
                main.postDelayed(this, 30000)
            }
        }
        main.postDelayed(repetir, 30000)
        try { if (quantos(app) > 0) { enviarPendentes(app); agendar(app) } } catch (_: Exception) { }
    }

    /** Pede pro Android acordar o aplicativo quando tiver internet (mesmo fechado) pra mandar o que esta guardado. */
    fun agendar(app: Context) {
        try {
            val js = app.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
            fun info(persistir: Boolean): JobInfo {
                val bld = JobInfo.Builder(JOB_ID, ComponentName(app, EnvioJob::class.java))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setBackoffCriteria(30000, JobInfo.BACKOFF_POLICY_LINEAR)
                if (persistir) bld.setPersisted(true)
                return bld.build()
            }
            try { js.schedule(info(true)) } catch (_: Exception) { js.schedule(info(false)) }
        } catch (_: Exception) { }
    }

    // ---------- o que esta guardado ainda vale no aparelho ----------
    /** Lotes ainda guardados: a SAIDA tira os chips dela dos ativos; ENTRADA e NASCIMENTO poem os delas. */
    fun aplicarNosChips(ctx: Context, set: MutableSet<String>, itens: List<JSONObject>? = null) {
        try {
            for (item in (itens ?: pendentes(ctx))) {
                val c = item.optJSONObject("corpo") ?: continue
                val tipo = c.optString("tipo")
                if (tipo != "saida" && tipo != "entrada" && tipo != "nascimento") continue
                val arr = c.optJSONArray("animais") ?: continue
                for (i in 0 until arr.length()) {
                    val chip = (arr.optJSONObject(i)?.optString("chip") ?: "").filter { it.isDigit() }
                    if (chip.length < 8) continue
                    if (tipo == "saida") set.remove(chip) else set.add(chip)
                }
            }
        } catch (_: Exception) { }
    }

    /** Poe na lista os chips dos lotes de SAIDA ainda guardados no aparelho (o servidor ainda nao sabe deles). */
    fun aplicarSaidasGuardadas(ctx: Context, set: MutableSet<String>) {
        try {
            for (item in pendentes(ctx)) {
                val c = item.optJSONObject("corpo") ?: continue
                if (c.optString("tipo") != "saida") continue
                val arr = c.optJSONArray("animais") ?: continue
                for (i in 0 until arr.length()) {
                    val chip = (arr.optJSONObject(i)?.optString("chip") ?: "").filter { it.isDigit() }
                    if (chip.length >= 8) set.add(chip)
                }
            }
        } catch (_: Exception) { }
    }

    /** Lancamentos de IATF ainda guardados continuam valendo no aparelho depois de puxar o estado do servidor. */
    fun aplicarNoIatf(ctx: Context) {
        try {
            for (item in pendentes(ctx)) {
                val c = item.optJSONObject("corpo") ?: continue
                val tipo = c.optString("tipo")
                if (!tipo.startsWith("iatf_")) continue
                IatfStore.registrar(ctx, c.optString("lote"), tipo, c.optString("data"))
            }
        } catch (_: Exception) { }
    }

    /** Uma linha por lote guardado, pra mostrar na tela. */
    fun resumo(ctx: Context): List<String> {
        val nomes = mapOf(
            "entrada" to "ENTRADA", "saida" to "SAÍDA", "pesagem" to "PESAGEM DE ROTINA", "contagem" to "CONTAGEM GERAL (INDEA)",
            "contagemsimples" to "CONTAGEM SIMPLES", "nascimento" to "NASCIMENTO", FotoNasc.TIPO to "NASCIMENTO COM FOTO", "iatf_implante" to "IATF IMPLANTE",
            "iatf_hormonio" to "IATF HORMÔNIO", "iatf_inseminacao" to "IATF INSEMINAÇÃO", "iatf_ultrassom" to "IATF ULTRASSOM"
        )
        return pendentes(ctx).map { item ->
            val c = item.optJSONObject("corpo") ?: JSONObject()
            val tipo = c.optString("tipo")
            val n = c.optJSONArray("animais")?.length() ?: 0
            val d = c.optString("data").split("-").reversed().joinToString("/")
            val cod = c.optString("codigo").ifBlank { c.optString("lote") }
            (nomes[tipo] ?: tipo.uppercase()) + (if (cod.isNotBlank()) " $cod" else "") + " • $d • " + (if (n == 1) "1 ANIMAL" else "$n ANIMAIS")
        }
    }
}

/** O Android chama este servico quando tem internet (mesmo com o aplicativo fechado) pra mandar os lotes guardados. */
class EnvioJob : JobService() {
    override fun onStartJob(params: JobParameters?): Boolean {
        val app = applicationContext
        Thread {
            val faltam = try { Fila.enviarPendentesAgora(app, false) } catch (_: Exception) { 1 }
            try { jobFinished(params, faltam > 0) } catch (_: Exception) { }
        }.start()
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean = true
}
