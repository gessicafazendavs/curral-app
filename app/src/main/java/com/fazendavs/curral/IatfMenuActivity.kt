package com.fazendavs.curral

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.fazendavs.curral.databinding.ActivityIatfMenuBinding

class IatfMenuActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val b = ActivityIatfMenuBinding.inflate(layoutInflater)
        setContentView(b.root)

        b.btnUltrassom.setOnClickListener {
            startActivity(Intent(this, IatfUltrassomActivity::class.java))
        }
        b.btnImplante.setOnClickListener { aplicacao("IATF — IMPLANTE", "iatf_implante") }
        b.btnHormonio.setOnClickListener { aplicacao("IATF — HORMÔNIO", "iatf_hormonio") }
        b.btnInseminacao.setOnClickListener { aplicacao("IATF — INSEMINAÇÃO", "iatf_inseminacao") }
        b.btnVoltar.setOnClickListener { finish() }
    }

    private fun aplicacao(titulo: String, tipo: String) {
        startActivity(
            Intent(this, IatfAplicacaoActivity::class.java)
                .putExtra("titulo", titulo)
                .putExtra("tipo", tipo)
        )
    }
}
