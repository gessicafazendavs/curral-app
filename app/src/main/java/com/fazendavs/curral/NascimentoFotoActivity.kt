package com.fazendavs.curral

import android.app.DatePickerDialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.AudioManager
import android.media.ExifInterface
import android.media.ToneGenerator
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.fazendavs.curral.databinding.ActivityNascimentoFotoBinding
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

/** Um bezerro do lote: os arquivos das fotos (chip do bezerro e, se tiver, chip da mae), o peso e o sexo. */
data class NascFotoItem(val fotoChip: String, val fotoMae: String, val peso: String, val sexo: String)

class NascFotoAdapter(
    private val itens: MutableList<NascFotoItem>,
    private val onRemover: (Int) -> Unit
) : RecyclerView.Adapter<NascFotoAdapter.VH>() {
    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val tvOrdem: TextView = v.findViewById(R.id.tvOrdem)
        val tvInfo: TextView = v.findViewById(R.id.tvInfo)
        val btnRemover: Button = v.findViewById(R.id.btnRemover)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(LayoutInflater.from(parent.context).inflate(R.layout.item_nascimento, parent, false))

    override fun getItemCount() = itens.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val n = itens[position]
        holder.tvOrdem.text = (position + 1).toString()
        holder.tvInfo.text = "FOTO DO FILHO ✓ • MÃE: " + (if (n.fotoMae.isBlank()) "sem foto" else "FOTO ✓") + " • ${n.peso}kg • ${n.sexo.uppercase()}"
        holder.btnRemover.setOnClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) onRemover(pos)
        }
    }
}

/**
 * NASCIMENTO COM FOTO (v9.40). A mesma tela do NASCIMENTO, sem o bastao: no lugar do chip lido, a FOTO do chip
 * (o numero escrito no brinco). Funciona sem internet: o lote fica guardado no aparelho e vai sozinho quando tiver
 * sinal. No computador a pessoa confere a foto, digita o numero e da a entrada como nascimento.
 *
 * O que esta na tela (lote aberto, fotos batidas) fica guardado como rascunho no aparelho a cada mudanca: se o
 * Android fechar a tela enquanto a camera esta aberta, ou a pessoa sair sem salvar, nada se perde.
 */
class NascimentoFotoActivity : AppCompatActivity() {

    private lateinit var b: ActivityNascimentoFotoBinding
    private val cal = Calendar.getInstance()
    private val itens = mutableListOf<NascFotoItem>()
    private lateinit var adapter: NascFotoAdapter
    private var observacao = ""
    private var racaSel = ""
    private var fotoFilho = ""      // arquivo (ja diminuido) da foto do chip do bezerro que esta sendo lancado
    private var fotoMae = ""        // arquivo da foto do chip da mae (opcional)
    private var alvo = ""           // "filho" ou "mae": de quem e a foto que a camera esta batendo
    private var arquivoBruto = ""   // arquivo temporario onde a camera grava a foto inteira
    private var enviando = false
    private val meusEnvios = ArrayList<String>()

    private val prefs by lazy { getSharedPreferences("curral", Context.MODE_PRIVATE) }
    private val rasc by lazy { getSharedPreferences("nasc_foto_rascunho", Context.MODE_PRIVATE) }

    private val tirarFoto = registerForActivityResult(ActivityResultContracts.TakePicture()) { ok -> aoVoltarDaCamera(ok) }
    private val ouvinteFila: () -> Unit = { atualizarEnvios() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityNascimentoFotoBinding.inflate(layoutInflater)
        setContentView(b.root)

        adapter = NascFotoAdapter(itens) { pos -> removerNascimento(pos) }
        b.rvNascimentos.layoutManager = LinearLayoutManager(this)
        b.rvNascimentos.adapter = adapter

        b.btnConfig.setOnClickListener { abrirConfig() }
        b.btnData.setOnClickListener { escolherData() }
        b.etCodigo.setText(Lote.proximo(this))
        b.tvEnvios.setOnClickListener { mostrarEnvios() }

        Cadastros.atualizar(this)
        b.btnRaca.setOnClickListener {
            val nomes = Cadastros.lista(this, "RAÇA")
            if (nomes.isEmpty()) { toast("Nenhuma raça cadastrada (cadastre no painel do Curral)"); return@setOnClickListener }
            val arr = nomes.toTypedArray()
            AlertDialog.Builder(this)
                .setTitle("Raça")
                .setItems(arr) { _, i -> racaSel = arr[i]; b.btnRaca.text = "RAÇA: " + racaSel; salvarRascunho() }
                .setNegativeButton("Fechar", null)
                .show()
        }
        b.btnFotoFilho.setOnClickListener { abrirCamera("filho") }
        b.btnFotoMae.setOnClickListener { abrirCamera("mae") }
        b.btnTirarFilho.setOnClickListener { apagarFoto(fotoFilho); fotoFilho = ""; mostrarFotos(); salvarRascunho() }
        b.btnTirarMae.setOnClickListener { apagarFoto(fotoMae); fotoMae = ""; mostrarFotos(); salvarRascunho() }
        b.btnConfirmar.setOnClickListener { confirmar() }
        b.btnSalvar.setOnClickListener { salvarLote() }

        carregarRascunho()
        // tela aberta do zero (nao e a volta da camera): uma foto que ficou pela metade numa vez anterior nao vale mais
        if (savedInstanceState == null && arquivoBruto.isNotBlank()) {
            try { File(arquivoBruto).delete() } catch (_: Exception) { }
            alvo = ""; arquivoBruto = ""
            salvarRascunho()
        }
        atualizarData()
        atualizarContador()
        mostrarFotos()
        atualizarEnvios()
        Fila.iniciar(this)
    }

    override fun onResume() {
        super.onResume()
        Fila.ouvir(ouvinteFila)
        atualizarEnvios()
        if (Fila.quantos(this) > 0) Fila.enviarPendentes(this) { atualizarEnvios() }
    }

    override fun onPause() {
        super.onPause()
        Fila.parar(ouvinteFila)
        try { salvarRascunho() } catch (_: Exception) { }
    }

    // ---------- o que ja foi enviado e o que esta esperando sinal ----------
    private fun atualizarEnvios() {
        if (isFinishing || isDestroyed) return
        val esperando = FotoNasc.esperando(this)
        val enviados = FotoNasc.enviados(this)
        b.tvEnvios.text = "ESPERANDO SINAL: $esperando  •  ENVIADOS: $enviados\nTOQUE AQUI PARA VER"
        b.tvEnvios.setBackgroundColor(if (esperando > 0) 0xFFEF6C00.toInt() else 0xFF546E7A.toInt())
    }

    private fun mostrarEnvios() {
        val lista = FotoNasc.lista(this)
        if (lista.isEmpty()) { toast("NENHUM NASCIMENTO COM FOTO LANÇADO NESTE APARELHO"); return }
        val quando = SimpleDateFormat("dd/MM HH:mm", Locale("pt", "BR"))
        val sb = StringBuilder()
        val esperando = lista.filter { it.optLong("enviado", 0L) <= 0L }
        val enviados = lista.filter { it.optLong("enviado", 0L) > 0L }
        fun linha(o: JSONObject): String {
            val d = o.optString("data").split("-").reversed().joinToString("/")
            val p = o.optDouble("peso", 0.0)
            val peso = if (p == Math.floor(p)) p.toLong().toString() else p.toString().replace(".", ",")
            return "LOTE " + o.optString("codigo").ifBlank { "—" } + " • $d • " + o.optString("sexo").uppercase() + " • $peso kg"
        }
        sb.append("ESPERANDO SINAL: ${esperando.size}\n")
        for (o in esperando) sb.append("• ").append(linha(o)).append("\n")
        if (esperando.isNotEmpty()) {
            sb.append("VÃO SOZINHOS QUANDO TIVER SINAL.")
            val erro = Fila.ultimoErro
            if (erro.isNotBlank()) sb.append(" ÚLTIMA TENTATIVA: $erro")
            sb.append("\n")
        }
        sb.append("\nENVIADOS: ${enviados.size}\n")
        for (o in enviados.take(60)) sb.append("✓ ").append(linha(o)).append(" — ENVIADO ").append(quando.format(Date(o.optLong("enviado")))).append("\n")
        val dlg = AlertDialog.Builder(this)
            .setTitle("NASCIMENTOS COM FOTO")
            .setMessage(sb.toString().trim())
            .setNegativeButton("FECHAR", null)
        if (esperando.isNotEmpty()) dlg.setPositiveButton("ENVIAR AGORA") { _, _ ->
            toast("ENVIANDO...")
            Fila.enviarPendentes(this) {
                if (isFinishing || isDestroyed) return@enviarPendentes
                atualizarEnvios()
                val faltam = FotoNasc.esperando(this)
                Toast.makeText(this, if (faltam == 0) "TUDO ENVIADO ✓" else "AINDA NÃO FOI: " + Fila.ultimoErro.ifBlank { "SEM INTERNET" }, Toast.LENGTH_LONG).show()
            }
        }
        dlg.show()
    }

    // ---------- rascunho: o que esta na tela fica guardado no aparelho ----------
    private fun salvarRascunho() {
        try {
            val o = JSONObject()
            o.put("data", cal.timeInMillis)
            o.put("codigo", b.etCodigo.text.toString())
            o.put("raca", racaSel)
            o.put("fotoFilho", fotoFilho); o.put("fotoMae", fotoMae)
            o.put("peso", b.etPeso.text.toString())
            o.put("sexo", if (b.rbMacho.isChecked) "macho" else if (b.rbFemea.isChecked) "femea" else "")
            o.put("alvo", alvo); o.put("arquivoBruto", arquivoBruto)
            val arr = JSONArray()
            for (n in itens) arr.put(JSONObject().put("fotoChip", n.fotoChip).put("fotoMae", n.fotoMae).put("peso", n.peso).put("sexo", n.sexo))
            o.put("itens", arr)
            rasc.edit().putString("rascunho", o.toString()).commit()
        } catch (_: Exception) { }
    }

    private fun limparRascunho() { try { rasc.edit().remove("rascunho").commit() } catch (_: Exception) { } }

    private fun carregarRascunho() {
        try {
            val txt = rasc.getString("rascunho", "") ?: ""
            if (txt.isBlank()) return
            val o = JSONObject(txt)
            val existe = { nome: String -> nome.isNotBlank() && FotoNasc.arquivo(this, nome).isFile }
            val arr = o.optJSONArray("itens") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val x = arr.optJSONObject(i) ?: continue
                val fc = x.optString("fotoChip")
                if (!existe(fc)) continue
                val fm = x.optString("fotoMae")
                itens.add(NascFotoItem(fc, if (existe(fm)) fm else "", x.optString("peso"), x.optString("sexo")))
            }
            fotoFilho = o.optString("fotoFilho").let { if (existe(it)) it else "" }
            fotoMae = o.optString("fotoMae").let { if (existe(it)) it else "" }
            alvo = o.optString("alvo"); arquivoBruto = o.optString("arquivoBruto")
            val temAlgo = itens.isNotEmpty() || fotoFilho.isNotBlank() || fotoMae.isNotBlank() || arquivoBruto.isNotBlank()
            if (!temAlgo) { limparRascunho(); return }
            // so continua o lote que estava aberto: data, codigo e raca dele
            val quando = o.optLong("data", 0L); if (quando > 0L) cal.timeInMillis = quando
            val cod = o.optString("codigo"); if (cod.isNotBlank()) b.etCodigo.setText(cod)
            racaSel = o.optString("raca"); if (racaSel.isNotBlank()) b.btnRaca.text = "RAÇA: " + racaSel
            b.etPeso.setText(o.optString("peso"))
            when (o.optString("sexo")) { "macho" -> b.rbMacho.isChecked = true; "femea" -> b.rbFemea.isChecked = true }
            adapter.notifyDataSetChanged()
            if (itens.isNotEmpty()) status("CONTINUANDO O LOTE QUE ESTAVA ABERTO (${itens.size})", true)
        } catch (_: Exception) { }
    }

    // ---------- foto ----------
    private fun abrirCamera(qual: String) {
        if (enviando) return
        try {
            val bruto = File(cacheDir, "nascfoto_" + UUID.randomUUID().toString() + ".jpg")
            alvo = qual; arquivoBruto = bruto.absolutePath
            salvarRascunho()   // antes de abrir a camera: se o Android fechar esta tela, a volta sabe de quem e a foto
            val uri: Uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", bruto)
            tirarFoto.launch(uri)
        } catch (e: Exception) {
            alvo = ""; arquivoBruto = ""
            toast("NÃO CONSEGUI ABRIR A CÂMERA DESTE APARELHO")
        }
    }

    private fun aoVoltarDaCamera(ok: Boolean) {
        val bruto = if (arquivoBruto.isNotBlank()) File(arquivoBruto) else null
        val qual = alvo
        alvo = ""; arquivoBruto = ""
        if (!ok || bruto == null || !bruto.isFile || bruto.length() <= 0L) {
            try { bruto?.delete() } catch (_: Exception) { }
            salvarRascunho()
            return   // a pessoa fechou a camera sem bater a foto
        }
        status("GUARDANDO A FOTO...", true)
        val nome = "nf_" + UUID.randomUUID().toString() + ".jpg"
        val destino = FotoNasc.arquivo(this, nome)
        Thread {
            val deu = diminuir(bruto, destino)
            try { bruto.delete() } catch (_: Exception) { }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (!deu) {
                    try { destino.delete() } catch (_: Exception) { }
                    status("NÃO CONSEGUI GUARDAR A FOTO. BATA DE NOVO", false)
                    salvarRascunho()
                    return@runOnUiThread
                }
                if (qual == "mae") { apagarFoto(fotoMae); fotoMae = nome } else { apagarFoto(fotoFilho); fotoFilho = nome }
                mostrarFotos()
                salvarRascunho()
                status(if (qual == "mae") "FOTO DO CHIP DA MÃE ✓" else "FOTO DO CHIP DO BEZERRO ✓", true)
                beep()
            }
        }.start()
    }

    /** Diminui a foto antes de guardar: lado maior com no maximo 1280 pontos, JPEG. Gira do jeito que a camera bateu. */
    private fun diminuir(bruto: File, destino: File): Boolean {
        return try {
            val medida = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(bruto.absolutePath, medida)
            if (medida.outWidth <= 0 || medida.outHeight <= 0) return false
            val maior = maxOf(medida.outWidth, medida.outHeight)
            var amostra = 1
            while (maior / (amostra * 2) >= LADO) amostra *= 2
            var bmp = BitmapFactory.decodeFile(bruto.absolutePath, BitmapFactory.Options().apply { inSampleSize = amostra }) ?: return false
            val graus = try {
                when (ExifInterface(bruto.absolutePath).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } catch (_: Throwable) { 0f }
            val escala = LADO.toFloat() / maxOf(bmp.width, bmp.height).toFloat()
            if (escala < 1f || graus != 0f) {
                val m = Matrix()
                if (escala < 1f) m.postScale(escala, escala)
                if (graus != 0f) m.postRotate(graus)
                val novo = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
                if (novo !== bmp) bmp.recycle()
                bmp = novo
            }
            FileOutputStream(destino).use { bmp.compress(Bitmap.CompressFormat.JPEG, QUALIDADE, it) }
            bmp.recycle()
            destino.isFile && destino.length() > 0L
        } catch (_: Throwable) {
            false
        }
    }

    private fun miniatura(nome: String): Bitmap? {
        return try {
            val f = FotoNasc.arquivo(this, nome)
            if (!f.isFile) return null
            val medida = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.absolutePath, medida)
            var amostra = 1
            while (maxOf(medida.outWidth, medida.outHeight) / (amostra * 2) >= 240) amostra *= 2
            BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = amostra })
        } catch (_: Throwable) { null }
    }

    private fun mostrarFotos() {
        fun poe(nome: String, iv: ImageView, tirar: Button, botao: Button, semFoto: String, comFoto: String, corSem: Int) {
            val bmp = if (nome.isNotBlank()) miniatura(nome) else null
            if (bmp != null) {
                iv.setImageBitmap(bmp); iv.visibility = View.VISIBLE; tirar.visibility = View.VISIBLE
                botao.text = comFoto
                botao.backgroundTintList = ContextCompat.getColorStateList(this, R.color.verde)
            } else {
                iv.setImageDrawable(null); iv.visibility = View.GONE; tirar.visibility = View.GONE
                botao.text = semFoto
                botao.backgroundTintList = android.content.res.ColorStateList.valueOf(corSem)
            }
        }
        poe(fotoFilho, b.ivFotoFilho, b.btnTirarFilho, b.btnFotoFilho, "📷 FOTO DO CHIP DO BEZERRO", "FOTO DO BEZERRO ✓ (BATER DE NOVO)", ContextCompat.getColor(this, R.color.vermelho))
        poe(fotoMae, b.ivFotoMae, b.btnTirarMae, b.btnFotoMae, "📷 FOTO DO CHIP DA MÃE", "FOTO DA MÃE ✓ (BATER DE NOVO)", 0xFF546E7A.toInt())
    }

    private fun apagarFoto(nome: String) {
        if (nome.isBlank()) return
        try { FotoNasc.arquivo(this, nome).delete() } catch (_: Exception) { }
    }

    // ---------- lote ----------
    private fun atualizarContador() {
        b.tvContador.text = "NASCIMENTOS: ${itens.size}"
        var total = 0.0; var n = 0
        for (x in itens) {
            val p = x.peso.replace(",", ".").toDoubleOrNull()
            if (p != null && p > 0) { total += p; n++ }
        }
        val media = if (n > 0) total / n else 0.0
        val fmt = { v: Double -> if (v == Math.floor(v)) v.toLong().toString() else String.format(Locale("pt", "BR"), "%.1f", v) }
        b.tvPesoResumo.text = "PESO TOTAL: ${fmt(total)} kg   •   MÉDIO: ${fmt(media)} kg"
    }

    private fun removerNascimento(pos: Int) {
        if (pos < 0 || pos >= itens.size || enviando) return
        val n = itens.removeAt(pos)
        apagarFoto(n.fotoChip); apagarFoto(n.fotoMae)
        adapter.notifyItemRemoved(pos)
        adapter.notifyItemRangeChanged(pos, itens.size - pos)
        atualizarContador()
        salvarRascunho()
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

    private fun confirmar() {
        if (enviando) return
        val peso = b.etPeso.text.toString().trim()
        val sexo = when {
            b.rbMacho.isChecked -> "macho"
            b.rbFemea.isChecked -> "femea"
            else -> ""
        }
        if (fotoFilho.isBlank() || !FotoNasc.arquivo(this, fotoFilho).isFile) { fotoFilho = ""; mostrarFotos(); toast("BATA A FOTO DO CHIP DO BEZERRO"); return }
        if ((peso.replace(",", ".").toDoubleOrNull() ?: 0.0) <= 0.0) { toast("Digite o peso do bezerro"); return }
        if (sexo.isBlank()) { toast("Selecione Macho ou Fêmea"); return }

        itens.add(NascFotoItem(fotoFilho, fotoMae, peso.replace(",", "."), sexo))
        adapter.notifyItemInserted(itens.size - 1)
        b.rvNascimentos.scrollToPosition(itens.size - 1)
        atualizarContador()
        beep()

        // Limpa os campos pro proximo bezerro (as fotos agora sao do bezerro que entrou no lote)
        fotoFilho = ""; fotoMae = ""
        b.etPeso.setText("")
        b.rgSexo.clearCheck()
        mostrarFotos()
        salvarRascunho()
        status("NO LOTE: ${itens.size}. FALTA SALVAR O LOTE", true)
    }

    private fun salvarLote() {
        if (enviando) return
        if (itens.isEmpty()) { toast("NENHUM NASCIMENTO NO LOTE"); return }
        if (!Sync.temToken(this)) { abrirConfig(); toast("CONFIGURE O TOKEN DE SINCRONIZAÇÃO"); return }
        val et = EditText(this)
        et.hint = "Observação (opcional)"
        et.setText(observacao)
        val dp = resources.displayMetrics.density
        val mg = (16 * dp).toInt()
        val cont = android.widget.FrameLayout(this)
        cont.setPadding(mg, (8 * dp).toInt(), mg, 0)
        cont.addView(et)
        val sobra = if (fotoFilho.isNotBlank()) "\n\nATENÇÃO: TEM UMA FOTO BATIDA QUE AINDA NÃO ENTROU NO LOTE (FALTA O OK)." else ""
        AlertDialog.Builder(this)
            .setTitle("Salvar lote")
            .setMessage("Salvar ${itens.size} nascimento(s) com foto?$sobra")
            .setView(cont)
            .setPositiveButton("Salvar") { _, _ -> observacao = et.text.toString().trim(); guardarEEnviar() }
            .setNegativeButton("Não", null).show()
    }

    /** Guarda cada bezerro no aparelho (um envio por bezerro, com as fotos dele) e tenta mandar. */
    private fun guardarEEnviar() {
        if (enviando) return
        enviando = true
        b.btnSalvar.isEnabled = false
        status("GUARDANDO O LOTE...", true)
        val app = applicationContext
        val data = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.time)
        val registrado = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(Date())
        val codigoLote = b.etCodigo.text.toString().trim()
        val resp = Session.nome(this)
        val guardados = ArrayList<NascFotoItem>()
        meusEnvios.clear()
        for (n in itens) {
            val id = try {
                val body = JSONObject()
                body.put("tipo", FotoNasc.TIPO)
                body.put("data", data)
                body.put("registradoEm", registrado)
                if (codigoLote.isNotBlank()) body.put("codigo", codigoLote)
                if (observacao.isNotBlank()) body.put("observacao", observacao)
                if (resp.isNotBlank()) body.put("responsavel", resp)
                if (racaSel.isNotBlank()) body.put("raca", racaSel)
                body.put("fazenda", Sync.fazenda(this))
                val o = JSONObject()
                o.put("peso", n.peso.toDoubleOrNull() ?: 0.0)
                o.put("sexo", n.sexo)
                o.put("fotoChipArquivo", n.fotoChip)
                if (n.fotoMae.isNotBlank()) o.put("fotoMaeArquivo", n.fotoMae)
                body.put("animais", JSONArray().put(o))
                val novo = Fila.guardar(app, body)
                if (novo.isNotBlank()) FotoNasc.anotar(app, novo, body)
                novo
            } catch (_: Exception) { "" }
            if (id.isBlank()) break   // nao conseguiu guardar (aparelho cheio): o resto continua na tela
            meusEnvios.add(id); guardados.add(n)
        }
        if (guardados.isEmpty()) {
            enviando = false
            b.btnSalvar.isEnabled = true
            status("NÃO CONSEGUI GUARDAR", false)
            toast("Não consegui guardar o lote. Ele continua na tela, tente de novo.")
            return
        }
        // o que ja esta guardado sai da tela (as fotos agora sao da fila de envio)
        val qtd = guardados.size
        itens.removeAll(guardados.toSet())
        adapter.notifyDataSetChanged()
        atualizarContador()
        val faltou = itens.size
        if (faltou == 0) {
            Lote.usado(this, codigoLote)
            if (fotoFilho.isBlank() && fotoMae.isBlank()) { limparRascunho(); b.etCodigo.setText(Lote.proximo(this)) } else salvarRascunho()
        } else salvarRascunho()
        atualizarEnvios()
        status("LOTE GUARDADO. ENVIANDO...", true)

        Fila.iniciar(app)
        val h = android.os.Handler(android.os.Looper.getMainLooper())
        val respondeu = java.util.concurrent.atomic.AtomicBoolean(false)
        val ids = ArrayList(meusEnvios)
        fun fim() {
            if (!respondeu.compareAndSet(false, true)) return
            enviando = false
            if (isFinishing || isDestroyed) return
            b.btnSalvar.isEnabled = true
            atualizarEnvios()
            val esperando = try { ids.count { Fila.tem(app, it) } } catch (_: Exception) { ids.size }
            if (faltou > 0) {
                status("GUARDEI $qtd. FALTARAM $faltou: TENTE SALVAR DE NOVO", false)
                toast("Não consegui guardar $faltou. Eles continuam na tela.")
                return
            }
            if (esperando == 0) {
                status("ENVIADO E SALVO", true)
                Aviso.grande(this, "✔\nENVIADO E SALVO\n$qtd NASCIMENTOS COM FOTO")
            } else {
                status("GUARDADO NO APARELHO. VAI ENVIAR SOZINHO", true)
                Aviso.grande(this, "✔\nGUARDADO NO APARELHO\n$qtd NASCIMENTOS COM FOTO\nVAI ENVIAR SOZINHO\nQUANDO TIVER SINAL")
            }
            beep()
            b.root.postDelayed({ if (!isFinishing && itens.isEmpty() && fotoFilho.isBlank()) finish() }, if (esperando == 0) 1900L else 3200L)
        }
        // Nao segura a tela: se em 8 segundos nao terminou de enviar, o lote ja esta guardado e continua indo sozinho
        h.postDelayed({ fim() }, 8000)
        Thread {
            try { Fila.enviarPendentesAgora(app, true) } catch (_: Exception) { }
            h.post { fim() }
        }.start()
    }

    private fun status(texto: String, bom: Boolean) {
        b.tvStatus.text = texto
        b.tvStatus.setTextColor(ContextCompat.getColor(this, if (bom) R.color.verdeEscuro else R.color.vermelho))
    }

    private fun beep() {
        try { ToneGenerator(AudioManager.STREAM_MUSIC, 80).startTone(ToneGenerator.TONE_PROP_BEEP, 150) } catch (_: Exception) { }
    }

    private fun abrirConfig() {
        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48, 24, 48, 0) }
        val etUrl = EditText(this).apply {
            hint = "Endereço do sistema (https://...)"
            setText(prefs.getString("url", "")); inputType = InputType.TYPE_TEXT_VARIATION_URI }
        val etFazenda = EditText(this).apply { hint = "Fazenda"; setText(prefs.getString("fazenda", "")) }
        val etToken = EditText(this).apply { hint = "Token (opcional)"; setText(prefs.getString("token", "")) }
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

    companion object {
        private const val LADO = 1280
        private const val QUALIDADE = 72
    }
}
