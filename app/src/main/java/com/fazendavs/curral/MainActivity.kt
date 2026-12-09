package com.fazendavs.curral

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.fazendavs.curral.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var b: ActivityMainBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Precisa estar logado (valida uma vez online, depois funciona offline)
        if (!Session.logado(this)) {
            startActivity(Intent(this, LoginActivity::class.java))
            finish()
            return
        }
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)

        b.btnEntrada.setOnClickListener { escolherMotivoEntrada() }
        b.btnCadastros.setOnClickListener { escolherCadastro() }
        b.btnSaida.setOnClickListener { pesagem("SAÍDA", "saida") }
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

    private fun pesagem(titulo: String, tipo: String, motivo: String = "") {
        startActivity(
            Intent(this, PesagemActivity::class.java)
                .putExtra("titulo", titulo)
                .putExtra("tipo", tipo)
                .putExtra("motivo", motivo)
        )
    }

    private fun escolherMotivoEntrada() {
        val opcoes = arrayOf("COMPRA", "NASCIMENTO", "OUTROS")
        val dp = resources.displayMetrics.density
        val verde = androidx.core.content.ContextCompat.getColor(this, R.color.verde)
        val ll = android.widget.LinearLayout(this)
        ll.orientation = android.widget.LinearLayout.VERTICAL
        val pad = (16 * dp).toInt()
        ll.setPadding(pad, pad, pad, (6 * dp).toInt())

        val dialog = androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("MOTIVO DA ENTRADA")
            .setNegativeButton("CANCELAR", null)
            .create()

        for (i in opcoes.indices) {
            val btn = android.widget.Button(this)
            btn.text = opcoes[i]
            btn.textSize = 17f
            btn.setTextColor(android.graphics.Color.WHITE)
            btn.backgroundTintList = android.content.res.ColorStateList.valueOf(verde)
            val lp = android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.MATCH_PARENT, (56 * dp).toInt()
            )
            lp.bottomMargin = (10 * dp).toInt()
            btn.layoutParams = lp
            btn.setOnClickListener {
                dialog.dismiss()
                if (i == 1) startActivity(Intent(this, NascimentoActivity::class.java))
                else pesagem("ENTRADA", "entrada", opcoes[i])
            }
            ll.addView(btn)
        }
        dialog.setView(ll)
        dialog.show()
    }

    private fun escolherCadastro() {
        val opcoes = arrayOf("COMPRADOR", "VENDEDOR", "OUTROS")
        val dp = resources.displayMetrics.density
        val verde = androidx.core.content.ContextCompat.getColor(this, R.color.verde)
        val ll = android.widget.LinearLayout(this)
        ll.orientation = android.widget.LinearLayout.VERTICAL
        val pad = (16 * dp).toInt()
        ll.setPadding(pad, pad, pad, (6 * dp).toInt())

        val dialog = androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("CADASTROS")
            .setNegativeButton("CANCELAR", null)
            .create()

        for (i in opcoes.indices) {
            val btn = android.widget.Button(this)
            btn.text = "CADASTRAR " + opcoes[i]
            btn.textSize = 17f
            btn.setTextColor(android.graphics.Color.WHITE)
            btn.backgroundTintList = android.content.res.ColorStateList.valueOf(verde)
            val lp = android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.MATCH_PARENT, (56 * dp).toInt()
            )
            lp.bottomMargin = (10 * dp).toInt()
            btn.layoutParams = lp
            btn.setOnClickListener {
                dialog.dismiss()
                startActivity(Intent(this, CadastroActivity::class.java).putExtra("tipo", opcoes[i]))
            }
            ll.addView(btn)
        }
        dialog.setView(ll)
        dialog.show()
    }

    private fun emBreve(titulo: String) {
        startActivity(
            Intent(this, PlaceholderActivity::class.java)
                .putExtra("titulo", titulo)
        )
    }
}
