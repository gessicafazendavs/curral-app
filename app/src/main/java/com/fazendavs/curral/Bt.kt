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
        onStatus: (Boolean, String) -> Unit
    ): BtSpp? {
        if (ad == null || !ad.isEnabled) return null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.BLUETOOTH_CONNECT)
            != PackageManager.PERMISSION_GRANTED
        ) return null
        val pareados = try { ad.bondedDevices.toList() } catch (e: Exception) { return null }
        if (pareados.isEmpty()) return null

        val salvo = prefs.getString("bastaoAddr", "") ?: ""
        val alvo = pareados.firstOrNull { it.address == salvo }
            ?: pareados.firstOrNull { (it.name ?: "").contains("AT05", true) }
            ?: pareados.firstOrNull { (it.name ?: "").contains("RFID", true) }
            ?: if (pareados.size == 1) pareados[0] else null
        if (alvo == null) return null

        onStatus(false, "Conectando no bastão...")
        val spp = BtSpp(ad, onLinha, onStatus)
        spp.connect(alvo)
        return spp
    }
}
