package com.fazendavs.curral

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/** Conexao automatica do bastao: lembra o ultimo usado, ou acha o AT05/RFID, ou o unico pareado. */
@SuppressLint("MissingPermission")
object Bt {
    fun autoConectar(
        ctx: Context,
        ad: BluetoothAdapter?,
        prefs: SharedPreferences,
        onLinha: (String) -> Unit,
        onStatus: (Boolean, String) -> Unit,
        addrKey: String = "bastaoAddr",
        nomesMatch: List<String> = listOf("AT05", "RFID"),
        fallbackUnico: Boolean = true,
        excluirAddr: String = "",
        // Por padrao (bastao) nunca conecta na balanca EASY/Açores. A balanca passa a sua propria lista.
        evitarNomes: List<String> = listOf("EASY", "AÇORES", "ACORES"),
        onRaw: ((String) -> Unit)? = null
    ): BtSpp? {
        if (ad == null || !ad.isEnabled) return null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.BLUETOOTH_CONNECT)
            != PackageManager.PERMISSION_GRANTED
        ) return null
        var pareados = try { ad.bondedDevices.toList() } catch (e: Exception) { return null }
        // Nao deixa o bastao e a balanca pegarem o mesmo aparelho
        if (excluirAddr.isNotBlank()) pareados = pareados.filter { it.address != excluirAddr }
        // Nunca pega um aparelho que e claramente do outro (bastao nao pega a balanca, e vice-versa)
        if (evitarNomes.isNotEmpty())
            pareados = pareados.filter { d -> evitarNomes.none { (d.name ?: "").contains(it, true) } }
        if (pareados.isEmpty()) return null

        val salvo = prefs.getString(addrKey, "") ?: ""
        val alvo = pareados.firstOrNull { it.address == salvo }
            ?: nomesMatch.firstNotNullOfOrNull { nm -> pareados.firstOrNull { (it.name ?: "").contains(nm, true) } }
            ?: if (fallbackUnico && pareados.size == 1) pareados[0] else null
        if (alvo == null) return null

        // Conserta o endereco salvo se estava apontando pro aparelho errado
        if (alvo.address != salvo) prefs.edit().putString(addrKey, alvo.address).apply()

        val spp = BtSpp(ad, onLinha, onStatus, onRaw)
        spp.connect(alvo)
        return spp
    }
}
