package com.fazendavs.curral

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.fazendavs.curral.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var b: ActivityMainBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Portao: precisa estar logado (valida uma vez online, depois funciona offline)
        if (!Session.logado(this)) {
            startActivity(Intent(this, LoginActivity::class.java))
            finish()
            return
        }
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)

        b.btnEntrada.setOnClickListener { pesagem("ENTRADA", "entrada") }
        b.btnSaida.setOnClickListener { pesagem("SAÍDA", "saida") }
        b.btnNascimento.setOnClickListener {
            startActivity(Intent(this, NascimentoActivity::class.java))
        }
        b.btnPesagem.setOnClickListener { pesagem("PESAGEM DE ROTINA", "pesagem") }
        b.btnConfinamento.setOnClickListener { emBreve("CONFINAMENTO") }
        b.btnIatf.setOnClickListener { startActivity(Intent(this, IatfMenuActivity::class.java)) }
        b.btnContagem.setOnClickListener { pesagem("CONTAGEM GERAL (INDEA)", "contagem") }
        b.btnSair.setOnClickListener {
            val quem = Session.nome(this).ifBlank { "usuário" }
            androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("SAIR")
                .setMessage("Conectado como: $quem")
                .setPositiveButton("SAIR DO APP") { _, _ -> finishAffinity() }
                .setNeutralButton("TROCAR USUÁRIO") { _, _ ->
                    Session.sair(this)
                    startActivity(Intent(this, LoginActivity::class.java))
                    finish()
                }
                .setNegativeButton("CANCELAR", null)
                .show()
        }

        try {
            b.tvVersao.text = "v" + packageManager.getPackageInfo(packageName, 0).versionName
        } catch (_: Exception) {}

        // Ao abrir, verifica se tem versao nova do app
        Updater.check(this)

        // Ao abrir, ja puxa os chips cadastrados (animais ativos) pra lista ficar fresca
        Chips.atualizar(this)
    }

    private fun pesagem(titulo: String, tipo: String) {
        startActivity(
            Intent(this, PesagemActivity::class.java)
                .putExtra("titulo", titulo)
                .putExtra("tipo", tipo)
        )
    }

    private fun emBreve(titulo: String) {
        startActivity(
            Intent(this, PlaceholderActivity::class.java)
                .putExtra("titulo", titulo)
        )
    }
}
