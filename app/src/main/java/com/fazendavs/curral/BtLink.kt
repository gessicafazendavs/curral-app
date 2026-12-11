package com.fazendavs.curral

/** Conexao Bluetooth (Classico SPP ou BLE) que entrega linhas de texto e pode ser parada. */
interface BtLink {
    fun stop()
    /** Envia um comando/texto pela conexao (balancas que respondem a comando, ex: ";peso"). */
    fun send(text: String) {}
}
