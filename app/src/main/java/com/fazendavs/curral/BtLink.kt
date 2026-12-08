package com.fazendavs.curral

/** Conexao Bluetooth (Classico SPP ou BLE) que entrega linhas de texto e pode ser parada. */
interface BtLink {
    fun stop()
}
