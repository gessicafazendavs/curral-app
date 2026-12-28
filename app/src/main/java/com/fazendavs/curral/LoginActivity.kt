package com.fazendavs.curral

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.fazendavs.curral.databinding.ActivityLoginBinding
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class LoginActivity : AppCompatActivity() {

    private lateinit var b: ActivityLoginBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Checa atualizacao JA na tela de login (seguranca anti-trava:
        // mesmo sem logar, o app consegue se atualizar)
        Updater.check(this)
        // v9.34: lotes guardados sem internet comecam a ser mandados assim que o aplicativo abre (nao precisa logar)
        Fila.iniciar(this)
        // Se ja esta logado, entra direto
        if (Session.logado(this)) {
            irParaApp()
            return
        }
        b = ActivityLoginBinding.inflate(layoutInflater)
        setContentView(b.root)
        b.btnEntrar.setOnClickListener { entrar() }
    }

    private fun entrar() {
        val cpf = b.etCpf.text.toString().filter { it.isDigit() }
        val senha = b.etSenha.text.toString()
        if (cpf.length != 11) { msg("Digite o CPF (11 números)."); return }
        if (senha.isEmpty()) { msg("Digite a senha."); return }

        b.btnEntrar.isEnabled = false
        b.tvErro.visibility = android.view.View.GONE
        b.btnEntrar.text = "ENTRANDO..."

        Thread {
            var ok = false; var nome = ""; var erro = "Falha no login."; var semNet = false
            try {
                val conn = (URL(Session.LOGIN_URL).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 15000; readTimeout = 15000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                }
                val payload = JSONObject().put("cpf", cpf).put("password", senha).toString()
                conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val txt = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.use { it.readText() } ?: ""
                val j = runCatching { JSONObject(txt) }.getOrNull()
                if (code in 200..299 && j?.optBoolean("ok") == true) {
                    ok = true; nome = j.optString("name", "")
                } else {
                    erro = j?.optString("error", "").orEmpty().ifBlank { "CPF ou senha inválidos." }
                }
                conn.disconnect()
            } catch (e: Exception) {
                semNet = true
                erro = "Sem internet. O primeiro acesso precisa de internet."
            }
            runOnUiThread {
                if (ok) {
                    Session.entrar(this, cpf, nome, senha)
                    irParaApp()
                } else if (semNet && Session.conferirOffline(this, cpf, senha)) {
                    Session.marcarAtivo()
                    irParaApp()
                } else {
                    b.btnEntrar.isEnabled = true
                    b.btnEntrar.text = "ENTRAR"
                    b.tvErro.text = erro
                    b.tvErro.visibility = android.view.View.VISIBLE
                }
            }
        }.start()
    }

    private fun irParaApp() {
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    private fun msg(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()
}
