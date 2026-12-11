package com.fazendavs.curral

/** Um animal do lote: chip lido pelo bastao + peso (kg) + sexo (macho/femea, usado na entrada). */
data class Animal(
    val chip: String,
    var peso: String = "",
    var sexo: String = "",
    var raca: String = "",
    var idade: String = "",
    var confirmado: Boolean = false
)
