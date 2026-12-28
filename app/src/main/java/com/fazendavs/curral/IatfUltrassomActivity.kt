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
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.fazendavs.curral.databinding.ActivityIatfUltrassomBinding
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@SuppressLint("MissingPermission")
class IatfUltrassomActivity : AppCompatActivity() {

    private lateinit var b: ActivityIatfUltrassomBinding
    private val animais = mutableListOf<IatfAnimal>()
    private lateinit var adapter: IatfAdapter

    private var btAdapter: BluetoothAdapter? = null
    private var spp: BtSpp? = null

    private var ultimoChip = ""
    private var ultimoChipMs = 0L
    private var perguntando = false

    private val cal = Calendar.getInstance()
    private val prefs by lazy { getSharedPreferences("curral", Context.MODE_PRIVATE) }

    private val pedirPermissao = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { escolherDispositivo() }

    private val ligarBt = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { conectarFluxo() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityIatfUltrassomBinding.inflate(layoutInflater)
        setContentView(b.root)

        adapter = IatfAdapter(animais) { pos -> removerAnimal(pos) }
        b.rvAnimais.layoutManager = LinearLayoutManager(this)
        b.rvAnimais.adapter = adapter

        val bm = getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        btAdapter = bm?.adapter

        b.btnConectar.setOnClickListener { conectarFluxo() }
        b.btnConectar.backgroundTintList = ContextCompat.getColorStateList(this, R.color.vermelho)
        b.btnConectar.setTextColor(0xFFFFFFFF.toInt())
        b.btnConfig.setOnClickListener { abrirConfig() }
        b.btnData.setOnClickListener { escolherData() }
        b.btnSalvar.setOnClickListener { salvar() }
        b.btnChipManual.setOnClickListener { chipManual() }
        b.etChipManual.setOnEditorActionListener { _, _, _ -> chipManual(); true }
        // Pastos (prenhas / vazias): guarda e puxa pra plaquinha do aviso
        val prefsPasto = getSharedPreferences("curral", MODE_PRIVATE)
        b.etPastoPrenhas.setText(prefsPasto.getString("pastoPrenhas", "") ?: "")
        b.etPastoVazias.setText(prefsPasto.getString("pastoVazias", "") ?: "")

        atualizarData()
        atualizarTotais()

        // Tenta conectar o bastao automaticamente
        spp = Bt.autoConectar(this, btAdapter, prefs, ::onLinha, ::onStatus)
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

    // ---------- Conexao ----------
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

    // ---------- Leitura do chip ----------
    private fun onLinha(linha: String) {
        val digitos = linha.filter { it.isDigit() }
        if (digitos.length !in 14..16) return
        val agora = System.currentTimeMillis()
        if (digitos == ultimoChip && agora - ultimoChipMs < 2000) return
        ultimoChip = digitos; ultimoChipMs = agora
        runOnUiThread { perguntarResultado(digitos) }
    }

    // Chip digitado na mao: mesmo fluxo do bastao (pergunta prenha/vazia e confere historico).
    private fun chipManual() {
        val chip = b.etChipManual.text.toString().filter { it.isDigit() }
        if (chip.isBlank()) { toast("DIGITE O CHIP"); return }
        b.etChipManual.setText("")
        perguntarResultado(chip)
    }

    private fun perguntarResultado(chip: String) {
        if (perguntando) return
        if (animais.any { it.chip == chip }) { toast("CHIP JÁ LANÇADO"); return }
        // Ultrassom (IATF) so aceita chip ATIVO (ja cadastrado).
        if (Chips.temLista(this) && !Chips.estaAtivo(this, chip)) { toast("CHIP NÃO REGISTRADO"); return }
        perguntando = true
        AlertDialog.Builder(this)
            .setTitle(chip)
            .setMessage("ESTE ANIMAL ESTÁ PRENHA OU VAZIA?")
            .setCancelable(false)
            .setPositiveButton("PRENHA") { _, _ -> adicionar(chip, true) }
            .setNegativeButton("VAZIA") { _, _ -> adicionar(chip, false); checarDescarte(chip) }
            .setNeutralButton("CANCELAR", null)
            .setOnDismissListener { perguntando = false }
            .show()
    }

    private fun adicionar(chip: String, prenha: Boolean) {
        animais.add(IatfAnimal(chip, prenha))
        adapter.notifyItemInserted(animais.size - 1)
        b.rvAnimais.scrollToPosition(animais.size - 1)
        atualizarTotais()
        beep()
        // Resultado com a mesma plaquinha do relatorio (VS NN). Sem pasto: so o aviso grande.
        val pp = b.etPastoPrenhas.text.toString().trim()
        val pv = b.etPastoVazias.text.toString().trim()
        if (prenha) { if (pp.isNotBlank()) Aviso.plaquinhaPasto(this, "PRENHA", pp, "#2E7D32") else Aviso.grande(this, "PRENHA") }
        else { if (pv.isNotBlank()) Aviso.plaquinhaPasto(this, "VAZIA", pv, "#D32F2F") else Aviso.alerta(this, "VAZIA") }
    }

    override fun onPause() {
        super.onPause()
        getSharedPreferences("curral", MODE_PRIVATE).edit()
            .putString("pastoPrenhas", b.etPastoPrenhas.text.toString().trim())
            .putString("pastoVazias", b.etPastoVazias.text.toString().trim())
            .apply()
    }

    /** Vazia: puxa o historico do chip (ultimos 9 meses). Se der 3x, pede pra descartar. */
    private fun checarDescarte(chip: String) {
        if (!Sync.temToken(this)) return
        Sync.vaziasDoChip(this, chip, 9) { nAnt ->
            if (nAnt < 0) return@vaziasDoChip   // offline/falhou: nao atrapalha
            val total = nAnt + 1                // inclui a vazia de agora
            if (total >= 3) {
                AlertDialog.Builder(this)
                    .setTitle("⚠ DESCARTAR")
                    .setMessage(
                        "CHIP $chip\n\n" +
                        "ESTA VACA DEU VAZIA $total VEZES NOS ÚLTIMOS 9 MESES.\n\n" +
                        "RECOMENDADO DESCARTAR ESTE ANIMAL."
                    )
                    .setPositiveButton("OK", null)
                    .show()
            } else {
                toast("${total}ª VAZIA NOS ÚLTIMOS 9 MESES")
            }
        }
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
    }

    // ---------- Totais ----------
    private fun pct(v: Double) = String.format(Locale("pt", "BR"), "%.1f%%", v)

    private fun atualizarTotais() {
        val total = animais.size
        val prenhas = animais.count { it.prenha }
        val vazias = total - prenhas
        val pp = if (total > 0) prenhas * 100.0 / total else 0.0
        val pv = if (total > 0) vazias * 100.0 / total else 0.0
        b.tvTotalAnimais.text = "ANIMAIS: $total"
        b.tvPrenhas.text = "PRENHAS: $prenhas  (${pct(pp)})"
        b.tvVazias.text = "VAZIAS: $vazias  (${pct(pv)})"
    }

    // ---------- Salvar ----------
    private fun salvar() {
        if (animais.isEmpty()) { toast("NENHUM ANIMAL LANÇADO"); return }
        val lote = b.etLote.text.toString().trim()
        if (lote.isBlank()) { toast("DIGITE O NÚMERO DO LOTE"); return }
        if (!Sync.temToken(this)) { abrirConfig(); toast("CONFIGURE O TOKEN DE SINCRONIZAÇÃO"); return }

        val total = animais.size
        val prenhas = animais.count { it.prenha }
        val vazias = total - prenhas
        AlertDialog.Builder(this)
            .setTitle("ENVIAR ULTRASSOM")
            .setMessage("ENVIAR $total ANIMAIS?\nLOTE: $lote\nPRENHAS: $prenhas\nVAZIAS: $vazias")
            .setPositiveButton("ENVIAR") { _, _ -> enviar() }
            .setNegativeButton("NÃO", null).show()
    }

    private fun enviar() {
        val lote = b.etLote.text.toString().trim()
        val dataYmd = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.time)

        val total = animais.size
        val prenhas = animais.count { it.prenha }
        val vazias = total - prenhas

        val body = JSONObject()
        body.put("tipo", "iatf_ultrassom")
        body.put("data", dataYmd)
        body.put("registradoEm", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(Date()))
        body.put("lote", lote)
        body.put("total", total)
        body.put("prenhas", prenhas)
        body.put("vazias", vazias)
        val arr = JSONArray()
        for (a in animais) {
            val o = JSONObject()
            o.put("chip", a.chip)
            o.put("resultado", if (a.prenha) "prenha" else "vazia")
            arr.put(o)
        }
        body.put("animais", arr)

        b.btnSalvar.isEnabled = false
        b.tvStatus.text = "GUARDANDO ULTRASSOM..."
        Sync.enviarOuGuardar(this, body, aoGuardar = {
            // v9.35: guardado no aparelho = ja vale aqui, mesmo se sair da tela antes da resposta
            IatfStore.registrar(this, lote, "iatf_ultrassom", dataYmd)  // cache local
            b.tvStatus.text = "GUARDADO. ENVIANDO..."
        }) { r ->
            if (isFinishing || isDestroyed) return@enviarOuGuardar
            b.btnSalvar.isEnabled = true
            if (r != Sync.Envio.ERRO) {
                // sem internet fica guardado no aparelho e vai sozinho depois
                mostrarResumoEFinalizar(lote, total, prenhas, vazias, r == Sync.Envio.ENVIADO)
            } else {
                b.tvStatus.text = "NÃO CONSEGUI GUARDAR"
                toast("NÃO CONSEGUI GUARDAR. A LISTA CONTINUA NA TELA, TENTE DE NOVO.")
            }
        }
    }

    private fun mostrarResumoEFinalizar(lote: String, total: Int, prenhas: Int, vazias: Int, enviado: Boolean) {
        val pp = if (total > 0) prenhas * 100.0 / total else 0.0
        val pv = if (total > 0) vazias * 100.0 / total else 0.0
        val parto = IatfStore.janelaParto(this, lote)
        val dp = resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(24), px(20), px(24), px(8))
        }
        root.addView(TextView(this).apply {
            textSize = 16f
            text = "LOTE: $lote\nTOTAL DE ANIMAIS: $total\n\n" +
                "PRENHAS: $prenhas  (${pct(pp)})\nVAZIAS: $vazias  (${pct(pv)})"
        })
        if (parto != null) {
            val pasto = parto.second.split("/").getOrNull(1) ?: ""
            root.addView(TextView(this).apply {
                textSize = 15f; setPadding(0, px(16), 0, 0)
                text = "ESTE LOTE VAI PARIR DE\n${parto.first} A ${parto.second}"
            })
            root.addView(TextView(this).apply {
                textSize = 14f; setTextColor(Color.parseColor("#555555")); setPadding(0, px(12), 0, px(8))
                text = "LEVAR PRO PASTO (as prenhas):"
            })
            root.addView(TextView(this).apply {
                text = "VS $pasto"; textSize = 28f; setTypeface(typeface, Typeface.BOLD)
                setTextColor(Color.WHITE); gravity = Gravity.CENTER
                setPadding(px(22), px(12), px(22), px(12))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#2E7D32")); cornerRadius = px(10).toFloat()
                    setStroke(px(3), Color.parseColor("#0A3D23"))
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
                )
            })
        } else {
            root.addView(TextView(this).apply {
                textSize = 14f; setPadding(0, px(16), 0, 0)
                text = "(parto: sem data de inseminação deste lote neste aparelho)"
            })
        }
        if (!enviado) {
            root.addView(TextView(this).apply {
                textSize = 15f; setTypeface(typeface, Typeface.BOLD)
                setTextColor(Color.parseColor("#EF6C00")); setPadding(0, px(14), 0, 0)
                text = "VAI ENVIAR SOZINHO QUANDO TIVER INTERNET."
            })
        }
        AlertDialog.Builder(this)
            .setTitle(if (enviado) "ULTRASSOM ENVIADO!" else "ULTRASSOM GUARDADO NO TABLET")
            .setView(root)
            .setPositiveButton("OK") { _, _ ->
                animais.clear(); adapter.notifyDataSetChanged(); atualizarTotais()
                b.etLote.setText("")
                b.tvStatus.text = if (enviado) "ENVIADO. PRONTO PRO PRÓXIMO LOTE." else "GUARDADO NO TABLET. PRONTO PRO PRÓXIMO LOTE."
            }
            .setCancelable(false)
            .show()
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
            hint = "Token de sincronização"; setText(prefs.getString("token", "")) }
        container.addView(etUrl); container.addView(etFazenda); container.addView(etToken)
        AlertDialog.Builder(this)
            .setTitle("Configuração • v" + (packageManager.getPackageInfo(packageName, 0).versionName ?: "")).setView(container)
            .setPositiveButton("Salvar") { _, _ ->
                prefs.edit()
                    .putString("url", etUrl.text.toString().trim())
                    .putString("fazenda", etFazenda.text.toString().trim())
                    .putString("token", etToken.text.toString().trim()).apply()
                toast("Configuração salva")
            }.setNegativeButton("Cancelar", null).show()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    override fun onDestroy() { super.onDestroy(); spp?.stop() }
}
