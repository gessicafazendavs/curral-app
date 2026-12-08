package com.fazendavs.curral

/** Um animal do lote: chip lido pelo bastao + peso (kg). */
data class Animal(
    val chip: String,
    var peso: String = ""
)
