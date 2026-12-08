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
        b.btnImplante.setOnClickListener { emBreve("IATF — Implante") }
        b.btnHormonio.setOnClickListener { emBreve("IATF — Hormônio") }
        b.btnInseminacao.setOnClickListener { emBreve("IATF — Inseminação") }
        b.btnVoltar.setOnClickListener { finish() }
    }

    private fun emBreve(titulo: String) {
        startActivity(
            Intent(this, PlaceholderActivity::class.java).putExtra("titulo", titulo)
        )
    }
}
