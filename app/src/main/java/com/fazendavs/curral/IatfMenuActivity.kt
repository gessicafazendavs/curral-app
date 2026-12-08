package com.fazendavs.curral

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.fazendavs.curral.databinding.ActivityIatfMenuBinding

class IatfMenuActivity : AppCompatActivity() {

    private lateinit var b: ActivityIatfMenuBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityIatfMenuBinding.inflate(layoutInflater)
        setContentView(b.root)

        b.btnUltrassom.setOnClickListener {
            startActivity(Intent(this, IatfUltrassomActivity::class.java))
        }
        b.btnImplante.setOnClickListener { aplicacao("IATF — IMPLANTE", "iatf_implante") }
        b.btnHormonio.setOnClickListener { aplicacao("IATF — HORMÔNIO", "iatf_hormonio") }
        b.btnInseminacao.setOnClickListener { aplicacao("IATF — INSEMINAÇÃO", "iatf_inseminacao") }
        b.btnVoltar.setOnClickListener { finish() }
    }

    override fun onResume() {
        super.onResume()
        mostrarAlertas()
    }

    private fun mostrarAlertas() {
        // Puxa do servidor compartilhado (cai no cache local se estiver offline)
        Sync.puxarEstado(this) { alertas -> exibirAlertas(alertas) }
    }

    private fun exibirAlertas(alertas: List<String>) {
        if (alertas.isEmpty()) {
            b.tvAlertas.visibility = android.view.View.GONE
            return
        }
        b.tvAlertas.text = "⚠ AVISOS DO PROTOCOLO:\n\n" + alertas.joinToString("\n")
        b.tvAlertas.visibility = android.view.View.VISIBLE
        AlertDialog.Builder(this)
            .setTitle("AVISOS DO IATF")
            .setMessage(alertas.joinToString("\n\n"))
            .setPositiveButton("OK", null)
            .show()
    }

    private fun aplicacao(titulo: String, tipo: String) {
        startActivity(
            Intent(this, IatfAplicacaoActivity::class.java)
                .putExtra("titulo", titulo)
                .putExtra("tipo", tipo)
        )
    }
}
