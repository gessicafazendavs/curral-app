package com.fazendavs.curral

import android.content.Context
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Guarda, por lote, as datas do protocolo IATF e calcula os alertas de proximas acoes.
 *
 * Protocolo:
 *   Implante (dia 0) -> Hormonio (implante+7) -> Inseminacao (implante+8)
 *   -> Ultrassom (inseminacao+38) e reimplante das vazias
 *   Parto das prenhas: inseminacao + 280 a 290 dias
 *
 * Por enquanto fica salvo neste aparelho. Quando o Gado passar a receber os lotes,
 * da pra sincronizar entre celulares.
 */
object IatfStore {
    private const val KEY = "iatf_lotes"
    private val ymd = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    private val br = SimpleDateFormat("dd/MM/yyyy", Locale("pt", "BR"))

    data class Lote(
        var implante: String = "",
        var hormonio: String = "",
        var inseminacao: String = "",
        var ultrassom: String = ""
    )

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("curral", Context.MODE_PRIVATE)

    fun carregar(ctx: Context): LinkedHashMap<String, Lote> {
        val map = LinkedHashMap<String, Lote>()
        val txt = prefs(ctx).getString(KEY, "") ?: ""
        if (txt.isBlank()) return map
        try {
            val o = JSONObject(txt)
            val it = o.keys()
            while (it.hasNext()) {
                val k = it.next()
                val j = o.getJSONObject(k)
                map[k] = Lote(
                    j.optString("implante"), j.optString("hormonio"),
                    j.optString("inseminacao"), j.optString("ultrassom")
                )
            }
        } catch (_: Exception) { }
        return map
    }

    private fun salvar(ctx: Context, map: Map<String, Lote>) {
        val o = JSONObject()
        for ((k, v) in map) {
            val j = JSONObject()
            j.put("implante", v.implante); j.put("hormonio", v.hormonio)
            j.put("inseminacao", v.inseminacao); j.put("ultrassom", v.ultrassom)
            o.put(k, j)
        }
        prefs(ctx).edit().putString(KEY, o.toString()).apply()
    }

    /** tipo: iatf_implante | iatf_hormonio | iatf_inseminacao | iatf_ultrassom ; dataYmd = yyyy-MM-dd */
    fun registrar(ctx: Context, lote: String, tipo: String, dataYmd: String) {
        if (lote.isBlank()) return
        val map = carregar(ctx)
        when (tipo) {
            "iatf_implante" -> map[lote] = Lote(implante = dataYmd) // implante comeca um novo ciclo
            else -> {
                val l = map[lote] ?: Lote()
                when (tipo) {
                    "iatf_hormonio" -> l.hormonio = dataYmd
                    "iatf_inseminacao" -> l.inseminacao = dataYmd
                    "iatf_ultrassom" -> l.ultrassom = dataYmd
                }
                map[lote] = l
            }
        }
        salvar(ctx, map)
    }

    /** Substitui o cache local pelo mapa de lotes vindo do servidor (fonte da verdade). */
    fun substituirDoServidor(ctx: Context, iatf: JSONObject?) {
        if (iatf == null) return
        val map = LinkedHashMap<String, Lote>()
        val it = iatf.keys()
        while (it.hasNext()) {
            val k = it.next()
            val j = iatf.getJSONObject(k)
            map[k] = Lote(
                j.optString("implante"), j.optString("hormonio"),
                j.optString("inseminacao"), j.optString("ultrassom")
            )
        }
        salvar(ctx, map)
    }

    private fun maisDias(dataYmd: String, dias: Int): String? {
        return try {
            val c = Calendar.getInstance()
            c.time = ymd.parse(dataYmd)!!
            c.add(Calendar.DAY_OF_MONTH, dias)
            br.format(c.time)
        } catch (_: Exception) { null }
    }

    /** Lista de avisos pra mostrar ao abrir o IATF. */
    fun alertas(ctx: Context): List<String> {
        val out = ArrayList<String>()
        for ((lote, l) in carregar(ctx)) {
            if (l.implante.isNotBlank() && l.hormonio.isBlank())
                maisDias(l.implante, 7)?.let { out.add("LOTE $lote — FAZER HORMÔNIO: $it") }
            if (l.implante.isNotBlank() && l.inseminacao.isBlank())
                maisDias(l.implante, 8)?.let { out.add("LOTE $lote — FAZER INSEMINAÇÃO: $it") }
            if (l.inseminacao.isNotBlank() && l.ultrassom.isBlank())
                maisDias(l.inseminacao, 38)?.let { out.add("LOTE $lote — FAZER ULTRASSOM: $it") }
            if (l.inseminacao.isNotBlank()) {
                val a = maisDias(l.inseminacao, 280); val b = maisDias(l.inseminacao, 290)
                if (a != null && b != null) {
                    val pasto = b.split("/").getOrNull(1) ?: ""
                    out.add("LOTE $lote — PARTO PREVISTO: $a a $b — LEVAR PRO PASTO $pasto")
                }
            }
        }
        return out
    }

    /**
     * Lote do implante que ainda esta esperando esta etapa (hormonio ou inseminacao).
     * Se tiver mais de um, pega o do implante mais antigo (o que vence primeiro).
     * Serve pra puxar automaticamente o mesmo lote do implante.
     */
    fun lotePendente(ctx: Context, tipo: String): String {
        val cands = carregar(ctx).entries.filter { (_, l) ->
            when (tipo) {
                "iatf_hormonio" -> l.implante.isNotBlank() && l.hormonio.isBlank()
                "iatf_inseminacao" -> l.implante.isNotBlank() && l.inseminacao.isBlank()
                else -> false
            }
        }
        return cands.minByOrNull { it.value.implante }?.key ?: ""
    }

    /** Janela de parto (280 a 290 dias apos a inseminacao) do lote. */
    fun janelaParto(ctx: Context, lote: String): Pair<String, String>? {
        val l = carregar(ctx)[lote] ?: return null
        if (l.inseminacao.isBlank()) return null
        val a = maisDias(l.inseminacao, 280); val b = maisDias(l.inseminacao, 290)
        return if (a != null && b != null) a to b else null
    }
}
