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
        b.btnSaida.setOnClickListener { pesagem("SAÍDA", "saida") }
        b.btnPesagem.setOnClickListener { pesagem("PESAGEM DE ROTINA", "pesagem") }
        b.btnConfinamento.setOnClickListener { emBreve("CONFINAMENTO") }
        b.btnIatf.setOnClickListener { startActivity(Intent(this, IatfMenuActivity::class.java)) }
        b.btnContagem.setOnClickListener { pesagem("CONTAGEM GERAL (INDEA)", "contagem") }
        b.btnContagemSimples.setOnClickListener { pesagem("CONTAGEM SIMPLES", "contagemsimples") }
        b.btnAtualizar.setOnClickListener {
            Updater.forcar(this)
            Chips.atualizar(this)
            Cadastros.atualizar(this)
        }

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

        // v9.34: lotes guardados no aparelho esperando internet
        Fila.iniciar(this)
        b.tvFila.setOnClickListener { mostrarFila() }

        // Ao abrir, verifica se tem versao nova do app
        Updater.check(this)

        // Ao abrir, ja puxa os chips cadastrados (animais ativos) pra lista ficar fresca
        Chips.atualizar(this)
        // Puxa tambem os cadastros (comprador / raca) feitos no painel do Curral
        Cadastros.atualizar(this)
    }

    // ---------- lotes guardados esperando internet (v9.34) ----------
    private val ouvinteFila: () -> Unit = { atualizarFila() }

    override fun onResume() {
        super.onResume()
        if (!::b.isInitialized) return
        Fila.ouvir(ouvinteFila)
        atualizarFila()
        if (Fila.quantos(this) > 0) Fila.enviarPendentes(this) { atualizarFila() }
    }

    override fun onPause() {
        super.onPause()
        Fila.parar(ouvinteFila)
    }

    private fun atualizarFila() {
        if (!::b.isInitialized || isFinishing) return
        val n = Fila.quantos(this)
        if (n == 0) { b.tvFila.visibility = android.view.View.GONE; return }
        b.tvFila.text = (if (n == 1) "1 LOTE GUARDADO NO TABLET" else "$n LOTES GUARDADOS NO TABLET") +
            "\nESPERANDO INTERNET PARA ENVIAR  •  TOQUE AQUI"
        b.tvFila.visibility = android.view.View.VISIBLE
    }

    private fun mostrarFila() {
        val linhas = Fila.resumo(this)
        if (linhas.isEmpty()) { atualizarFila(); return }
        val erro = Fila.ultimoErro
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("GUARDADOS NO TABLET")
            .setMessage(linhas.joinToString("\n") + "\n\nELES VÃO SOZINHOS QUANDO TIVER INTERNET." +
                (if (erro.isNotBlank()) "\n\nÚLTIMA TENTATIVA: $erro" else ""))
            .setPositiveButton("ENVIAR AGORA") { _, _ ->
                android.widget.Toast.makeText(this, "ENVIANDO...", android.widget.Toast.LENGTH_SHORT).show()
                Fila.enviarPendentes(this) { faltam ->
                    if (isFinishing) return@enviarPendentes
                    atualizarFila()
                    android.widget.Toast.makeText(
                        this,
                        if (faltam == 0) "TUDO ENVIADO ✓" else "AINDA NÃO FOI: " + Fila.ultimoErro.ifBlank { "SEM INTERNET" },
                        android.widget.Toast.LENGTH_LONG
                    ).show()
                }
            }
            .setNegativeButton("FECHAR", null)
            .show()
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
        // v9.40: NASCIMENTO COM FOTO (sem bastao: no lugar do chip lido vai a foto do chip, pra conferir no computador)
        val opcoes = arrayOf("COMPRA", "NASCIMENTO", "NASCIMENTO COM FOTO", "OUTROS")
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
                when (opcoes[i]) {
                    "NASCIMENTO" -> startActivity(Intent(this, NascimentoActivity::class.java))
                    "NASCIMENTO COM FOTO" -> startActivity(Intent(this, NascimentoFotoActivity::class.java))
                    else -> pesagem("ENTRADA", "entrada", opcoes[i])
                }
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
