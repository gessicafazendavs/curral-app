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
import androidx.recyclerview.widget.LinearLayoutManager
import com.fazendavs.curral.databinding.ActivityIatfAplicacaoBinding
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@SuppressLint("MissingPermission")
class IatfAplicacaoActivity : AppCompatActivity() {

    private lateinit var b: ActivityIatfAplicacaoBinding
    private val animais = mutableListOf<IatfAplic>()
    private lateinit var adapter: IatfAplicadorAdapter

    private var btAdapter: BluetoothAdapter? = null
    private var spp: BtSpp? = null

    private var ultimoChip = ""
    private var ultimoChipMs = 0L
    private var chipPendente = ""
    private var horaInicioMs = 0L   // hormonio: hora do 1o animal (inicio da aplicacao)

    private val cal = Calendar.getInstance()
    private var tipo = "iatf_implante"
    private val prefs by lazy { getSharedPreferences("curral", Context.MODE_PRIVATE) }

    private val pedirPermissao = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { escolherDispositivo() }

    private val ligarBt = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { conectarFluxo() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityIatfAplicacaoBinding.inflate(layoutInflater)
        setContentView(b.root)

        adapter = IatfAplicadorAdapter(animais) { pos -> removerAnimal(pos) }
        b.rvAnimais.layoutManager = LinearLayoutManager(this)
        b.rvAnimais.adapter = adapter

        val bm = getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        btAdapter = bm?.adapter

        intent.getStringExtra("titulo")?.let { b.tvTitulo.text = it }
        tipo = intent.getStringExtra("tipo") ?: "iatf_implante"

        b.btnConectar.setOnClickListener { conectarFluxo() }
        b.btnConectar.backgroundTintList = ContextCompat.getColorStateList(this, R.color.vermelho)
        b.btnConectar.setTextColor(0xFFFFFFFF.toInt())
        b.btnConfig.setOnClickListener { abrirConfig() }
        b.btnData.setOnClickListener { escolherData() }
        b.btnSalvar.setOnClickListener { salvar() }
        b.btnSim.setOnClickListener { confirmar(true) }
        b.btnNao.setOnClickListener { confirmar(false) }
        b.btnChipManual.setOnClickListener {
            val c = b.etChipManual.text.toString().filter { it.isDigit() }
            if (c.length !in 14..16) { toast("CHIP INVÁLIDO (15 DÍGITOS)"); return@setOnClickListener }
            b.etChipManual.setText("")
            prepararAnimal(c)
        }

        // Numeracao automatica do lote (so no implante, que inicia um novo ciclo)
        if (tipo == "iatf_implante") {
            b.btnLoteAuto.visibility = android.view.View.VISIBLE
            b.btnLoteAuto.setOnClickListener {
                val n = proximoLoteAuto()
                b.etLote.setText(n)
                b.etLote.setSelection(n.length)
            }
        }

        atualizarData()
        atualizarTotais()
        b.tvStatus.text = "FAZENDA: ${Sync.fazenda(this)}"
        restaurarRascunho()
        b.etLote.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) { salvarRascunho() }
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, bb: Int, c: Int) {}
        })

        // Tenta conectar o bastao automaticamente
        spp = Bt.autoConectar(this, btAdapter, prefs, ::onLinha, ::onStatus)

        if (!Sync.temToken(this)) {
            AlertDialog.Builder(this)
                .setTitle("⚠ SINCRONIZAÇÃO NÃO CONFIGURADA")
                .setMessage("Antes de lançar neste celular, configure o Endereço, a Fazenda e o Token na engrenagem (⚙).\n\nSem isso, os lançamentos NÃO são enviados e podem se perder. O que você lançar fica salvo como rascunho até configurar e enviar.")
                .setPositiveButton("CONFIGURAR AGORA") { _, _ -> abrirConfig() }
                .setNegativeButton("DEPOIS", null)
                .setCancelable(false).show()
        }
    }

    private fun atualizarData() {
        b.btnData.text = SimpleDateFormat("dd/MM/yyyy", Locale("pt", "BR")).format(cal.time)
    }

    private fun escolherData() {
        DatePickerDialog(
            this,
            { _, y, m, d -> cal.set(y, m, d); atualizarData(); salvarRascunho() },
            cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    // ---------- Conexao ----------
    private fun conectarFluxo() {
        val ad = btAdapter
        if (ad == null) { toast("ESTE APARELHO NAO TEM BLUETOOTH"); return }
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
                .setTitle("NENHUM APARELHO PAREADO")
                .setMessage("Primeiro pareie o bastão no Bluetooth do celular, depois volte aqui.")
                .setPositiveButton("OK", null).show()
            return
        }
        val nomes = pareados.map { "${it.name ?: "?"}\n${it.address}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("ESCOLHA O BASTÃO")
            .setItems(nomes) { _, i ->
                prefs.edit().putString("bastaoAddr", pareados[i].address).apply()
                b.tvStatus.text = "CONECTANDO..."
                spp = BtSpp(ad, ::onLinha, ::onStatus)
                spp?.connect(pareados[i])
            }.show()
    }

    private fun onStatus(conectado: Boolean, msg: String) {
        b.tvStatus.text = msg
        b.tvStatus.setTextColor(
            ContextCompat.getColor(this, if (conectado) R.color.verde else R.color.vermelho))
        b.btnConectar.backgroundTintList =
            ContextCompat.getColorStateList(this, if (conectado) R.color.verde else R.color.vermelho)
        b.btnConectar.setTextColor(0xFFFFFFFF.toInt())
    }

    // ---------- Leitura do chip ----------
    private fun onLinha(linha: String) {
        val digitos = linha.filter { it.isDigit() }
        if (digitos.length !in 14..16) return
        val agora = System.currentTimeMillis()
        if (digitos == ultimoChip && agora - ultimoChipMs < 2000) return
        ultimoChip = digitos; ultimoChipMs = agora
        runOnUiThread { prepararAnimal(digitos) }
    }

    /** Chip lido/digitado: implante entra direto (todo animal recebe);
     *  hormonio/inseminacao abrem os botoes SIM/NAO pra confirmar cada animal. */
    private fun prepararAnimal(chip: String) {
        if (chipPendente.isNotEmpty()) { toast("CONFIRME O ANTERIOR: SIM OU NÃO"); return }
        if (animais.any { it.chip == chip }) { toast("CHIP JÁ LANÇADO"); return }
        // IATF so aceita chip ATIVO (ja cadastrado). Chip novo nao entra aqui.
        if (Chips.temLista(this) && !Chips.estaAtivo(this, chip)) { toast("CHIP NÃO REGISTRADO"); return }

        // Hormonio/Inseminacao: no 1o chip, puxa o mesmo lote do implante
        if (animais.isEmpty() && b.etLote.text.toString().isBlank() &&
            (tipo == "iatf_hormonio" || tipo == "iatf_inseminacao")) {
            val lp = IatfStore.lotePendente(this, tipo)
            if (lp.isNotBlank()) {
                b.etLote.setText(lp)
                toast("LOTE $lp (DO IMPLANTE)")
            }
        }

        if (tipo == "iatf_implante") {
            adicionarConfirmado(chip, true)   // implante: todo animal recebe
        } else {
            chipPendente = chip
            b.tvChipLido.text = "CHIP: $chip"
            b.painelConfirmar.visibility = android.view.View.VISIBLE
        }
        beep()
    }

    private fun confirmar(aplicado: Boolean) {
        val chip = chipPendente
        if (chip.isBlank()) return
        chipPendente = ""
        b.painelConfirmar.visibility = android.view.View.GONE
        b.tvChipLido.text = "CHIP:"
        adicionarConfirmado(chip, aplicado)
    }

    private fun adicionarConfirmado(chip: String, aplicado: Boolean) {
        if (horaInicioMs == 0L) horaInicioMs = System.currentTimeMillis()  // marca o inicio no 1o animal
        animais.add(IatfAplic(chip, aplicado))
        adapter.notifyItemInserted(animais.size - 1)
        b.rvAnimais.scrollToPosition(animais.size - 1)
        atualizarTotais()
        salvarRascunho()
    }

    private fun beep() {
        try { ToneGenerator(AudioManager.STREAM_MUSIC, 80)
            .startTone(ToneGenerator.TONE_PROP_BEEP, 150) } catch (_: Exception) {}
    }

    private fun removerAnimal(pos: Int) {
        if (pos < 0 || pos >= animais.size) return
        animais.removeAt(pos)
        adapter.notifyItemRemoved(pos)
        adapter.notifyItemRangeChanged(pos, animais.size - pos)
        atualizarTotais()
        salvarRascunho()
    }

    private fun atualizarTotais() {
        val total = animais.size
        val sim = animais.count { it.aplicado }
        val nao = total - sim
        b.tvTotalAnimais.text = "ANIMAIS: $total"
        b.tvSim.text = "SIM: $sim"
        b.tvNao.text = "NÃO: $nao"
    }

    // ---------- Salvar ----------
    private fun salvar() {
        if (animais.isEmpty()) { toast("NENHUM ANIMAL LANÇADO"); return }
        val lote = b.etLote.text.toString().trim()
        if (lote.isBlank()) { toast("DIGITE O NÚMERO DO LOTE"); return }
        if (!Sync.temToken(this)) { abrirConfig(); toast("CONFIGURE O TOKEN DE SINCRONIZAÇÃO"); return }

        val total = animais.size
        val sim = animais.count { it.aplicado }
        val nao = total - sim
        AlertDialog.Builder(this)
            .setTitle("ENVIAR")
            .setMessage("ENVIAR $total ANIMAIS?\nLOTE: $lote\nSIM: $sim\nNÃO: $nao")
            .setPositiveButton("ENVIAR") { _, _ -> enviar() }
            .setNegativeButton("NÃO", null).show()
    }

    private fun enviar() {
        val lote = b.etLote.text.toString().trim()
        val dataYmd = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.time)

        val total = animais.size
        val sim = animais.count { it.aplicado }
        val nao = total - sim

        val body = JSONObject()
        body.put("tipo", tipo)
        body.put("data", dataYmd)
        body.put("registradoEm", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(Date()))
        body.put("lote", lote)
        body.put("total", total)
        body.put("sim", sim)
        body.put("nao", nao)
        if (tipo == "iatf_hormonio") {
            val fmtH = SimpleDateFormat("HH:mm", Locale("pt", "BR"))
            val ini = if (horaInicioMs > 0L) horaInicioMs else System.currentTimeMillis()
            body.put("horaInicio", fmtH.format(Date(ini)))
            body.put("horaFim", fmtH.format(Date()))
        }
        val arr = JSONArray()
        for (a in animais) {
            val o = JSONObject()
            o.put("chip", a.chip)
            o.put("aplicado", a.aplicado)
            arr.put(o)
        }
        body.put("animais", arr)

        b.btnSalvar.isEnabled = false
        b.tvStatus.text = "GUARDANDO..."
        Sync.enviarOuGuardar(this, body, aoGuardar = {
            // v9.35: guardado no aparelho = ja vale aqui e a lista sai da tela na hora, mesmo se sair da tela antes da
            // resposta (nao fica rascunho de um lote que ja esta guardado, pra nao mandar em dobro)
            IatfStore.registrar(this, lote, tipo, dataYmd)  // cache local
            horaInicioMs = 0L   // zera pro proximo lote
            animais.clear(); adapter.notifyDataSetChanged(); atualizarTotais()
            limparRascunho()
            b.etLote.setText("")
            b.tvStatus.text = "GUARDADO. ENVIANDO..."
        }) { r ->
            if (isFinishing || isDestroyed) return@enviarOuGuardar
            b.btnSalvar.isEnabled = true
            if (r != Sync.Envio.ERRO) {
                val qtd = total
                val faz = Sync.fazenda(this)
                if (r == Sync.Envio.ENVIADO) {
                    b.tvStatus.text = "ENVIADO • FAZENDA: $faz"
                    Aviso.grande(this, "✔\nENVIADO E SALVO\n$qtd ANIMAIS\nFAZENDA: $faz")
                } else {
                    // v9.34: sem internet fica guardado no aparelho e vai sozinho depois
                    b.tvStatus.text = "GUARDADO NO TABLET. VAI ENVIAR SOZINHO"
                    Aviso.grande(this, "✔\nGUARDADO NO TABLET\n$qtd ANIMAIS\nVAI ENVIAR SOZINHO\nQUANDO TIVER INTERNET")
                }
                beep()
            } else {
                b.tvStatus.text = "NÃO CONSEGUI GUARDAR"
                toast("NÃO CONSEGUI GUARDAR. A LISTA CONTINUA NA TELA, TENTE DE NOVO.")
            }
        }
    }

    /** Proximo numero de lote: maior numero ja usado + 1, com 3 digitos (001, 002, ...). */
    private fun proximoLoteAuto(): String {
        val max = IatfStore.carregar(this).keys
            .mapNotNull { it.trim().toIntOrNull() }.maxOrNull() ?: 0
        return String.format(Locale.US, "%03d", max + 1)
    }

    private fun proximaAcaoMsg(lote: String): String {
        val linhas = IatfStore.alertas(this).filter { it.contains("LOTE $lote —") }
        return if (linhas.isEmpty()) "" else "\n\nPRÓXIMAS DATAS:\n" + linhas.joinToString("\n")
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

    // ---------- Rascunho: nunca perder a lista ----------
    private fun draftKey() = "draft_" + tipo

    private fun salvarRascunho() {
        try {
            val arr = JSONArray()
            for (a in animais) { arr.put(JSONObject().put("chip", a.chip).put("aplicado", a.aplicado)) }
            val o = JSONObject()
            o.put("lote", b.etLote.text.toString())
            o.put("dataMs", cal.timeInMillis)
            o.put("animais", arr)
            prefs.edit().putString(draftKey(), o.toString()).apply()
        } catch (_: Exception) {}
    }

    private fun limparRascunho() { prefs.edit().remove(draftKey()).apply() }

    private fun restaurarRascunho() {
        val txt = prefs.getString(draftKey(), "") ?: ""
        if (txt.isBlank()) return
        try {
            val o = JSONObject(txt)
            val arr = o.optJSONArray("animais") ?: JSONArray()
            val lote = o.optString("lote")
            if (arr.length() == 0 && lote.isBlank()) return
            if (lote.isNotBlank()) b.etLote.setText(lote)
            val ms = o.optLong("dataMs", 0L)
            if (ms > 0) { cal.timeInMillis = ms; atualizarData() }
            animais.clear()
            for (i in 0 until arr.length()) {
                val a = arr.getJSONObject(i)
                animais.add(IatfAplic(a.optString("chip"), a.optBoolean("aplicado")))
            }
            adapter.notifyDataSetChanged()
            atualizarTotais()
            if (animais.isNotEmpty()) toast("RASCUNHO RECUPERADO: ${animais.size} ANIMAIS")
        } catch (_: Exception) {}
    }

    override fun onPause() {
        super.onPause()
        if (animais.isNotEmpty() || b.etLote.text.toString().isNotBlank()) salvarRascunho()
    }

    override fun onBackPressed() {
        if (animais.isNotEmpty()) {
            AlertDialog.Builder(this)
                .setTitle("SAIR?")
                .setMessage("Você tem ${animais.size} animais ainda NÃO enviados.\n\nEles ficam salvos como rascunho e voltam quando você abrir esta tela de novo. Sair mesmo assim?")
                .setPositiveButton("SAIR") { _, _ -> finish() }
                .setNegativeButton("FICAR", null).show()
        } else super.onBackPressed()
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
            hint = "Token de sincronização"; setText(prefs.getString("token", "")) }
        container.addView(etUrl); container.addView(etFazenda); container.addView(etToken)
        AlertDialog.Builder(this)
            .setTitle("CONFIGURAÇÃO • v" + (packageManager.getPackageInfo(packageName, 0).versionName ?: "")).setView(container)
            .setPositiveButton("SALVAR") { _, _ ->
                prefs.edit()
                    .putString("url", etUrl.text.toString().trim())
                    .putString("fazenda", etFazenda.text.toString().trim())
                    .putString("token", etToken.text.toString().trim()).apply()
                b.tvStatus.text = "FAZENDA: ${Sync.fazenda(this)}"
                toast("CONFIGURAÇÃO SALVA • FAZENDA: ${Sync.fazenda(this)}")
            }.setNegativeButton("CANCELAR", null).show()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    override fun onDestroy() { super.onDestroy(); spp?.stop() }
}
