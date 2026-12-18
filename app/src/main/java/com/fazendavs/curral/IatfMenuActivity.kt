package com.fazendavs.curral

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.fazendavs.curral.databinding.ActivityIatfMenuBinding

class IatfMenuActivity : AppCompatActivity() {

    private lateinit var b: ActivityIatfMenuBinding
    private var todos: List<String> = emptyList()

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
        b.btnVerAvisos.setOnClickListener {
            startActivity(Intent(this, RelatorioIatfActivity::class.java))
        }
        b.btnPrenhas.setOnClickListener {
            startActivity(Intent(this, PrenhasActivity::class.java))
        }
        b.btnVoltar.setOnClickListener { finish() }
    }

    override fun onResume() {
        super.onResume()
        // Puxa do servidor compartilhado (cai no cache local se estiver offline)
        Sync.puxarEstado(this) { alertas ->
            todos = alertas
            atualizarBotao()
        }
    }

    private fun prefs() = getSharedPreferences("iatf_avisos", Context.MODE_PRIVATE)

    private fun feitos(): MutableSet<String> =
        HashSet(prefs().getStringSet("feitos", emptySet()) ?: emptySet())

    private fun ativos(): List<String> {
        val f = feitos()
        return todos.filter { it !in f }
    }

    private fun atualizarBotao() {
        b.btnVerAvisos.text = "RELATÓRIO IATF"
    }

    private fun abrirAvisos() {
        val f = feitos()
        val scroll = ScrollView(this)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = (16 * resources.displayMetrics.density).toInt()
            setPadding(p, p / 2, p, p / 2)
        }
        scroll.addView(col)
        val dlg = AlertDialog.Builder(this)
            .setTitle("⚠ AVISOS DO IATF")
            .setView(scroll)
            .setPositiveButton("FECHAR", null)
            .create()

        fun render() {
            col.removeAllViews()
            val restantes = todos.filter { it !in f }
            if (restantes.isEmpty()) {
                val vazio = TextView(this).apply {
                    text = "Sem avisos."
                    textSize = 16f
                }
                col.addView(vazio)
                atualizarBotao()
                return
            }
            for (a in restantes) {
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    val pv = (8 * resources.displayMetrics.density).toInt()
                    setPadding(0, pv, 0, pv)
                }
                val tv = TextView(this).apply {
                    text = a
                    textSize = 15f
                    setTextColor(0xFF192E27.toInt())
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                val bt = Button(this).apply {
                    text = "FEITO"
                    setOnClickListener {
                        f.add(a)
                        prefs().edit().putStringSet("feitos", HashSet(f)).apply()
                        render()
                    }
                }
                row.addView(tv)
                row.addView(bt)
                col.addView(row)
            }
        }
        render()
        dlg.show()
    }

    private fun aplicacao(titulo: String, tipo: String) {
        startActivity(
            Intent(this, IatfAplicacaoActivity::class.java)
                .putExtra("titulo", titulo)
                .putExtra("tipo", tipo)
        )
    }
}
