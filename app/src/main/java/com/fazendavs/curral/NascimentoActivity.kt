package com.fazendavs.curral

import android.Manifest
import android.annotation.SuppressLint
import android.app.DatePickerDialog
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.fazendavs.curral.databinding.ActivityNascimentoBinding
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@SuppressLint("MissingPermission")
class NascimentoActivity : AppCompatActivity() {

    private lateinit var b: ActivityNascimentoBinding
    private var btAdapter: BluetoothAdapter? = null
    private var spp: BtSpp? = null
    private val cal = Calendar.getInstance()
    private val chipsCadastrados = HashSet<String>()
    private var ultimoChip = ""
    private var ultimoChipMs = 0L

    private val prefs by lazy { getSharedPreferences("curral", Context.MODE_PRIVATE) }

    private val pedirPermissao = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { escolherDispositivo() }

    private val ligarBt = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { conectarFluxo() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityNascimentoBinding.inflate(layoutInflater)
        setContentView(b.root)

        val bm = getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        btAdapter = bm?.adapter

        b.btnConectar.setOnClickListener { conectarFluxo() }
        b.btnConfig.setOnClickListener { abrirConfig() }
        b.btnData.setOnClickListener { escolherData() }
        b.btnSalvar.setOnClickListener { salvar() }

        atualizarData()
        carregarChipsLocal()
        atualizarChipsInfo()
        baixarChips()
    }

    // ---------- Registro de chips cadastrados ----------
    private fun carregarChipsLocal() {
        chipsCadastrados.clear()
        val txt = prefs.getString("chipsCache", "") ?: ""
        if (txt.isNotBlank()) chipsCadastrados.addAll(txt.split(",").filter { it.isNotBlank() })
    }

    private fun atualizarChipsInfo() {
        b.tvChipsInfo.text = if (chipsCadastrados.isEmpty())
            "Passe o bastão: chip cadastrado vira MÃE, chip novo vira FILHO. (lista de chips ainda não carregada)"
        else
            "Passe o bastão: chip cadastrado vira MÃE, chip novo vira FILHO. (${chipsCadastrados.size} chips cadastrados)"
    }

    private fun baixarChips() {
        val padrao = "https://fazenda-vs.gessicafazendavs.workers.dev/api/chips-gado"
        val url = (prefs.getString("chipsUrl", "") ?: "").ifBlank { padrao }
        if (url.isBlank()) return
        Thread {
            try {
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10000; readTimeout = 10000
                }
                if (conn.responseCode in 200..299) {
                    val resp = conn.inputStream.bufferedReader().use { it.readText() }
                    val arr = org.json.JSONArray(resp)
                    val novos = HashSet<String>()
                    for (i in 0 until arr.length()) {
                        val c = arr.get(i)
                        val chip = if (c is org.json.JSONObject) c.optString("chip") else c.toString()
                        if (chip.isNotBlank()) novos.add(chip)
                    }
                    conn.disconnect()
                    if (novos.isNotEmpty()) {
                        prefs.edit().putString("chipsCache", novos.joinToString(",")).apply()
                        runOnUiThread {
                            chipsCadastrados.clear(); chipsCadastrados.addAll(novos); atualizarChipsInfo()
                        }
                    }
                } else conn.disconnect()
            } catch (_: Exception) { }
        }.start()
    }

    private fun atualizarData() {
        b.btnData.text = SimpleDateFormat("dd/MM/yyyy", Locale("pt", "BR")).format(cal.time)
    }

    private fun escolherData() {
        DatePickerDialog(
            this,
            { _, y, m, d -> cal.set(y, m, d); atualizarData() },
            cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    // ---------- Bastao ----------
    private fun conectarFluxo() {
        val ad = btAdapter
        if (ad == null) { toast("Este aparelho nao tem Bluetooth"); return }
        if (!ad.isEnabled) { ligarBt.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)); return }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED) {
                pedirPermissao.launch(arrayOf(
                    Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN))
                return
            }
        }
        escolherDispositivo()
    }

    private fun escolherDispositivo() {
        val ad = btAdapter ?: return
        val pareados = try { ad.bondedDevices.toList() } catch (e: Exception) { emptyList() }
        if (pareados.isEmpty()) {
            AlertDialog.Builder(this)
                .setTitle("Nenhum aparelho pareado")
                .setMessage("Primeiro pareie o bastão no Bluetooth do celular, depois volte aqui.")
                .setPositiveButton("OK", null).show()
            return
        }
        val nomes = pareados.map { "${it.name ?: "?"}\n${it.address}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Escolha o bastão")
            .setItems(nomes) { _, i ->
                b.tvStatus.text = "Conectando..."
                spp = BtSpp(ad, ::onLinha, ::onStatus)
                spp?.connect(pareados[i])
            }.show()
    }

    private fun onStatus(conectado: Boolean, msg: String) {
        b.tvStatus.text = msg
        b.tvStatus.setTextColor(
            ContextCompat.getColor(this, if (conectado) R.color.verde else R.color.vermelho))
    }

    private fun onLinha(linha: String) {
        val digitos = linha.filter { it.isDigit() }
        if (digitos.length !in 14..16) return
        val agora = System.currentTimeMillis()
        if (digitos == ultimoChip && agora - ultimoChipMs < 1500) return
        ultimoChip = digitos; ultimoChipMs = agora

        when {
            chipsCadastrados.contains(digitos) -> b.etChipMae.setText(digitos)   // ja cadastrado = mae
            chipsCadastrados.isNotEmpty() -> b.etChipFilho.setText(digitos)       // chip novo = filho
            b.etChipMae.text.isBlank() -> b.etChipMae.setText(digitos)            // lista nao carregada: mae primeiro
            else -> b.etChipFilho.setText(digitos)
        }
        beep()
    }

    private fun beep() {
        try { ToneGenerator(AudioManager.STREAM_MUSIC, 80)
            .startTone(ToneGenerator.TONE_PROP_BEEP, 150) } catch (_: Exception) {}
    }

    // ---------- Salvar ----------
    private fun salvar() {
        val chipMae = b.etChipMae.text.toString().trim()
        val chipFilho = b.etChipFilho.text.toString().trim()
        val peso = b.etPeso.text.toString().trim()
        val sexo = when {
            b.rbMacho.isChecked -> "macho"
            b.rbFemea.isChecked -> "femea"
            else -> ""
        }
        if (chipMae.isBlank()) { toast("Leia o chip da mãe"); return }
        if (chipFilho.isBlank()) { toast("Leia o chip do filho"); return }
        if ((peso.replace(",", ".").toDoubleOrNull() ?: 0.0) <= 0.0) { toast("Digite o peso do bezerro"); return }
        if (sexo.isBlank()) { toast("Selecione Macho ou Fêmea"); return }

        val url = prefs.getString("url", "") ?: ""
        if (url.isBlank()) { abrirConfig(); toast("Configure o endereço do sistema"); return }
        val token = prefs.getString("token", "") ?: ""
        val fazenda = prefs.getString("fazenda", "") ?: ""

        val body = JSONObject()
        body.put("fazenda", fazenda)
        body.put("tipo", "nascimento")
        body.put("data", SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.time))
        body.put("registradoEm", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(Date()))
        body.put("chipMae", chipMae)
        body.put("chipFilho", chipFilho)
        body.put("peso", peso.replace(",", ".").toDoubleOrNull() ?: 0.0)
        body.put("sexo", sexo)
        // O filho tambem entra como Entrada automaticamente
        body.put("gerarEntradaFilho", true)

        b.btnSalvar.isEnabled = false
        b.tvStatus.text = "Enviando nascimento..."
        Thread {
            val ok = postJson(url, token, body.toString())
            runOnUiThread {
                b.btnSalvar.isEnabled = true
                if (ok) {
                    toast("Nascimento salvo!")
                    b.etChipMae.setText(""); b.etChipFilho.setText(""); b.etPeso.setText("")
                    b.rgSexo.clearCheck()
                } else {
                    toast("Falha ao enviar. Tente de novo.")
                }
            }
        }.start()
    }

    private fun postJson(urlStr: String, token: String, json: String): Boolean {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"; connectTimeout = 15000; readTimeout = 15000; doOutput = true
                setRequestProperty("Content-Type", "application/json")
                if (token.isNotBlank()) setRequestProperty("Authorization", "Bearer $token")
            }
            conn.outputStream.use { it.write(json.toByteArray(Charsets.UTF_8)) }
            conn.responseCode in 200..299
        } catch (e: Exception) { false } finally { conn?.disconnect() }
    }

    private fun abrirConfig() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(48, 24, 48, 0) }
        val etUrl = EditText(this).apply {
            hint = "Endereço do sistema (https://...)"
            setText(prefs.getString("url", "")); inputType = InputType.TYPE_TEXT_VARIATION_URI }
        val etFazenda = EditText(this).apply {
            hint = "Fazenda"; setText(prefs.getString("fazenda", "")) }
        val etToken = EditText(this).apply {
            hint = "Token (opcional)"; setText(prefs.getString("token", "")) }
        val etChips = EditText(this).apply {
            hint = "Endereço da lista de chips (opcional)"
            setText(prefs.getString("chipsUrl", "")); inputType = InputType.TYPE_TEXT_VARIATION_URI }
        container.addView(etUrl); container.addView(etFazenda); container.addView(etToken); container.addView(etChips)
        AlertDialog.Builder(this)
            .setTitle("Configuração").setView(container)
            .setPositiveButton("Salvar") { _, _ ->
                prefs.edit()
                    .putString("url", etUrl.text.toString().trim())
                    .putString("fazenda", etFazenda.text.toString().trim())
                    .putString("token", etToken.text.toString().trim())
                    .putString("chipsUrl", etChips.text.toString().trim()).apply()
                toast("Configuração salva")
                baixarChips()
            }.setNegativeButton("Cancelar", null).show()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    override fun onDestroy() { super.onDestroy(); spp?.stop() }
}
