package com.fazendavs.curral

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import java.util.UUID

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

    private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    private val leitorNomes = listOf("AT05", "RFID", "ASR", "AGRIDENT", "ALLFLEX")
    private val nomesBalanca = listOf("EASY", "AÇORES", "ACORES", "HD EASY")

    /** Abre (conecta) um socket SPP. Retorna o socket se o aparelho estiver ligado, senao null. */
    private fun abrir(device: BluetoothDevice): BluetoothSocket? {
        return try {
            val s = device.createRfcommSocketToServiceRecord(SPP_UUID)
            s.connect(); s
        } catch (e: Exception) {
            try {
                val m = device.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
                val s = m.invoke(device, 1) as BluetoothSocket
                s.connect(); s
            } catch (e2: Exception) { null }
        }
    }

    /**
     * Leitor de chip automatico: ve quais leitores pareados estao LIGADOS (bastao e/ou placa).
     * - Nenhum ligado: avisa.
     * - So um ligado: conecta nele sozinho.
     * - Dois (ou mais) ligados: chama pedirEscolha pra o usuario escolher qual usar.
     * Nunca mexe na balanca (fica de fora pelo endereco salvo e pelo nome EASY/Açores).
     */
    fun autoConectarBastao(
        ctx: Context,
        ad: BluetoothAdapter?,
        prefs: SharedPreferences,
        onLinha: (String) -> Unit,
        onStatus: (Boolean, String) -> Unit,
        onRaw: ((String) -> Unit)? = null,
        pedirEscolha: (List<BluetoothDevice>, (BluetoothDevice) -> Unit) -> Unit
    ): BtSpp? {
        if (ad == null || !ad.isEnabled || !temPermissao(ctx)) return null
        val balAddr = prefs.getString("balancaAddr", "") ?: ""
        var pareados = try { ad.bondedDevices.toList() } catch (e: Exception) { return null }
        pareados = pareados.filter { d ->
            d.address != balAddr && nomesBalanca.none { (d.name ?: "").contains(it, true) }
        }
        if (pareados.isEmpty()) return null
        val salvo = prefs.getString("bastaoAddr", "") ?: ""
        // Ordem de preferencia: endereco salvo -> aparelhos com nome de leitor -> o resto.
        val ordenados = pareados.sortedWith(
            compareBy(
                { if (it.address == salvo) 0 else 1 },
                { if (leitorNomes.any { n -> (it.name ?: "").contains(n, true) }) 0 else 1 }
            )
        )
        val spp = BtSpp(ad, onLinha, onStatus, onRaw)
        val main = Handler(Looper.getMainLooper())
        Thread {
            try { ad.cancelDiscovery() } catch (_: Exception) {}
            val socks = LinkedHashMap<String, BluetoothSocket>()
            val lock = Any()
            val threads = ordenados.map { d ->
                Thread {
                    val s = abrir(d)
                    if (s != null) synchronized(lock) { socks[d.address] = s }
                }
            }
            threads.forEach { it.start() }
            threads.forEach { it.join(6000) }
            val ligados = synchronized(lock) { ordenados.filter { socks.containsKey(it.address) } }
            main.post {
                when {
                    ligados.isEmpty() -> onStatus(false, "Nenhum leitor ligado")
                    ligados.size == 1 -> {
                        val d = ligados[0]
                        val s = synchronized(lock) { socks[d.address]!! }
                        prefs.edit().putString("bastaoAddr", d.address).apply()
                        spp.usarSocket(s, d.name ?: d.address)
                    }
                    else -> {
                        synchronized(lock) { socks.values.forEach { try { it.close() } catch (_: Exception) {} } }
                        pedirEscolha(ligados) { escolhido ->
                            prefs.edit().putString("bastaoAddr", escolhido.address).apply()
                            spp.connect(escolhido)
                        }
                    }
                }
            }
        }.start()
        return spp
    }

    /** Bastao: sempre Classico SPP (AT05/RFID). */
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
