package com.fazendavs.curral

import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.fazendavs.curral.databinding.ActivityCadastroBinding
import org.json.JSONObject

/** Cadastro de comprador / vendedor / outros. Salva no servidor (curral-sync). */
class CadastroActivity : AppCompatActivity() {

    private lateinit var b: ActivityCadastroBinding
    private var tipo = "OUTROS"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityCadastroBinding.inflate(layoutInflater)
        setContentView(b.root)

        tipo = intent.getStringExtra("tipo") ?: "OUTROS"
        b.tvTitulo.text = "CADASTRO DE $tipo"

        b.btnSalvar.setOnClickListener { salvar() }
    }

    private fun salvar() {
        val nome = b.etNome.text.toString().trim()
        if (nome.isBlank()) { toast("DIGITE O NOME"); return }
        if (!Sync.temToken(this)) { toast("CONFIGURE O TOKEN DE SINCRONIZAÇÃO"); return }

        val body = JSONObject()
        body.put("tipo", tipo)
        body.put("nome", nome)
        body.put("documento", b.etDocumento.text.toString().trim())
        body.put("telefone", b.etTelefone.text.toString().trim())
        body.put("obs", b.etObs.text.toString().trim())
        body.put("responsavel", Session.nome(this))

        b.btnSalvar.isEnabled = false
        b.tvStatus.text = "Salvando..."
        Sync.enviarCadastro(this, body) { ok ->
            b.btnSalvar.isEnabled = true
            if (ok) {
                b.tvStatus.text = "CADASTRO SALVO"
                toast("CADASTRO SALVO")
                b.root.postDelayed({ if (!isFinishing) finish() }, 1200)
            } else {
                b.tvStatus.text = "FALHA AO SALVAR"
                toast("Falha ao salvar. Tente de novo.")
            }
        }
    }

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()
}
