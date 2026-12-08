package com.fazendavs.curral

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.fazendavs.curral.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var b: ActivityMainBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)

        b.btnEntrada.setOnClickListener { emBreve("Entrada") }
        b.btnSaida.setOnClickListener { emBreve("Saída") }
        b.btnNascimento.setOnClickListener { emBreve("Nascimento") }
        b.btnPesagem.setOnClickListener {
            startActivity(Intent(this, PesagemActivity::class.java))
        }
        b.btnConfinamento.setOnClickListener { emBreve("Confinamento") }
        b.btnContagem.setOnClickListener { emBreve("Contagem geral (INDEA)") }

        try {
            b.tvVersao.text = "v" + packageManager.getPackageInfo(packageName, 0).versionName
        } catch (_: Exception) {}

        // Ao abrir, verifica se tem versao nova do app
        Updater.check(this)
    }

    private fun emBreve(titulo: String) {
        startActivity(
            Intent(this, PlaceholderActivity::class.java)
                .putExtra("titulo", titulo)
        )
    }
}
