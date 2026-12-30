package com.fazendavs.curral

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * NASCIMENTO COM FOTO (v9.40). No pasto o vaqueiro nao leva o bastao: no lugar do chip lido vai a FOTO do chip
 * (o numero escrito no brinco). No computador a pessoa confere a foto, digita o numero e da a entrada.
 *
 * As fotos (ja diminuidas) ficam em arquivos no aparelho. Na fila de envio vai so o NOME dos arquivos; a foto
 * entra no pedido na hora de mandar. Depois que o servidor confirma, os arquivos sao apagados e o bezerro fica
 * anotado aqui como ENVIADO, pra tela mostrar o que ja foi e o que esta esperando sinal.
 */
object FotoNasc {
    const val TIPO = "nascimento_foto"
    private const val PREFS = "nasc_foto"
    private const val KEY = "historico"
    private const val MAX_HIST = 300
    private const val MAX_FOTO = 1500000L

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Pasta das fotos esperando envio. */
    fun pasta(ctx: Context): File {
        val d = File(ctx.applicationContext.filesDir, "nascfoto")
        if (!d.exists()) d.mkdirs()
        return d
    }

    fun arquivo(ctx: Context, nome: String): File = File(pasta(ctx), nome)

    /** O pedido que vai pro servidor: uma copia do guardado na fila, com as fotos no lugar dos nomes dos arquivos. */
    fun corpoComFotos(ctx: Context, corpo: JSONObject): JSONObject {
        val c = try { JSONObject(corpo.toString()) } catch (_: Throwable) { return corpo }
        val arr = c.optJSONArray("animais") ?: return c
        for (i in 0 until arr.length()) {
            val a = arr.optJSONObject(i) ?: continue
            for ((campoArquivo, campoFoto) in listOf("fotoChipArquivo" to "fotoChip", "fotoMaeArquivo" to "fotoMae")) {
                val nome = a.optString(campoArquivo)
                if (nome.isNotBlank()) {
                    try {
                        val f = arquivo(ctx, nome)
                        if (f.isFile && f.length() in 1..MAX_FOTO) a.put(campoFoto, Base64.encodeToString(f.readBytes(), Base64.NO_WRAP))
                    } catch (_: Throwable) { }
                }
                a.remove(campoArquivo)
            }
        }
        return c
    }

    private fun ler(ctx: Context): JSONArray =
        try { JSONArray(prefs(ctx).getString(KEY, "[]") ?: "[]") } catch (_: Throwable) { JSONArray() }

    /** Anota o bezerro que acabou de ser guardado pra enviar (id = numero do envio na fila). */
    @Synchronized
    fun anotar(ctx: Context, id: String, corpo: JSONObject) {
        try {
            val a = corpo.optJSONArray("animais")?.optJSONObject(0) ?: JSONObject()
            val arr = ler(ctx)
            arr.put(JSONObject().put("id", id).put("data", corpo.optString("data")).put("codigo", corpo.optString("codigo"))
                .put("peso", a.optDouble("peso", 0.0)).put("sexo", a.optString("sexo"))
                .put("criado", System.currentTimeMillis()).put("enviado", 0L))
            // guarda os ultimos; o que ainda esta esperando sinal nunca sai da lista
            var sobra = arr.length() - MAX_HIST
            val novo = JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (sobra > 0 && o.optLong("enviado", 0L) > 0L) { sobra--; continue }
                novo.put(o)
            }
            prefs(ctx).edit().putString(KEY, novo.toString()).commit()
        } catch (_: Throwable) { }
    }

    /** O servidor confirmou: marca como ENVIADO e apaga as fotos do aparelho (ja estao guardadas no Curral). */
    @Synchronized
    fun aoEnviar(ctx: Context, id: String, corpo: JSONObject) {
        try {
            val arr = ler(ctx)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (o.optString("id") == id) o.put("enviado", System.currentTimeMillis())
            }
            prefs(ctx).edit().putString(KEY, arr.toString()).commit()
        } catch (_: Throwable) { }
        try {
            val animais = corpo.optJSONArray("animais") ?: return
            for (i in 0 until animais.length()) {
                val a = animais.optJSONObject(i) ?: continue
                for (campo in listOf("fotoChipArquivo", "fotoMaeArquivo")) {
                    val nome = a.optString(campo)
                    if (nome.isNotBlank()) try { arquivo(ctx, nome).delete() } catch (_: Throwable) { }
                }
            }
        } catch (_: Throwable) { }
    }

    /** Os bezerros anotados, do mais novo pro mais antigo. */
    @Synchronized
    fun lista(ctx: Context): List<JSONObject> {
        val arr = ler(ctx)
        val out = ArrayList<JSONObject>()
        for (i in arr.length() - 1 downTo 0) arr.optJSONObject(i)?.let { out.add(it) }
        return out
    }

    fun esperando(ctx: Context): Int = lista(ctx).count { it.optLong("enviado", 0L) <= 0L }
    fun enviados(ctx: Context): Int = lista(ctx).count { it.optLong("enviado", 0L) > 0L }
}
