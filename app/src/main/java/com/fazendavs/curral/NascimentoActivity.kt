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
import com.fazendavs.curral.databinding.ActivityNascimentoBinding
import org.json.JSONArray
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

    private val nascimentos = mutableListOf<NascimentoItem>()
    private lateinit var adapter: NascimentoAdapter
    private var maePulada = false
    private var observacao = ""
    private var racaSel = ""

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

        adapter = NascimentoAdapter(nascimentos) { pos -> removerNascimento(pos) }
        b.rvNascimentos.layoutManager = LinearLayoutManager(this)
        b.rvNascimentos.adapter = adapter

        b.btnConectar.setOnClickListener { conectarFluxo() }
        b.btnConectar.backgroundTintList = ContextCompat.getColorStateList(this, R.color.vermelho)
        b.btnConectar.setTextColor(0xFFFFFFFF.toInt())
        b.btnConfig.setOnClickListener { abrirConfig() }
        b.btnData.setOnClickListener { escolherData() }
        b.etCodigo.setText(Lote.proximo(this))

        // Raça do bezerro: selecionada dos cadastros do painel
        Cadastros.atualizar(this)
        b.btnRaca.setOnClickListener {
            val nomes = Cadastros.lista(this, "RAÇA")
            if (nomes.isEmpty()) { toast("Nenhuma raça cadastrada (cadastre no painel do Curral)"); return@setOnClickListener }
            val arr = nomes.toTypedArray()
            androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Raça")
                .setItems(arr) { _, i -> racaSel = arr[i]; b.btnRaca.text = "RAÇA: " + racaSel }
                .setNegativeButton("Fechar", null)
                .show()
        }
        b.btnConfirmar.setOnClickListener { confirmar() }
        b.btnSalvar.setOnClickListener { salvarLote() }
        b.btnPularMae.setOnClickListener {
            maePulada = true
            b.etChipMae.setText("")
            b.tvStatus.text = "MÃE SEM CHIP (pulada)"
            b.tvStatus.setTextColor(ContextCompat.getColor(this, R.color.verdeEscuro))
        }

        atualizarData()
        atualizarContador()
        carregarChipsLocal()
        atualizarChipsInfo()
        baixarChips()

        // Tenta conectar o bastao automaticamente
        spp = Bt.autoConectar(this, btAdapter, prefs, ::onLinha, ::onStatus)
    }

    private fun atualizarContador() {
        b.tvContador.text = "NASCIMENTOS: ${nascimentos.size}"
        var total = 0.0; var n = 0
        for (x in nascimentos) {
            val p = x.peso.replace(",", ".").toDoubleOrNull()
            if (p != null && p > 0) { total += p; n++ }
        }
        val media = if (n > 0) total / n else 0.0
        val fmt = { v: Double -> if (v == Math.floor(v)) v.toLong().toString() else String.format(Locale("pt", "BR"), "%.1f", v) }
        b.tvPesoResumo.text = "PESO TOTAL: ${fmt(total)} kg   •   MÉDIO: ${fmt(media)} kg"
    }

    private fun removerNascimento(pos: Int) {
        if (pos < 0 || pos >= nascimentos.size) return
        nascimentos.removeAt(pos)
        adapter.notifyItemRemoved(pos)
        adapter.notifyItemRangeChanged(pos, nascimentos.size - pos)
        atualizarContador()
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
        Chips.atualizar(this) { novos ->
            runOnUiThread {
                chipsCadastrados.clear(); chipsCadastrados.addAll(novos); atualizarChipsInfo()
            }
        }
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
                prefs.edit().putString("bastaoAddr", pareados[i].address).apply()
                b.tvStatus.text = "Conectando..."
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

    private fun onLinha(linha: String) {
        val digitos = linha.filter { it.isDigit() }
        if (digitos.length !in 14..16) return
        val agora = System.currentTimeMillis()
        if (digitos == ultimoChip && agora - ultimoChipMs < 1500) return
        ultimoChip = digitos; ultimoChipMs = agora

        when {
            chipsCadastrados.contains(digitos) -> {   // ja registrado = MAE (nunca filho)
                b.etChipMae.setText(digitos)
                maePulada = false
                b.tvStatus.text = "CHIP REGISTRADO → MÃE"
                b.tvStatus.setTextColor(ContextCompat.getColor(this, R.color.verde))
            }
            chipsCadastrados.isNotEmpty() -> {          // nao registrado = FILHO (chip novo ou que deu saida)
                b.etChipFilho.setText(digitos)
                b.tvStatus.text = "CHIP NOVO → FILHO"
                b.tvStatus.setTextColor(ContextCompat.getColor(this, R.color.verde))
            }
            b.etChipMae.text.isBlank() -> b.etChipMae.setText(digitos)   // lista nao carregada: mae primeiro
            else -> b.etChipFilho.setText(digitos)
        }
        beep()
    }

    private fun beep() {
        try { ToneGenerator(AudioManager.STREAM_MUSIC, 80)
            .startTone(ToneGenerator.TONE_PROP_BEEP, 150) } catch (_: Exception) {}
    }

    // ---------- Confirmar bezerro (OK) e salvar o lote no final ----------
    private fun confirmar() {
        val chipMae = b.etChipMae.text.toString().trim()
        val chipFilho = b.etChipFilho.text.toString().trim()
        val peso = b.etPeso.text.toString().trim()
        val sexo = when {
            b.rbMacho.isChecked -> "macho"
            b.rbFemea.isChecked -> "femea"
            else -> ""
        }
        if (chipMae.isBlank() && !maePulada) { toast("Leia o chip da mãe ou toque PULAR"); return }
        if (chipFilho.isBlank()) { toast("Leia o chip do filho"); return }
        // O FILHO só pode ser chip novo (ou que já deu saída). Chip registrado NÃO pode ser filho.
        if (chipsCadastrados.isNotEmpty() && chipsCadastrados.contains(chipFilho)) {
            toast("⚠ CHIP DO FILHO JÁ REGISTRADO — use um chip novo"); return
        }
        if (chipMae.isNotBlank() && chipMae == chipFilho) { toast("Mãe e filho não podem ter o mesmo chip"); return }
        if ((peso.replace(",", ".").toDoubleOrNull() ?: 0.0) <= 0.0) { toast("Digite o peso do bezerro"); return }
        if (sexo.isBlank()) { toast("Selecione Macho ou Fêmea"); return }
        if (nascimentos.any { it.chipFilho == chipFilho }) { toast("Esse filho já está no lote"); return }

        nascimentos.add(NascimentoItem(chipMae, chipFilho, peso.replace(",", "."), sexo))
        adapter.notifyItemInserted(nascimentos.size - 1)
        b.rvNascimentos.scrollToPosition(nascimentos.size - 1)
        atualizarContador()
        beep()

        // Limpa os campos pro proximo bezerro
        maePulada = false
        b.etChipMae.setText(""); b.etChipFilho.setText(""); b.etPeso.setText("")
        b.rgSexo.clearCheck()
    }

    private fun salvarLote() {
        if (nascimentos.isEmpty()) { toast("NENHUM NASCIMENTO NO LOTE"); return }
        if (!Sync.temToken(this)) { abrirConfig(); toast("CONFIGURE O TOKEN DE SINCRONIZAÇÃO"); return }

        val et = android.widget.EditText(this)
        et.hint = "Observação (opcional)"
        et.setText(observacao)
        val dp = resources.displayMetrics.density
        val mg = (16 * dp).toInt()
        val cont = android.widget.FrameLayout(this)
        cont.setPadding(mg, (8 * dp).toInt(), mg, 0)
        cont.addView(et)
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Salvar lote")
            .setMessage("Salvar ${nascimentos.size} nascimento(s)?")
            .setView(cont)
            .setPositiveButton("Salvar") { _, _ -> observacao = et.text.toString().trim(); enviarNascimento() }
            .setNegativeButton("Não", null).show()
    }

    private fun enviarNascimento() {
        val body = JSONObject()
        body.put("tipo", "nascimento")
        body.put("data", SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.time))
        body.put("registradoEm", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(Date()))
        body.put("gerarEntradaFilho", true)
        val codigoLote = b.etCodigo.text.toString().trim()
        if (codigoLote.isNotBlank()) body.put("codigo", codigoLote)
        if (observacao.isNotBlank()) body.put("observacao", observacao)
        val resp = Session.nome(this)
        if (resp.isNotBlank()) body.put("responsavel", resp)
        if (racaSel.isNotBlank()) body.put("raca", racaSel)
        val arr = JSONArray()
        for (n in nascimentos) {
            val o = JSONObject()
            o.put("chipMae", n.chipMae)
            o.put("chipFilho", n.chipFilho)
            o.put("chip", n.chipFilho)  // o filho entra como animal novo
            o.put("peso", n.peso.toDoubleOrNull() ?: 0.0)
            o.put("sexo", n.sexo)
            arr.put(o)
        }
        body.put("animais", arr)

        val filhos = nascimentos.map { it.chipFilho }

        b.btnSalvar.isEnabled = false
        b.tvStatus.text = "GUARDANDO O LOTE..."
        var qtd = 0
        Sync.enviarOuGuardar(this, body, aoGuardar = {
            // v9.35: assim que o lote esta guardado no aparelho ele ja vale aqui, mesmo se sair da tela antes da resposta.
            // Os filhos viram cadastrados JA no aparelho (nao podem virar nascimento/entrada de novo)
            Chips.adicionarLocal(this, filhos)
            chipsCadastrados.addAll(filhos)
            qtd = nascimentos.size
            nascimentos.clear(); adapter.notifyDataSetChanged(); atualizarContador()
            Lote.usado(this, codigoLote)
            b.etCodigo.setText(Lote.proximo(this))
            b.tvStatus.text = "LOTE GUARDADO. ENVIANDO..."
        }) { r ->
            if (isFinishing || isDestroyed) return@enviarOuGuardar
            b.btnSalvar.isEnabled = true
            if (r != Sync.Envio.ERRO) {
                if (r == Sync.Envio.ENVIADO) {
                    b.tvStatus.text = "ENVIADO E SALVO"
                    Aviso.grande(this, "✔\nENVIADO E SALVO\n$qtd NASCIMENTOS")
                } else {
                    // v9.34: sem internet o lote fica guardado no aparelho e vai sozinho depois
                    b.tvStatus.text = "GUARDADO NO TABLET. VAI ENVIAR SOZINHO"
                    Aviso.grande(this, "✔\nGUARDADO NO TABLET\n$qtd NASCIMENTOS\nVAI ENVIAR SOZINHO\nQUANDO TIVER INTERNET")
                }
                beep()
                // fecha a tela (so se nao comecaram outro lote enquanto esperava a resposta)
                b.root.postDelayed({ if (!isFinishing && nascimentos.isEmpty()) finish() }, if (r == Sync.Envio.ENVIADO) 1900L else 3200L)
            } else {
                b.tvStatus.text = "NÃO CONSEGUI GUARDAR"
                toast("Não consegui guardar o lote. Ele continua na tela, tente de novo.")
            }
        }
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
            .setTitle("Configuração • v" + (packageManager.getPackageInfo(packageName, 0).versionName ?: "")).setView(container)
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

    override fun onResume() {
        super.onResume()
        // Recarrega os chips cadastrados do cache (pega entradas feitas agora)
        carregarChipsLocal()
        atualizarChipsInfo()
    }

    override fun onDestroy() { super.onDestroy(); spp?.stop() }
}
