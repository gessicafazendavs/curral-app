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
    private val onStatus: (Boolean, String) -> Unit
) {
    private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    private val main = Handler(Looper.getMainLooper())

    @Volatile private var running = false
    private var socket: BluetoothSocket? = null
    private var thread: Thread? = null

    fun connect(device: BluetoothDevice) {
        stop()
        running = true
        thread = Thread {
            try {
                adapter.cancelDiscovery()
                var sock: BluetoothSocket
                try {
                    sock = device.createRfcommSocketToServiceRecord(SPP_UUID)
                    sock.connect()
                } catch (e: Exception) {
                    // Fallback comum para alguns modulos BT
                    try {
                        val m = device.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
                        sock = m.invoke(device, 1) as BluetoothSocket
                        sock.connect()
                    } catch (e2: Exception) {
                        post(false, "Falha ao conectar: ${e.message}")
                        return@Thread
                    }
                }
                socket = sock
                post(true, "Conectado: ${device.name ?: device.address}")
                readLoop(sock.inputStream)
            } catch (e: Exception) {
                post(false, "Erro: ${e.message}")
            }
        }
        thread?.start()
    }

    private fun readLoop(input: InputStream) {
        val buf = ByteArray(1024)
        val line = StringBuilder()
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
            for (i in 0 until n) {
                val c = buf[i].toInt().toChar()
                if (c == '\n' || c == '\r') {
                    if (line.isNotEmpty()) {
                        val l = line.toString()
                        main.post { onLine(l) }
                        line.setLength(0)
                    }
                } else {
                    line.append(c)
                }
            }
        }
    }

    private fun post(connected: Boolean, msg: String) {
        main.post { onStatus(connected, msg) }
    }

    fun stop() {
        running = false
        try { socket?.close() } catch (_: Exception) {}
        socket = null
        thread = null
    }
}
