package com.fazendavs.curral

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Handler
import android.os.Looper
import java.util.UUID

/**
 * Leitura por Bluetooth BLE (GATT) para balancas com modulo tipo HM-10 / "EASY".
 * Assina a caracteristica de NOTIFY (prefere FFE1) e entrega cada linha no onLine (UI thread).
 * Mesmo tratamento de buffer/flush do BtSpp, pra balanca que manda o peso sem quebra de linha.
 */
@SuppressLint("MissingPermission")
class BleSpp(
    private val ctx: Context,
    private val onLine: (String) -> Unit,
    private val onStatus: (Boolean, String) -> Unit,
    private val onRaw: ((String) -> Unit)? = null
) : BtLink {
    private val main = Handler(Looper.getMainLooper())
    private val CCCD = UUID.fromString("00002902-0000-1000-8000-00805F9B34FB")

    private var gatt: BluetoothGatt? = null
    @Volatile private var running = false

    private val lock = Any()
    private val sb = StringBuilder()
    @Volatile private var lastByteMs = 0L
    private var flusher: Runnable? = null

    fun connect(device: BluetoothDevice) {
        stop()
        running = true
        iniciarFlusher()
        gatt = try {
            device.connectGatt(ctx, false, cb, BluetoothDevice.TRANSPORT_LE)
        } catch (e: Exception) {
            post(false, "Falha BLE: ${e.message}")
            null
        }
    }

    private val cb = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                post(true, "Conectado BLE: ${g.device.name ?: g.device.address}")
                main.post { try { g.discoverServices() } catch (_: Exception) {} }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                if (running) post(false, "Conexao perdida")
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            // Acha a 1a caracteristica que avisa (NOTIFY/INDICATE). Prefere FFE1 (modulos HM-10).
            var alvo: BluetoothGattCharacteristic? = null
            try {
                for (s in g.services) for (c in s.characteristics) {
                    val avisa = (c.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0 ||
                                (c.properties and BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0
                    if (avisa) {
                        if (c.uuid.toString().lowercase().startsWith("0000ffe1")) { alvo = c }
                        if (alvo == null) alvo = c
                    }
                }
            } catch (_: Exception) {}
            if (alvo == null) { post(false, "Balanca sem canal de dados BLE"); return }
            try {
                g.setCharacteristicNotification(alvo, true)
                alvo.getDescriptor(CCCD)?.let { d ->
                    d.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    g.writeDescriptor(d)
                }
            } catch (_: Exception) {}
        }

        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            processar(c.value ?: return)
        }
    }

    private fun processar(buf: ByteArray) {
        val n = buf.size
        onRaw?.let { cb2 ->
            val prev = buildString {
                for (i in 0 until minOf(n, 24)) {
                    val v = buf[i].toInt() and 0xFF
                    if (v in 32..126) append(v.toChar()) else append("[%02X]".format(v))
                }
            }
            main.post { cb2(prev) }
        }
        synchronized(lock) {
            for (i in 0 until n) {
                val code = buf[i].toInt() and 0xFF
                val c = code.toChar()
                if (c == '\n' || c == '\r' || code == 2 || code == 3) {
                    emitirTravado()
                } else if (code in 32..126) {
                    sb.append(c)
                    if (sb.length > 40) emitirTravado()
                }
            }
            lastByteMs = System.currentTimeMillis()
        }
    }

    private fun emitirTravado() {
        if (sb.isNotEmpty()) {
            val l = sb.toString()
            sb.setLength(0)
            main.post { onLine(l) }
        }
    }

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

    private fun post(conectado: Boolean, msg: String) {
        main.post { onStatus(conectado, msg) }
    }

    override fun stop() {
        running = false
        pararFlusher()
        try { gatt?.disconnect() } catch (_: Exception) {}
        try { gatt?.close() } catch (_: Exception) {}
        gatt = null
    }
}
