package com.fazendavs.curral

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.os.Handler
import android.os.Looper
import java.io.InputStream
import java.util.UUID

/**
 * Conexao Bluetooth Classic (SPP / RFCOMM) com o bastao leitor de chip.
 * Le linhas de texto e entrega cada linha completa no callback onLine (na UI thread).
 */
@SuppressLint("MissingPermission")
class BtSpp(
    private val adapter: BluetoothAdapter,
    private val onLine: (String) -> Unit,
    private val onStatus: (Boolean, String) -> Unit,
    private val onRaw: ((String) -> Unit)? = null
) : BtLink {
    private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    private val main = Handler(Looper.getMainLooper())

    @Volatile private var running = false
    private var socket: BluetoothSocket? = null
    private var thread: Thread? = null

    // Buffer de leitura (compartilhado entre a thread de leitura e o watchdog de flush)
    private val lock = Any()
    private val sb = StringBuilder()
    @Volatile private var lastByteMs = 0L
    private var flusher: Runnable? = null

    fun connect(device: BluetoothDevice) = connect(listOf(device))

    /** Tenta conectar em cada aparelho da lista, em ordem, e usa o PRIMEIRO que ligar. */
    fun connect(devices: List<BluetoothDevice>) {
        stop()
        if (devices.isEmpty()) { post(false, "Nenhum leitor pareado"); return }
        running = true
        thread = Thread {
            try {
                adapter.cancelDiscovery()
                for (device in devices) {
                    if (!running) return@Thread
                    val sock = tentarConectar(device)
                    if (sock != null) {
                        socket = sock
                        post(true, "Conectado: ${device.name ?: device.address}")
                        readLoop(sock.inputStream)
                        return@Thread
                    }
                }
                if (running) post(false, "Nenhum leitor ligado")
            } catch (e: Exception) {
                if (running) post(false, "Erro: ${e.message}")
            }
        }
        thread?.start()
    }

    /** Usa um socket que ja foi aberto/conectado por fora (ex.: deteccao de qual leitor esta ligado). */
    fun usarSocket(sock: BluetoothSocket, nome: String) {
        stop()
        running = true
        socket = sock
        thread = Thread {
            post(true, "Conectado: $nome")
            readLoop(sock.inputStream)
        }
        thread?.start()
    }

    private fun tentarConectar(device: BluetoothDevice): BluetoothSocket? {
        return try {
            val s = device.createRfcommSocketToServiceRecord(SPP_UUID)
            s.connect(); s
        } catch (e: Exception) {
            // Fallback comum para alguns modulos BT
            try {
                val m = device.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
                val s = m.invoke(device, 1) as BluetoothSocket
                s.connect(); s
            } catch (e2: Exception) { null }
        }
    }

    private fun readLoop(input: InputStream) {
        val buf = ByteArray(1024)
        iniciarFlusher()
        while (running) {
            val n = try {
                input.read(buf)
            } catch (e: Exception) {
                if (running) post(false, "Conexao perdida")
                break
            }
            if (n < 0) {
                if (running) post(false, "Conexao encerrada")
                break
            }
            // Espiao: mostra exatamente os bytes recebidos (ascii + hex dos invisiveis)
            onRaw?.let { cb ->
                val prev = buildString {
                    for (i in 0 until minOf(n, 24)) {
                        val v = buf[i].toInt() and 0xFF
                        if (v in 32..126) append(v.toChar()) else append("[%02X]".format(v))
                    }
                }
                main.post { cb(prev) }
            }
            synchronized(lock) {
                for (i in 0 until n) {
                    val code = buf[i].toInt() and 0xFF
                    val c = code.toChar()
                    // Quebra por: nova linha, retorno, STX(2) ou ETX(3) -> balancas usam varios
                    if (c == '\n' || c == '\r' || code == 2 || code == 3) {
                        emitirTravado()
                    } else if (code in 32..126) {
                        // So texto imprimivel (digitos do peso/chip); ignora lixo binario
                        sb.append(c)
                        if (sb.length > 40) emitirTravado()   // trava de seguranca: fluxo sem fim
                    }
                }
                lastByteMs = System.currentTimeMillis()
            }
        }
        pararFlusher()
        synchronized(lock) { emitirTravado() }  // solta o que sobrou ao encerrar
    }

    /** Emite a linha atual. Deve ser chamado dentro de synchronized(lock). */
    private fun emitirTravado() {
        if (sb.isNotEmpty()) {
            val l = sb.toString()
            sb.setLength(0)
            main.post { onLine(l) }
        }
    }

    /**
     * Watchdog: algumas balancas mandam o peso SEM quebra de linha (ex: so a trama e uma pausa).
     * Se chegou dado e deu uma pausa (>250ms) sem delimitador, solta o que esta no buffer.
     * Nao afeta o bastao, cujas linhas ja terminam em \n (o buffer fica vazio entre leituras).
     */
    private fun iniciarFlusher() {
        val r = object : Runnable {
            override fun run() {
                synchronized(lock) {
                    if (sb.isNotEmpty() && System.currentTimeMillis() - lastByteMs > 250) {
                        emitirTravado()
                    }
                }
                if (running) main.postDelayed(this, 150)
            }
        }
        flusher = r
        main.postDelayed(r, 150)
    }

    private fun pararFlusher() {
        flusher?.let { main.removeCallbacks(it) }
        flusher = null
    }

    private fun post(connected: Boolean, msg: String) {
        main.post { onStatus(connected, msg) }
    }

    override fun send(text: String) {
        val sock = socket ?: return
        Thread {
            try {
                val os = sock.outputStream
                os.write(text.toByteArray(Charsets.US_ASCII))
                os.flush()
            } catch (_: Exception) {}
        }.start()
    }

    override fun stop() {
        running = false
        pararFlusher()
        try { socket?.close() } catch (_: Exception) {}
        socket = null
        thread = null
    }
}
