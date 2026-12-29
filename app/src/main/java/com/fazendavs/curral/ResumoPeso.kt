package com.fazendavs.curral

/** Contas do resumo do lote que nao dependem da tela (v9.39). */
object ResumoPeso {
    /**
     * MAIOR PESO e MENOR PESO do lote, em kg: o animal mais pesado e o mais leve entre os que ja estao na lista.
     * Os pesos vem como estao na lista (texto, com virgula ou ponto). So conta peso maior que zero: linha sem peso
     * (ou com peso zero) fica de fora, igual no PESO TOTAL e no MEDIO. Sem nenhum peso: 0 e 0.
     */
    fun maiorMenor(pesos: List<String>): Pair<Double, Double> {
        var maior = 0.0
        var menor = 0.0
        var n = 0
        for (texto in pesos) {
            val p = texto.replace(",", ".").toDoubleOrNull() ?: continue
            if (p.isNaN() || p.isInfinite() || p <= 0) continue
            if (n == 0 || p > maior) maior = p
            if (n == 0 || p < menor) menor = p
            n++
        }
        return Pair(maior, menor)
    }
}
