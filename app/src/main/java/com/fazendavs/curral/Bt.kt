package com.fazendavs.curral

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/** Conexao do bastao (Classico SPP) e da balanca (BLE ou Classico, decidido pelo tipo do aparelho). */
@SuppressLint("MissingPermission")
object Bt {

    private fun temPermissao(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.BLUETOOTH_CONNECT)
            != PackageManager.PERMISSION_GRANTED
        ) return false
        return true
    }

    /** Acha o aparelho alvo entre os pareados (endereco salvo, ou nome, ou unico). */
    private fun acharAlvo(
        ad: BluetoothAdapter,
        prefs: SharedPreferences,
        addrKey: String,
        nomesMatch: List<String>,
        fallbackUnico: Boolean,
        excluirAddr: String,
        evitarNomes: List<String>
    ): BluetoothDevice? {
        var pareados = try { ad.bondedDevices.toList() } catch (e: Exception) { return null }
        if (excluirAddr.isNotBlank()) pareados = pareados.filter { it.address != excluirAddr }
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
        return alvo
    }

    /** Bastao: sempre Classico SPP (AT05/RFID ou placa Allflex-Agrident ASR650). */
    fun autoConectar(
        ctx: Context,
        ad: BluetoothAdapter?,
        prefs: SharedPreferences,
        onLinha: (String) -> Unit,
        onStatus: (Boolean, String) -> Unit,
        addrKey: String = "bastaoAddr",
        nomesMatch: List<String> = listOf("AT05", "RFID", "ASR650", "AGRIDENT"),
        fallbackUnico: Boolean = true,
        excluirAddr: String = "",
        // Por padrao (bastao) nunca conecta na balanca EASY/Açores.
        evitarNomes: List<String> = listOf("EASY", "AÇORES", "ACORES"),
        onRaw: ((String) -> Unit)? = null
    ): BtSpp? {
        if (ad == null || !ad.isEnabled || !temPermissao(ctx)) return null
        val alvo = acharAlvo(ad, prefs, addrKey, nomesMatch, fallbackUnico, excluirAddr, evitarNomes)
            ?: return null
        val spp = BtSpp(ad, onLinha, onStatus, onRaw)
        spp.connect(alvo)
        return spp
    }

    /** Conecta UM aparelho da balanca, escolhendo BLE ou Classico pelo tipo. */
    fun conectarBalanca(
        ctx: Context,
        ad: BluetoothAdapter,
        device: BluetoothDevice,
        onLinha: (String) -> Unit,
        onStatus: (Boolean, String) -> Unit,
        onRaw: ((String) -> Unit)? = null
    ): BtLink {
        // So usa BLE se o aparelho for mesmo BLE puro. A EASY conecta no Classico (verde);
        // o BLE forçado deu vermelho, entao ela e Classico/Dual -> fica no Classico.
        val tipo = try { device.type } catch (e: Exception) { BluetoothDevice.DEVICE_TYPE_UNKNOWN }
        val usarBle = tipo == BluetoothDevice.DEVICE_TYPE_LE
        return if (usarBle) {
            BleSpp(ctx, onLinha, onStatus, onRaw).also { it.connect(device) }
        } else {
            BtSpp(ad, onLinha, onStatus, onRaw).also { it.connect(device) }
        }
    }

    /** Balanca: acha o aparelho (EASY/Açores) e conecta por BLE ou Classico. */
    fun autoConectarBalanca(
        ctx: Context,
        ad: BluetoothAdapter?,
        prefs: SharedPreferences,
        onLinha: (String) -> Unit,
        onStatus: (Boolean, String) -> Unit,
        onRaw: ((String) -> Unit)? = null
    ): BtLink? {
        if (ad == null || !ad.isEnabled || !temPermissao(ctx)) return null
        val alvo = acharAlvo(
            ad, prefs,
            addrKey = "balancaAddr",
            nomesMatch = listOf("EASY", "AÇORES", "ACORES", "HD EASY"),
            fallbackUnico = false,
            excluirAddr = "",
            evitarNomes = listOf("AT05", "RFID", "ASR650", "AGRIDENT")
        ) ?: return null
        return conectarBalanca(ctx, ad, alvo, onLinha, onStatus, onRaw)
    }
}
