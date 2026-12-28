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

    /** Marca chips como cadastrados JA no aparelho (ex: logo apos uma entrada), sem esperar o servidor. */
    fun adicionarLocal(ctx: Context, chips: Collection<String>) {
        if (chips.isEmpty()) return
        val prefs = ctx.getSharedPreferences("curral", Context.MODE_PRIVATE)
        val set = (prefs.getString("chipsCache", "") ?: "")
            .split(",").filter { it.isNotBlank() }.toHashSet()
        // v9.36: quem entrou de novo deixa de constar como "ja deu saida"
        val saiu = (prefs.getString("chipsSaidaCache", "") ?: "").split(",").filter { it.isNotBlank() }.toHashSet()
        for (c in chips) {
            val d = c.filter { it.isDigit() }
            if (d.isNotBlank()) { set.add(d); saiu.remove(d) }
        }
        prefs.edit().putString("chipsCache", set.joinToString(",")).putString("chipsSaidaCache", saiu.joinToString(",")).apply()
    }

    /** Remove chips do cache local (ex: logo apos uma saida). */
    fun removerLocal(ctx: Context, chips: Collection<String>) {
        if (chips.isEmpty()) return
        val prefs = ctx.getSharedPreferences("curral", Context.MODE_PRIVATE)
        val set = (prefs.getString("chipsCache", "") ?: "")
            .split(",").filter { it.isNotBlank() }.toHashSet()
        // v9.36: guarda tambem que esses chips deram saida, pro aviso dizer JA DEU SAIDA em vez de NAO REGISTRADO
        val saiu = (prefs.getString("chipsSaidaCache", "") ?: "").split(",").filter { it.isNotBlank() }.toHashSet()
        for (c in chips) { val d = c.filter { it.isDigit() }; if (d.isNotBlank()) { set.remove(d); saiu.add(d) } }
        prefs.edit().putString("chipsCache", set.joinToString(",")).putString("chipsSaidaCache", saiu.joinToString(",")).apply()
    }

    /** O chip ja deu saida, pelo que o aparelho sabe (lista do servidor e os lotes de saida mandados deste aparelho). */
    fun deuSaida(ctx: Context, chip: String): Boolean {
        val d = chip.filter { it.isDigit() }
        if (d.isBlank()) return false
        val prefs = ctx.getSharedPreferences("curral", Context.MODE_PRIVATE)
        return ("," + (prefs.getString("chipsSaidaCache", "") ?: "") + ",").contains(",$d,")
    }

    /** Conjunto de chips ATIVOS (cadastrados e ainda no rebanho) conhecidos no aparelho. */
    fun ativos(ctx: Context): Set<String> {
        val prefs = ctx.getSharedPreferences("curral", Context.MODE_PRIVATE)
        return (prefs.getString("chipsCache", "") ?: "")
            .split(",").filter { it.isNotBlank() }.toHashSet()
    }

    /** Se o aparelho já baixou alguma lista de ativos (pra não bloquear quando está vazia/offline). */
    fun temLista(ctx: Context): Boolean = ativos(ctx).isNotEmpty()

    fun estaAtivo(ctx: Context, chip: String): Boolean {
        val d = chip.filter { it.isDigit() }
        return d.isNotBlank() && ativos(ctx).contains(d)
    }

    fun atualizar(ctx: Context, aoTerminar: ((Set<String>) -> Unit)? = null) {
        val prefs = ctx.getSharedPreferences("curral", Context.MODE_PRIVATE)
        val gadoUrl = (prefs.getString("chipsUrl", "") ?: "").ifBlank { PADRAO }
        Thread {
            val novos = HashSet<String>()
            // Lotes guardados no aparelho AGORA, antes de perguntar pro servidor: se um deles for entregue enquanto
            // esta lista e baixada, a resposta do servidor ainda nao conta com ele (v9.35)
            val guardadosAntes = try { Fila.pendentes(ctx) } catch (_: Exception) { emptyList() }
            // 1) Chips do sistema Gado (fazenda-vs) — sem token
            if (gadoUrl.isNotBlank()) {
                try {
                    val conn = (URL(gadoUrl).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 10000; readTimeout = 10000
                    }
                    if (conn.responseCode in 200..299) {
                        val resp = conn.inputStream.bufferedReader().use { it.readText() }
                        val arr = JSONArray(resp)
                        for (i in 0 until arr.length()) {
                            val c = arr.get(i)
                            val chip = if (c is JSONObject) c.optString("chip") else c.toString()
                            if (chip.isNotBlank()) novos.add(chip)
                        }
                    }
                    conn.disconnect()
                } catch (_: Exception) { }
            }
            // 2) Chips cadastrados pelo app (curral-sync)
            try { novos.addAll(Sync.chipsDoServidorSync(ctx)) } catch (_: Exception) { }

            // Junta com o que ja estava no cache (NAO sobrescreve), pra nao perder
            // uma entrada feita agora que ainda nao propagou pro servidor.
            val existentes = (prefs.getString("chipsCache", "") ?: "")
                .split(",").filter { it.isNotBlank() }
            novos.addAll(existentes)

            // Tira os que ja deram SAIDA (nao contam mais no rebanho)
            try {
                val saiuNoServidor = Sync.chipsSaidaSync(ctx)
                novos.removeAll(saiuNoServidor)
                // v9.36: guarda a lista de quem ja deu saida (so quando o servidor respondeu), junto com as saidas daqui
                if (saiuNoServidor.isNotEmpty()) {
                    val saiu = HashSet(saiuNoServidor)
                    Fila.aplicarSaidasGuardadas(ctx, saiu)
                    prefs.edit().putString("chipsSaidaCache", saiu.joinToString(",")).apply()
                }
            } catch (_: Exception) { }

            // Lotes ainda guardados no aparelho (sem internet): a saida deles ja tira o chip, a entrada ja poe
            Fila.aplicarNosChips(ctx, novos, guardadosAntes)
            Fila.aplicarNosChips(ctx, novos)

            if (novos.isNotEmpty()) {
                prefs.edit().putString("chipsCache", novos.joinToString(",")).apply()
                aoTerminar?.invoke(novos)
            }
        }.start()
    }
}
