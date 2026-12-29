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
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.fazendavs.curral.databinding.ActivityPesagemBinding
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@SuppressLint("MissingPermission")
class PesagemActivity : AppCompatActivity() {

    private lateinit var b: ActivityPesagemBinding
    private val animais = mutableListOf<Animal>()
    private lateinit var adapter: AnimalAdapter

    private var btAdapter: BluetoothAdapter? = null
    private var spp: BtSpp? = null

    private var sppBalanca: BtLink? = null
    private var pesoBalanca = 0.0
    private var pesoBalancaMs = 0L
    private var pesoBalancaEstavel = false

    // SAIDA SEM CHIP (v9.27): o OK grava o peso da balanca numa linha SEM CHIP (pergunta antes).
    // animalNaBalanca = a linha que recebeu o peso do animal que esta na balanca agora; volta a null
    // quando a balanca esvazia (o peso cai pra menos da metade do que foi gravado) ou desliga.
    // Serve pra o OK nao oferecer SEM CHIP pro animal que ja foi gravado e ainda esta em cima.
    private var animalNaBalanca: Animal? = null
    private var pesoUsadoKg = 0.0
    private var dlgSemChip: AlertDialog? = null
    private var dlgMesmoAnimal: AlertDialog? = null
    private val pesoMinSemChip = 30.0   // abaixo disso e balanca vazia (ela balanca ate uns 14 kg sem animal), nao e animal
    // v9.28: o peso que a pergunta PESAR SEM CHIP mostra e o peso que ela grava (antes gravava so se a
    // balanca estivesse parada no instante do toque, e a linha ficava vazia pra digitar).
    private var pesoEstavelKg = 0.0          // ultimo peso PARADO do animal que esta na balanca (0 = ainda nao parou)
    private var perguntaPesoKg = 0.0         // peso mostrado na pergunta = peso que vai ser gravado
    private var perguntaPesoEstavel = false
    private var perguntaCongelada = false    // o animal saiu da balanca com a pergunta aberta: vale o peso que estava
    private var provisorio: Animal? = null   // linha gravada com a balanca se mexendo: acerta quando o peso parar
    private var provisorioTexto = ""
    // v9.30 (SAIDA): o chip lido NAO vai mais sozinho pra lista. Fica em cima (faixa amarela) esperando o OK;
    // o OK grava o chip com o peso que esta na balanca naquela hora.
    private var chipPendente = ""
    // De qual animal e o chip que esta em cima. Cada vez que a balanca sai do vazio conta um animal (cargaId).
    // O chip lido com a balanca vazia, ou com o animal anterior (ja gravado) ainda em cima, e do PROXIMO animal.
    // Quando o animal do chip sai da balanca sem OK, o chip e descartado (nao vai pro animal seguinte).
    private var chipPendenteCarga = 0
    private var cargaId = 0
    private var balancaVazia = true
    private var cargaGravada = -1   // cargaId do ultimo peso gravado numa linha
    // v9.33 (SAIDA): GRAVAR SOZINHO. Com o peso PARADO por 2 segundos grava sem apertar OK; peso se mexendo nunca grava sozinho.
    // 0 = desligado (so no OK)   1 = so quando tem chip lido   2 = com chip e tambem sem chip
    private var modoAuto = 0
    private var paradoDesdeMs = 0L
    private var paradoUltimoMs = 0L
    private var paradoRefKg = 0.0
    private var avisouClienteCarga = -1
    private val autoParadoMs = 2000L
    // v9.35 (GRAVAR SOZINHO): o chip e o peso parado esperam um pelo outro. Grava quando tem os dois, venha qual vier primeiro.
    private var autoPesoKg = 0.0            // peso PARADO 2 segundos do animal que esta na balanca (o maior deles; 0 = ainda nao parou)
    private var cargaDesdeMs = 0L           // quando este animal subiu na balanca
    private var vaziaDesdeMs = 0L           // desde quando a balanca marca abaixo do minimo (0 = tem peso)
    private val vaziaFirmeMs = 800L         // o animal so "saiu" depois disso seguido abaixo do minimo (um tranco nao e saida)
    private var linhaAutoSemChip: Animal? = null   // linha SEM CHIP que o GRAVAR SOZINHO gravou pro animal que esta na balanca
    private var linhaAutoCarga = -1
    private var textoEspera = "?"           // o que a faixa amarela esta mostrando agora
    // v9.36 (SAIDA, gravando no OK): com a opcao NO OK: COM CHIP E SEM CHIP o OK grava direto tambem o animal SEM CHIP,
    // com o peso que esta na balanca, sem a pergunta PESAR SEM CHIP?
    private var okDireto = false
    // v9.37 (SAIDA, opcao SIM OU NAO): o peso do animal fica na tela esperando o SIM ou o NAO, mesmo depois de ele sair da
    // balanca. Enquanto nao responder, o animal seguinte entra na fila atras dele: nenhum peso some sem resposta.
    private class Espera(val chip: String, val pesoKg: Double, val parado: Boolean)
    private val espera = ArrayList<Espera>()          // animais que ja sairam da balanca sem resposta (o mais antigo primeiro)
    private val cargaLeituras = ArrayList<Double>()    // leituras do animal que esta na balanca
    private var cargaParadoMaxKg = 0.0                 // maior leitura PARADA do animal que esta na balanca
    private var cargaNegada = -1                       // cargaId do animal em que foi respondido NAO
    private var cargaEmEspera = -1                     // cargaId do animal que ja foi pra fila de espera
    private var respostaMs = 0L                        // ultimo toque aceito no SIM ou no NAO

    // Balancas ACR1500/Heavy Duty nao mandam o peso sozinhas: respondem ao comando ";peso".
    // Enquanto conectada, o app pergunta o peso a cada 400ms.
    private val pollHandler = Handler(Looper.getMainLooper())
    private val pedirPeso = object : Runnable {
        override fun run() {
            if (balancaConectado) sppBalanca?.send(";peso\r")
            pollHandler.postDelayed(this, 400)
        }
    }

    private var bastaoConectado = false
    private var balancaConectado = false

    private var ultimoChip = ""
    private var ultimoChipMs = 0L

    private val chipsCadastrados = HashSet<String>()

    // v9.35: quando o lote que ficou guardado no aparelho acaba de ser entregue, a tela avisa
    private var esperandoFila = false
    private var ultimoEnvioId = ""   // v9.38: numero do ultimo envio desta tela, pra mostrar o LOTE que o servidor deu
    private val ouvinteFila: () -> Unit = {
        if (esperandoFila && !isFinishing && !isDestroyed && Fila.quantos(this) == 0) {
            esperandoFila = false
            val loteSrv = Fila.codigoDoServidor(ultimoEnvioId)
            b.tvStatus.text = "ENVIADO E SALVO ✓ (O LOTE GUARDADO JÁ FOI)" + (if (loteSrv.isNotBlank()) " • LOTE $loteSrv" else "")
            toast("O LOTE GUARDADO FOI ENVIADO ✓")
        }
    }

    private val cal = Calendar.getInstance()
    private var tipo = "pesagem"
    private var motivo = ""
    private var observacao = ""
    private var compradorSel = ""
    private var rotuloParceiro = "FORNECEDOR"  // entrada=FORNECEDOR (compra de), saida=CLIENTE (vende pra)

    // Padrao do lote (entrada): quando SALVAR esta verde, todo chip lido ja vem com esse valor
    private var padraoSexo = ""
    private var padraoRaca = ""
    private var padraoIdade = ""
    private var salvarSexo = false
    private var salvarRaca = false
    private var salvarIdade = false
    private var pesoEditIndex = -1  // linha que esta sendo re-pesada pelo botao EDITAR
    private val faixasIdade = arrayOf(
        "0 a 4 meses", "5 a 12 meses", "13 a 24 meses", "25 a 36 meses", "acima de 36 meses"
    )

    private val prefs by lazy { getSharedPreferences("curral", Context.MODE_PRIVATE) }

    private val pedirPermissao = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { escolherDispositivo() }

    private val ligarBt = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { conectarFluxo() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityPesagemBinding.inflate(layoutInflater)
        setContentView(b.root)

        // Tipo da operacao (precisa antes de montar a lista: contagem nao mostra peso)
        tipo = intent.getStringExtra("tipo") ?: "pesagem"
        // Sexo/raca/idade agora sao escolhidos no painel de cima (nao mais na linha): linha fica so chip + peso
        adapter = AnimalAdapter(animais, { pos -> removerAnimal(pos) }, { atualizarResumoPeso() }, false,
            { Cadastros.lista(this, "RAÇA") }, { pos -> editarPeso(pos) }, mostrarPeso = tipo != "contagemsimples")
        b.rvAnimais.layoutManager = LinearLayoutManager(this)
        b.rvAnimais.adapter = adapter

        val bm = getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        btAdapter = bm?.adapter

        b.btnConectar.setOnClickListener {
            if (bastaoConectado) menuBastaoConectado() else conectarFluxo()
        }
        b.btnBalanca.setOnClickListener {
            if (balancaConectado) menuBalancaConectada() else conectarBalancaFluxo()
        }
        corBotao(b.btnConectar, false)   // comeca vermelho (desconectado)
        corBotao(b.btnBalanca, false)
        b.btnLimpar.setOnClickListener { limparLote() }
        b.btnFechar.setOnClickListener { fecharLote() }
        b.btnOk.setOnClickListener { confirmarChip() }
        b.tvChipPendente.setOnClickListener { confirmarChip() }   // v9.31: tocar na faixa do CHIP LIDO grava, igual ao OK
        b.btnChipDescartar.setOnClickListener { if (modoSN()) responderNao() else perguntarDescartarChip() }
        b.btnNao.setOnClickListener { responderNao() }
        if (tipo == "saida") {
            modoAuto = prefs.getInt("saidaAuto", 1).coerceIn(0, 2)
            okDireto = prefs.getBoolean("saidaOkDireto", false)
            b.btnAuto.visibility = android.view.View.VISIBLE
            b.btnAuto.setOnClickListener { escolherModoAuto() }
            mostrarModoAuto()
        }
        // v9.31 (SAIDA) e v9.32 (ENTRADA e as duas CONTAGENS): o OK e o botao que se aperta toda hora, fica bem grande;
        // o ENVIAR LOTE (so no fim) fica pequeno. A PESAGEM DE ROTINA nao tem OK e o NASCIMENTO e outra tela: nao mudam.
        if (tipo == "saida" || tipo == "entrada" || tipo == "contagem" || tipo == "contagemsimples") {
            val dpOk = resources.displayMetrics.density
            (b.btnOk.layoutParams as LinearLayout.LayoutParams).apply {
                width = 0; weight = 1f; height = (110 * dpOk).toInt(); marginEnd = (10 * dpOk).toInt()
            }
            b.btnOk.textSize = 40f
            (b.btnFechar.layoutParams as LinearLayout.LayoutParams).apply {
                width = LinearLayout.LayoutParams.WRAP_CONTENT; weight = 0f; height = (52 * dpOk).toInt()
                gravity = android.view.Gravity.BOTTOM
            }
            b.btnFechar.textSize = 12f
        }
        // Pesagem de rotina: sem OK, o peso entra automatico; so fica o ENVIAR embaixo
        if (tipo == "pesagem") b.btnOk.visibility = android.view.View.GONE
        b.btnConfig.setOnClickListener { abrirConfig() }

        // Titulo e tipo da operacao (Entrada, Saida, Pesagem, Contagem...)
        intent.getStringExtra("titulo")?.let { b.tvTitulo.text = it }
        tipo = intent.getStringExtra("tipo") ?: "pesagem"
        rotuloParceiro = if (tipo == "saida") "CLIENTE" else "FORNECEDOR"
        motivo = intent.getStringExtra("motivo") ?: ""

        // Código do lote: puxa o próximo automático (01, 02, 03...)
        b.etCodigo.setText(Lote.proximo(this))

        // Pesagem de rotina: motivo e código são pedidos só no envio (não no topo)
        // Contagem geral (INDEA): nome do lote + esconde tudo de peso e balança (só conta o chip)
        if (tipo == "contagemsimples") {
            b.rowMotivo.visibility = android.view.View.VISIBLE
            b.tvMotivoLabel.text = "Nome: "
            b.etMotivo.hint = "nome do lote"
            b.btnBalanca.visibility = android.view.View.GONE
            b.tvPesoBalanca.visibility = android.view.View.GONE
            b.tvBalancaRaw.visibility = android.view.View.GONE
            b.tvPesoResumo.visibility = android.view.View.GONE
            b.thPeso.visibility = android.view.View.GONE
        }

        // Comprador (entrada/saída) e Raça (entrada): selecionados dos cadastros do painel
        Cadastros.atualizar(this)
        if (tipo == "entrada" || tipo == "saida") {
            b.btnComprador.visibility = android.view.View.VISIBLE
            b.btnComprador.text = "$rotuloParceiro: —"
            b.btnComprador.setOnClickListener {
                escolherCadastro(if (tipo == "saida") "CLIENTE" else "FORNECEDOR", rotuloParceiro) { nome ->
                    compradorSel = nome; b.btnComprador.text = "$rotuloParceiro: " + nome.ifBlank { "—" }
                }
            }
        }

        // v9.38 SAIDA: o MOTIVO e obrigatorio, igual ao CLIENTE (botao MOTIVO; sem ele o ENVIAR LOTE nao envia). O numero do
        // lote e dado pelo SERVIDOR (o mesmo da aba SAIDA do computador): a linha do codigo do aplicativo nao aparece aqui.
        if (tipo == "saida") {
            b.rowCodigo.visibility = android.view.View.GONE
            b.btnMotivoSaida.visibility = android.view.View.VISIBLE
            mostrarMotivoSaida()
            b.btnMotivoSaida.setOnClickListener { escolherMotivoSaida(null) }
        }

        // Padrao do lote (so na entrada): SALVAR sexo/raca/idade pra puxar automatico
        if (tipo == "entrada") {
            b.panelPadrao.visibility = android.view.View.VISIBLE
            b.btnPadraoSexo.setOnClickListener {
                AlertDialog.Builder(this).setTitle("SEXO")
                    .setItems(arrayOf("MACHO", "FÊMEA")) { _, i ->
                        padraoSexo = if (i == 0) "macho" else "femea"
                        b.btnPadraoSexo.text = "SEXO: " + if (i == 0) "MACHO" else "FÊMEA"
                        aplicarNoUltimo("sexo", padraoSexo)
                    }
                    .setNegativeButton("FECHAR", null).show()
            }
            b.btnSalvarSexo.setOnClickListener {
                if (!salvarSexo && padraoSexo.isBlank()) { toast("Escolha o sexo antes de salvar"); return@setOnClickListener }
                salvarSexo = !salvarSexo; pintarSalvar(b.btnSalvarSexo, salvarSexo)
            }
            b.btnPadraoRaca.setOnClickListener {
                val nomes = Cadastros.lista(this, "RAÇA")
                if (nomes.isEmpty()) { toast("Nenhuma raça cadastrada (cadastre no painel do Curral)"); return@setOnClickListener }
                val arr = nomes.toTypedArray()
                AlertDialog.Builder(this).setTitle("RAÇA")
                    .setItems(arr) { _, i -> padraoRaca = arr[i]; b.btnPadraoRaca.text = "RAÇA: " + arr[i]; aplicarNoUltimo("raca", padraoRaca) }
                    .setNegativeButton("FECHAR", null).show()
            }
            b.btnSalvarRaca.setOnClickListener {
                if (!salvarRaca && padraoRaca.isBlank()) { toast("Escolha a raça antes de salvar"); return@setOnClickListener }
                salvarRaca = !salvarRaca; pintarSalvar(b.btnSalvarRaca, salvarRaca)
            }
            b.btnPadraoIdade.setOnClickListener {
                AlertDialog.Builder(this).setTitle("IDADE")
                    .setItems(faixasIdade) { _, i -> padraoIdade = faixasIdade[i]; b.btnPadraoIdade.text = "IDADE: " + faixasIdade[i]; aplicarNoUltimo("idade", padraoIdade) }
                    .setNegativeButton("FECHAR", null).show()
            }
            b.btnSalvarIdade.setOnClickListener {
                if (!salvarIdade && padraoIdade.isBlank()) { toast("Escolha a idade antes de salvar"); return@setOnClickListener }
                salvarIdade = !salvarIdade; pintarSalvar(b.btnSalvarIdade, salvarIdade)
            }
            pintarSalvar(b.btnSalvarSexo, false)
            pintarSalvar(b.btnSalvarRaca, false)
            pintarSalvar(b.btnSalvarIdade, false)
        }

        // Data do dia, com opcao de mudar
        atualizarData()
        b.btnData.setOnClickListener { escolherData() }

        atualizarContador()

        // Chips ja cadastrados (pra recusar entrada duplicada)
        val cache = prefs.getString("chipsCache", "") ?: ""
        if (cache.isNotBlank()) chipsCadastrados.addAll(cache.split(",").filter { it.isNotBlank() })
        Chips.atualizar(this) { novos ->
            runOnUiThread { chipsCadastrados.clear(); chipsCadastrados.addAll(novos) }
        }

        // Tenta conectar o bastao e a balanca automaticamente (cada um no seu aparelho)
        // Bastao = AT05/RFID ; Balanca = EASY/Açores-HD. Um nunca pega o aparelho do outro.
        spp = Bt.autoConectar(
            this, btAdapter, prefs, ::onLinha, ::onStatus,
            evitarNomes = listOf("EASY", "AÇORES", "ACORES")
        )
        // Contagem nao usa balança
        if (tipo != "contagemsimples") {
            sppBalanca = Bt.autoConectarBalanca(
                this, btAdapter, prefs, ::onBalancaLinha, ::onBalancaStatus, ::onBalancaRaw
            )
            pollHandler.post(pedirPeso)
        }
    }

    // ---------- Balanca ----------
    private fun conectarBalancaFluxo() {
        val ad = btAdapter
        if (ad == null) { toast("Este aparelho nao tem Bluetooth"); return }
        if (!ad.isEnabled) { ligarBt.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)); return }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT)
            != PackageManager.PERMISSION_GRANTED) {
            pedirPermissao.launch(arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN))
            return
        }
        escolherBalanca()
    }

    private fun escolherBalanca() {
        val ad = btAdapter ?: return
        val pareados = try { ad.bondedDevices.toList() } catch (e: Exception) { emptyList() }
        if (pareados.isEmpty()) {
            AlertDialog.Builder(this)
                .setTitle("Nenhum aparelho pareado")
                .setMessage("Primeiro pareie a balança no Bluetooth do celular, depois volte aqui.")
                .setPositiveButton("OK", null).show()
            return
        }
        val bastAddr = prefs.getString("bastaoAddr", "") ?: ""
        val nomes = pareados.map { "${it.name ?: "?"}\n${it.address}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("ESCOLHA A BALANÇA")
            .setItems(nomes) { _, i ->
                val addr = pareados[i].address
                // Se esse aparelho estava salvo como BASTÃO, tira do bastão e passa pra balança
                if (addr == bastAddr) {
                    prefs.edit().remove("bastaoAddr").apply()
                    spp?.stop(); spp = null
                    bastaoConectado = false
                    corBotao(b.btnConectar, false)
                    b.tvStatus.text = "BASTÃO: desconectado"
                    b.tvStatus.setTextColor(ContextCompat.getColor(this, R.color.vermelho))
                }
                prefs.edit().putString("balancaAddr", addr).apply()
                b.tvPesoBalanca.text = "BALANÇA: conectando..."
                sppBalanca?.stop()
                sppBalanca = Bt.conectarBalanca(this, ad, pareados[i], ::onBalancaLinha, ::onBalancaStatus, ::onBalancaRaw)
            }.show()
    }

    private fun onBalancaRaw(preview: String) {
        b.tvBalancaRaw.text = "balança: " + preview.take(70)
    }

    private fun nomeAparelho(addr: String): String {
        if (addr.isBlank()) return "?"
        val ad = btAdapter ?: return addr
        return try { ad.bondedDevices.firstOrNull { it.address == addr }?.name ?: addr }
        catch (e: Exception) { addr }
    }

    private fun menuBalancaConectada() {
        val nome = nomeAparelho(prefs.getString("balancaAddr", "") ?: "")
        AlertDialog.Builder(this)
            .setTitle("BALANÇA: $nome")
            .setItems(arrayOf("TROCAR DE APARELHO", "DESCONECTAR")) { _, i ->
                if (i == 0) escolherBalanca()
                else {
                    sppBalanca?.stop(); sppBalanca = null
                    balancaConectado = false
                    corBotao(b.btnBalanca, false)
                    b.tvPesoBalanca.text = "BALANÇA: desconectada"
                }
            }
            .setNegativeButton("CANCELAR", null)
            .show()
    }

    private fun onBalancaStatus(conectado: Boolean, msg: String) {
        balancaConectado = conectado
        if (!conectado) {
            if (modoSN() && !balancaVazia && cargaGravada != cargaId && cargaNegada != cargaId && cargaEmEspera != cargaId) {
                segurarCarga()   // v9.37: a balanca desligou com um animal sem resposta em cima: o peso dele fica esperando
            }
            animalNaBalanca = null; pesoEstavelKg = 0.0; provisorio = null; balancaVazia = true; paradoDesdeMs = 0L
            autoPesoKg = 0.0; vaziaDesdeMs = 0L; linhaAutoSemChip = null
        }
        dlgSemChip?.let {
            if (it.isShowing) {
                it.setMessage(textoSemChip())
                it.getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled = perguntaPesoKg > 0 || !balancaConectado
            }
        }
        b.tvPesoBalanca.text = if (conectado) "BALANÇA: 0 kg (aguardando)" else "BALANÇA: $msg"
        corBotao(b.btnBalanca, conectado)
        if (tipo == "saida") mostrarChipPendente()
    }

    private fun onBalancaLinha(linha: String) {
        runOnUiThread {
            b.tvBalancaRaw.text = "balança enviou: " + linha.trim().take(70)
            val leit = parsePesoBalanca(linha) ?: return@runOnUiThread
            val (p, estavel) = leit
            pesoBalanca = p
            pesoBalancaMs = System.currentTimeMillis()
            pesoBalancaEstavel = estavel
            // Balanca esvaziou: o proximo peso ja e de outro animal
            if (animalNaBalanca != null && (p < pesoMinSemChip || p < pesoUsadoKg * 0.5)) animalNaBalanca = null
            acompanharSemChip(p, estavel)
            b.tvPesoBalanca.text = "BALANÇA: ${fmtKg(p)} kg" + if (!estavel && p > 0) " (instável)" else ""
            // So grava o peso no animal quando a balanca estabiliza (E) e o peso e maior que zero
            if (estavel && p > 0) {
                val editandoPeso = currentFocus?.id == R.id.etPeso
                if (!editandoPeso) {
                    // Alvo: linha marcada pra re-pesar (botao EDITAR) se ainda sem peso; senao o ultimo sem peso
                    var idx = -1
                    if (pesoEditIndex in animais.indices && animais[pesoEditIndex].peso.isBlank()) {
                        idx = pesoEditIndex
                    } else {
                        val last = animais.lastIndex
                        if (last >= 0 && animais[last].peso.isBlank()) idx = last
                    }
                    if (idx >= 0) {
                        animais[idx].peso = fmtKg(p)
                        marcarPesoUsado(animais[idx], p)
                        if (idx == pesoEditIndex) pesoEditIndex = -1
                        adapter.notifyItemChanged(idx)
                        atualizarResumoPeso()
                        beep()
                        autoOkSeCompleto()
                    }
                }
            }
        }
    }

    /**
     * Le o peso que a balanca mandou e se esta estavel.
     * ACR1500 / Heavy Duty responde a ";peso" com "+0000.0;X;" (X: E=estavel, I=instavel, Z=zero).
     * Outras balancas (fluxo continuo): pega o ultimo numero e considera estavel.
     */
    private fun parsePesoBalanca(linha: String): Pair<Double, Boolean>? {
        val acr = Regex("([+-]?\\d{1,5}(?:[.,]\\d{1,3})?)\\s*;\\s*([IEZ])", RegexOption.IGNORE_CASE).find(linha)
        if (acr != null) {
            val p = acr.groupValues[1].replace(",", ".").toDoubleOrNull() ?: return null
            return Pair(p, acr.groupValues[2].equals("E", true))
        }
        val nums = Regex("[-+]?\\d{1,5}(?:[.,]\\d{1,3})?").findAll(linha).map { it.value }.toList()
        if (nums.isEmpty()) return null
        val p = nums.last().replace(",", ".").toDoubleOrNull() ?: return null
        return Pair(p, true)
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
        if (!ad.isEnabled) {
            ligarBt.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED) {
                pedirPermissao.launch(arrayOf(
                    Manifest.permission.BLUETOOTH_CONNECT,
                    Manifest.permission.BLUETOOTH_SCAN))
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
                .setMessage("Primeiro pareie o bastão nas configurações de Bluetooth do celular, depois volte aqui.")
                .setPositiveButton("OK", null).show()
            return
        }
        val balAddr = prefs.getString("balancaAddr", "") ?: ""
        val nomes = pareados.map { "${it.name ?: "?"}\n${it.address}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("ESCOLHA O BASTÃO")
            .setItems(nomes) { _, i ->
                val addr = pareados[i].address
                // Se esse aparelho estava salvo como BALANÇA, tira da balança e passa pro bastão
                if (addr == balAddr) {
                    prefs.edit().remove("balancaAddr").apply()
                    sppBalanca?.stop(); sppBalanca = null
                    balancaConectado = false
                    corBotao(b.btnBalanca, false)
                    b.tvPesoBalanca.text = "BALANÇA: desconectada"
                }
                prefs.edit().putString("bastaoAddr", addr).apply()
                b.tvStatus.text = "Conectando..."
                spp?.stop()
                spp = BtSpp(ad, ::onLinha, ::onStatus)
                spp?.connect(pareados[i])
            }.show()
    }

    private fun menuBastaoConectado() {
        val nome = nomeAparelho(prefs.getString("bastaoAddr", "") ?: "")
        AlertDialog.Builder(this)
            .setTitle("BASTÃO: $nome")
            .setItems(arrayOf("TROCAR DE APARELHO", "DESCONECTAR")) { _, i ->
                if (i == 0) escolherDispositivo()
                else {
                    spp?.stop(); spp = null
                    bastaoConectado = false
                    corBotao(b.btnConectar, false)
                    b.tvStatus.text = "BASTÃO: desconectado"
                    b.tvStatus.setTextColor(ContextCompat.getColor(this, R.color.vermelho))
                }
            }
            .setNegativeButton("CANCELAR", null)
            .show()
    }

    private fun onStatus(conectado: Boolean, msg: String) {
        bastaoConectado = conectado
        b.tvStatus.text = msg
        b.tvStatus.setTextColor(
            ContextCompat.getColor(this, if (conectado) R.color.verde else R.color.vermelho)
        )
        corBotao(b.btnConectar, conectado)
    }

    private fun corBotao(btn: android.widget.Button, conectado: Boolean) {
        btn.backgroundTintList = ContextCompat.getColorStateList(
            this, if (conectado) R.color.verde else R.color.vermelho
        )
        btn.setTextColor(0xFFFFFFFF.toInt())
    }

    // ---------- Leitura do chip ----------
    private fun onLinha(linha: String) {
        val digitos = linha.filter { it.isDigit() }
        if (digitos.length !in 14..16) return  // ignora cabecalho / lixo
        if (dlgMesmoAnimal?.isShowing == true) return  // esperando a resposta da pergunta E O MESMO ANIMAL?
        // v9.37: o leitor as vezes manda o chip sem o primeiro numero (14 em vez de 15). Se existe UM chip cadastrado que e
        // essa leitura com 1 numero a mais na frente, vale o cadastrado (em vez do aviso CHIP NAO REGISTRADO).
        val chip = chipCadastradoParecido(digitos) ?: digitos
        val agora = System.currentTimeMillis()
        if (chip == ultimoChip && agora - ultimoChipMs < 2000) return
        ultimoChip = chip
        ultimoChipMs = agora

        if (animais.any { it.chip == chip }) {
            toast("Chip já no lote")
            return
        }
        // v9.37 SIM OU NAO: este chip e de um animal que ja saiu da balanca e esta esperando o SIM ou o NAO
        if (tipo == "saida" && espera.any { it.chip == chip }) return
        // Na ENTRADA, recusa chip que ja esta cadastrado (senao duplica o animal)
        if (tipo == "entrada" && chipsCadastrados.contains(chip)) {
            // So o aviso que aparece e some; nao deixa texto fixo no topo
            Aviso.alerta(this, "⚠\nCHIP JÁ CADASTRADO\nANIMAL JÁ EXISTE")
            beep()
            return
        }
        // SAÍDA, PESAGEM e CONTAGEM: só vale animal ATIVO. Chip que deu saída / não existe: recusa.
        if ((tipo == "pesagem" || tipo == "contagem" || tipo == "saida" || tipo == "contagemsimples") && !chipsCadastrados.contains(chip)) {
            // v9.36: o aviso mostra QUAL chip foi recusado e por que (ja deu saida, ou nao esta na lista de ativos do
            // aparelho), e o numero fica na linha de cima depois que o aviso some, pra poder conferir.
            val saiu = Chips.deuSaida(this, chip)
            Aviso.alerta(this, "⚠\n" + (if (saiu) "CHIP JÁ DEU SAÍDA" else "CHIP NÃO REGISTRADO") + "\nANIMAL NÃO ESTÁ ATIVO\n$chip")
            beep()
            val hora = SimpleDateFormat("HH:mm", Locale("pt", "BR")).format(Date())
            b.tvStatus.text = "RECUSADO $hora: $chip (" + (if (saiu) "JÁ DEU SAÍDA" else "NÃO REGISTRADO") + ")"
            return
        }
        // ENTRADA e SAÍDA: comprador obrigatório antes do primeiro chip
        if ((tipo == "entrada" || tipo == "saida") && compradorSel.isBlank()) {
            Aviso.alerta(this, "⚠\nMARQUE O $rotuloParceiro\nANTES DE LER OS CHIPS")
            beep()
            return
        }
        // Só lê o próximo chip se o anterior estiver completo
        // (entrada: M/F, peso e raça  •  saída/pesagem/contagem: peso)
        if ((tipo == "entrada" || tipo == "saida" || tipo == "contagem") && animais.isNotEmpty()) {
            val ult = animais.last()
            val semPeso = (ult.peso.replace(",", ".").toDoubleOrNull() ?: 0.0) <= 0.0
            val semSexo = tipo == "entrada" && ult.sexo.isBlank()
            val semRaca = tipo == "entrada" && ult.raca.isBlank()
            val semIdade = tipo == "entrada" && ult.idade.isBlank()
            if (semSexo || semPeso || semRaca || semIdade) {
                val falta = listOfNotNull(
                    if (semSexo) "MACHO/FÊMEA" else null,
                    if (semPeso) "PESO" else null,
                    if (semRaca) "RAÇA" else null,
                    if (semIdade) "IDADE" else null
                ).joinToString(" • ")
                Aviso.alerta(this, "⚠\nFALTA NO ANTERIOR\n$falta")
                beep()
                return
            }
        }
        // SAIDA: o animal que esta na balanca acabou de ser pesado SEM CHIP e agora o chip foi lido.
        // Pergunta se e o mesmo animal, pra nao contar duas vezes.
        // v9.35 GRAVAR SOZINHO (COM CHIP E SEM CHIP): o peso deste animal ja foi gravado sozinho como SEM CHIP e o chip
        // dele chegou depois, com ele ainda na balanca: o chip entra nessa linha (os dois juntos), sem pergunta.
        val la = linhaAutoSemChip
        if (tipo == "saida" && modoAuto == 2 && la != null && linhaAutoCarga == cargaId && !balancaVazia &&
            la.chip.isBlank() && animais.lastOrNull() === la) {
            porChipNaLinha(chip, la)
            return
        }
        val sc = animalNaBalanca
        if (tipo == "saida" && sc != null && sc.chip.isBlank() && animais.lastOrNull() === sc && mesmoAnimalNaBalanca()) {
            perguntarMesmoAnimal(chip, sc)
            return
        }
        if (tipo == "saida") { segurarChip(chip); return }   // v9.30: na SAIDA o chip espera o OK
        adicionarChip(chip)
    }

    /**
     * v9.37: leitura com 1 numero a menos ou a mais que o cadastro. Devolve o chip CADASTRADO quando existe um so que
     * bate pelo FIM (o leitor perdeu ou repetiu o primeiro numero; ou o cadastro e que ficou sem o primeiro numero),
     * ou a leitura de 16 que comeca com um cadastrado de 15. Nao adivinha quando falta o ULTIMO numero (brincos em
     * sequencia so mudam no ultimo). Devolve null quando nao tem, ou quando tem mais de um.
     */
    private fun chipCadastradoParecido(lido: String): String? {
        if (chipsCadastrados.contains(lido)) return lido
        var achado: String? = null
        for (c in chipsCadastrados) {
            val bate = (c.length == lido.length + 1 && c.endsWith(lido)) ||
                (c.length == lido.length - 1 && (lido.endsWith(c) || (lido.length == 16 && lido.startsWith(c))))
            if (bate) { if (achado != null && achado != c) return null; achado = c }
        }
        return achado
    }

    // Poe o chip lido numa linha nova do lote (as conferencias do chip ja foram feitas no onLinha)
    private fun adicionarChip(chip: String) {
        dlgSemChip?.dismiss()  // o chip chegou: fecha a pergunta PESAR SEM CHIP, se estiver aberta
        val novo = Animal(chip)
        if (tipo == "contagemsimples") novo.confirmado = true  // conta na hora, sem peso
        // Entrada: so o que esta SALVO (verde) ja entra automatico. O resto voce marca depois do chip lido.
        if (tipo == "entrada") {
            if (salvarSexo) novo.sexo = padraoSexo
            if (salvarRaca) novo.raca = padraoRaca
            if (salvarIdade) novo.idade = padraoIdade
        }
        // Peso antes do chip: pega o peso atual da balanca (se for recente). Senao fica vazio e o peso preenche quando chegar.
        val pesoRecente = if (pesoBalanca > 0 && System.currentTimeMillis() - pesoBalancaMs < 4000) pesoBalanca else 0.0
        if (pesoRecente > 0) { novo.peso = fmtKg(pesoRecente); marcarPesoUsado(novo, pesoRecente) }
        animais.add(novo)
        adapter.notifyItemInserted(animais.size - 1)
        b.rvAnimais.scrollToPosition(animais.size - 1)
        atualizarContador()
        beep()
    }

    private fun escolherCadastro(tipoCad: String, titulo: String, cb: (String) -> Unit) {
        val nomes = Cadastros.lista(this, tipoCad)
        if (nomes.isEmpty()) { toast("Nenhum $titulo cadastrado (cadastre no painel do Curral)"); return }
        val arr = nomes.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(titulo)
            .setItems(arr) { _, i -> cb(arr[i]) }
            .setNegativeButton("Fechar", null)
            .show()
    }

    private fun mostrarMotivoSaida() { b.btnMotivoSaida.text = "MOTIVO: " + motivo.ifBlank { "—" } }

    /** v9.38 SAIDA: escolhe o motivo na lista (a mesma do DAR SAIDA do computador) ou digita outro. */
    private fun escolherMotivoSaida(depois: (() -> Unit)?) {
        val lista = Cadastros.motivosSaida(this)
        val itens = (lista + "OUTRO MOTIVO (DIGITAR)").toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("MOTIVO DA SAÍDA")
            .setItems(itens) { _, i ->
                if (i < lista.size) { motivo = lista[i]; mostrarMotivoSaida(); depois?.invoke() }
                else digitarMotivoSaida(depois)
            }
            .setNegativeButton("FECHAR", null)
            .show()
    }

    private fun digitarMotivoSaida(depois: (() -> Unit)?) {
        val et = EditText(this).apply {
            hint = "MOTIVO DA SAÍDA"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            filters = arrayOf(android.text.InputFilter.LengthFilter(60))
        }
        val dpM = resources.displayMetrics.density
        val cont = android.widget.FrameLayout(this)
        cont.setPadding((16 * dpM).toInt(), (8 * dpM).toInt(), (16 * dpM).toInt(), 0)
        cont.addView(et)
        AlertDialog.Builder(this)
            .setTitle("QUAL O MOTIVO DA SAÍDA?")
            .setView(cont)
            .setPositiveButton("OK") { _, _ ->
                val m = et.text.toString().trim().uppercase()
                if (m.isBlank()) { toast("ESCREVA O MOTIVO DA SAÍDA"); return@setPositiveButton }
                motivo = m; mostrarMotivoSaida(); depois?.invoke()
            }
            .setNegativeButton("CANCELAR", null)
            .show()
    }

    private fun beep() {
        try {
            ToneGenerator(AudioManager.STREAM_MUSIC, 80)
                .startTone(ToneGenerator.TONE_PROP_BEEP, 150)
        } catch (_: Exception) {}
    }

    // Marca o campo no ULTIMO chip lido (voce le o chip e depois marca sexo/raca/idade no painel)
    private fun aplicarNoUltimo(campo: String, valor: String) {
        if (tipo != "entrada" || animais.isEmpty()) return
        val ult = animais.last()
        when (campo) {
            "sexo" -> ult.sexo = valor
            "raca" -> ult.raca = valor
            "idade" -> ult.idade = valor
        }
        adapter.notifyItemChanged(animais.size - 1)
        autoOkSeCompleto()
    }

    // OK automatico: quando o ultimo chip fica completo (chip + peso + sexo/raca/idade na entrada), ja confirma sozinho
    private fun autoOkSeCompleto() {
        val ult = animais.lastOrNull() ?: return
        if (ult.confirmado) return
        val semPeso = tipo != "contagemsimples" && (ult.peso.replace(",", ".").toDoubleOrNull() ?: 0.0) <= 0.0
        if (semPeso) return
        if (tipo == "entrada" && (ult.sexo.isBlank() || ult.raca.isBlank() || ult.idade.isBlank())) return
        ult.confirmado = true
        toast(if (ult.chip.isBlank()) "SEM CHIP SALVO ✓" else "CHIP SALVO ✓")
        if (tipo == "entrada") {
            if (!salvarSexo) { padraoSexo = ""; b.btnPadraoSexo.text = "SEXO: —" }
            if (!salvarRaca) { padraoRaca = ""; b.btnPadraoRaca.text = "RAÇA: —" }
            if (!salvarIdade) { padraoIdade = ""; b.btnPadraoIdade.text = "IDADE: —" }
        }
    }

    // Botao EDITAR na linha: limpa o peso daquela linha pra re-pesar (balança) ou digitar o certo
    private fun editarPeso(pos: Int) {
        if (pos !in animais.indices) return
        pesoEditIndex = pos
        animais[pos].peso = ""
        animais[pos].confirmado = false
        adapter.notifyItemChanged(pos)
        atualizarResumoPeso()
        toast("RE-PESE OU DIGITE O PESO DESSA LINHA")
    }

    // OK: confirma o ultimo chip lido (checa se esta completo) e libera o proximo.
    // Depois limpa os campos NAO salvos do painel de cima, pra reselecionar (lote misturado).
    private fun confirmarChip() {
        if (modoSN()) {
            if (toqueDobradoSN()) return
            // v9.37 SIM OU NAO: primeiro responde o animal que ja saiu da balanca e esta esperando (o mais antigo)
            if (espera.isNotEmpty()) { responderEspera(true); return }
            // O animal acabou de sair e a balanca ainda nao contou como vazia: vale o peso que ele teve
            if (balancaConectado && !balancaVazia && !pesoNaBalancaAgora() &&
                cargaGravada != cargaId && cargaNegada != cargaId && cargaEmEspera != cargaId) {
                if (segurarCarga()) { responderEspera(true); return }
            }
        }
        // SAIDA: OK sem chip lido grava o peso da balanca numa linha SEM CHIP (pergunta antes)
        if (tipo == "saida" && chipPendente.isNotBlank()) { gravarChipPendente(false); return }
        if (tipo == "saida" && okSemChip()) return
        if (animais.isEmpty()) {
            if (tipo == "saida") Toast.makeText(this, "NENHUM CHIP LIDO. SEM CHIP: PONHA O ANIMAL NA BALANÇA E APERTE OK", Toast.LENGTH_LONG).show()
            else toast("Nenhum chip lido ainda")
            return
        }
        val ult = animais.last()
        val semPeso = tipo != "contagemsimples" && (ult.peso.replace(",", ".").toDoubleOrNull() ?: 0.0) <= 0.0
        val semSexo = tipo == "entrada" && ult.sexo.isBlank()
        val semRaca = tipo == "entrada" && ult.raca.isBlank()
        val semIdade = tipo == "entrada" && ult.idade.isBlank()
        if (semPeso || semSexo || semRaca || semIdade) {
            val falta = listOfNotNull(
                if (semSexo) "SEXO" else null,
                if (semPeso) "PESO" else null,
                if (semRaca) "RAÇA" else null,
                if (semIdade) "IDADE" else null
            ).joinToString(" • ")
            Aviso.alerta(this, "⚠\nFALTA\n$falta")
            beep()
            return
        }
        val jaEstava = ult.confirmado
        ult.confirmado = true
        beep()
        toast(
            if (jaEstava && tipo == "saida") "ESTE JÁ ESTÁ GRAVADO: ${ult.peso} KG"
            else if (!ult.chip.isBlank()) "CHIP SALVO ✓"
            else "SEM CHIP SALVO ✓"
        )
        // Campos nao salvos (vermelho) limpam pra reselecionar no proximo animal
        if (tipo == "entrada") {
            if (!salvarSexo) { padraoSexo = ""; b.btnPadraoSexo.text = "SEXO: —" }
            if (!salvarRaca) { padraoRaca = ""; b.btnPadraoRaca.text = "RAÇA: —" }
            if (!salvarIdade) { padraoIdade = ""; b.btnPadraoIdade.text = "IDADE: —" }
        }
    }

    // Pinta o botao SALVAR: verde quando salvo (puxa automatico), vermelho quando nao
    private fun pintarSalvar(btn: Button, ativo: Boolean) {
        val cor = ContextCompat.getColor(this, if (ativo) R.color.verde else R.color.vermelho)
        btn.backgroundTintList = android.content.res.ColorStateList.valueOf(cor)
        btn.setTextColor(0xFFFFFFFF.toInt())
    }

    // ---------- SAIDA sem chip (v9.27) ----------
    private fun semPesoValido(a: Animal) = (a.peso.replace(",", ".").toDoubleOrNull() ?: 0.0) <= 0.0

    /** Tem animal na balanca agora (peso recente e acima do minimo). */
    private fun pesoNaBalancaAgora() =
        balancaConectado && pesoBalanca >= pesoMinSemChip && System.currentTimeMillis() - pesoBalancaMs < 4000

    private fun marcarPesoUsado(a: Animal, p: Double) { animalNaBalanca = a; pesoUsadoKg = p; cargaGravada = cargaId }

    /** O peso que esta agora na balanca ja foi gravado numa linha do lote (mesmo animal ainda em cima). */
    private fun mesmoAnimalNaBalanca(): Boolean {
        val a = animalNaBalanca ?: return false
        if (animais.none { it === a }) return false
        return balancaConectado && System.currentTimeMillis() - pesoBalancaMs < 4000
    }

    /** OK na SAIDA sem chip lido. Devolve true quando o OK foi tratado aqui (pergunta ou aviso). */
    private fun okSemChip(): Boolean {
        val ult = animais.lastOrNull()
        // A linha anterior ainda esta sem peso: segue o OK normal, que avisa FALTA PESO
        if (ult != null && semPesoValido(ult)) return false
        // Linha completa que ainda nao foi confirmada (chip lido com o peso ja na balanca, ou peso digitado): o OK normal confirma
        if (ult != null && !ult.confirmado) return false
        // O animal que esta na balanca ja foi gravado numa linha: o OK normal so avisa, nao grava de novo
        if (mesmoAnimalNaBalanca()) return false
        if (compradorSel.isBlank()) {
            Aviso.alerta(this, "⚠\nMARQUE O $rotuloParceiro\nANTES DE PESAR")
            beep()
            return true
        }
        // v9.36, opcao NO OK: COM CHIP E SEM CHIP: com o animal na balanca o OK grava direto, sem pergunta
        if (okDireto && modoAuto == 0 && balancaConectado && pesoNaBalancaAgora()) {
            val (pesoAgora, paradoAgora) = pesoDeAgora()
            perguntaPesoKg = pesoAgora
            perguntaPesoEstavel = paradoAgora
            perguntaCongelada = false
            gravarSemChip()
            return true
        }
        perguntarSemChip()   // mesmo sem peso ainda: a pergunta fica esperando o animal e mostra o peso
        return true
    }

    /** A cada leitura da balanca: guarda o ultimo peso parado do animal, acerta a linha provisoria e a pergunta aberta. */
    private fun acompanharSemChip(p: Double, estavel: Boolean) {
        val vazia = p < pesoMinSemChip
        val agoraMs = System.currentTimeMillis()
        if (vazia) { if (vaziaDesdeMs == 0L) vaziaDesdeMs = agoraMs } else vaziaDesdeMs = 0L
        // v9.35: o animal so "saiu" depois de 0,8 s seguidos abaixo do minimo; um tranco na balanca nao e saida
        val vaziaFirme = vazia && (balancaVazia || agoraMs - vaziaDesdeMs >= vaziaFirmeMs)
        if (!vazia && balancaVazia) {   // subiu um animal na balanca
            cargaId++; cargaDesdeMs = agoraMs; autoPesoKg = 0.0
            cargaLeituras.clear(); cargaParadoMaxKg = 0.0
        }
        val acabouCarga = vaziaFirme && !balancaVazia    // o animal acabou de sair
        if (vaziaFirme) balancaVazia = true else if (!vazia) balancaVazia = false
        // Ultimo peso PARADO do animal que esta na balanca (zera se a balanca esvaziar ou o peso mudar muito)
        if (vazia) pesoEstavelKg = 0.0
        else if (estavel) pesoEstavelKg = p
        else if (pesoEstavelKg > 0 && pesoLonge(p, pesoEstavelKg)) pesoEstavelKg = 0.0
        // v9.37: leituras do animal que esta na balanca (pro peso que fica esperando o SIM ou o NAO depois que ele sai)
        if (!vazia) {
            if (cargaLeituras.size < 900) cargaLeituras.add(p)
            if (estavel && p > cargaParadoMaxKg) cargaParadoMaxKg = p
        }

        // Linha SEM CHIP gravada com a balanca se mexendo: acompanha o peso subindo e acerta quando parar
        val prov = provisorio
        if (prov != null) {
            val idx = animais.indexOfFirst { it === prov }
            val atual = prov.peso.replace(",", ".").toDoubleOrNull() ?: 0.0
            if (idx < 0 || prov.peso != provisorioTexto || p < atual * 0.7) provisorio = null   // apagada, mexida na mao, ou o animal saiu
            else if (estavel || p > atual) {
                prov.peso = fmtKg(p)
                provisorioTexto = prov.peso
                marcarPesoUsado(prov, p)
                if (estavel) provisorio = null
                adapter.notifyItemChanged(idx)
                atualizarResumoPeso()
            }
        }

        // GRAVAR SOZINHO (SAIDA): o peso tem que ficar PARADO por 2 segundos seguidos
        if (tipo == "saida" && (modoAuto != 0 || okDireto)) {   // v9.37: o SIM OU NAO tambem guarda o peso parado 2 segundos
            if (estavel && !vazia) {
                val agoraP = System.currentTimeMillis()
                if (paradoDesdeMs == 0L || kotlin.math.abs(p - paradoRefKg) > 2.0 || agoraP - paradoUltimoMs > 1500) {
                    paradoDesdeMs = agoraP; paradoRefKg = p   // comecou a parar agora (ou o peso mudou, ou ficou sem leitura)
                } else if (agoraP - paradoDesdeMs >= autoParadoMs) {
                    if (p > autoPesoKg) autoPesoKg = p   // v9.35: o peso parado deste animal fica guardado, esperando o chip
                    gravarSozinho()
                }
                paradoUltimoMs = agoraP
            } else {
                paradoDesdeMs = 0L
            }
        }

        if (acabouCarga) {
            val autoLigado = tipo == "saida" && modoAuto != 0
            if (modoSN()) {
                fimDaCargaSN()   // v9.37: sem resposta, o peso (e o chip) deste animal fica esperando o SIM ou o NAO
            } else if (chipPendente.isNotBlank() && chipPendenteCarga <= cargaId) {
                if (autoLigado) {
                    // v9.35 GRAVAR SOZINHO: o chip NAO e apagado quando o animal sai sem gravar (ele pode ter so recuado).
                    // Continua em cima esperando o peso e vale pro animal que subir; o X da faixa descarta.
                    chipPendenteCarga = cargaId + 1
                    if (agoraMs - cargaDesdeMs >= 4000) {
                        Aviso.alerta(this, "⚠\nSAIU SEM GRAVAR\nO PESO NÃO PAROU\nO CHIP CONTINUA EM CIMA")
                        beep()
                    }
                } else {
                    // No OK (GRAVAR SOZINHO desligado): o animal saiu da balanca sem OK, o chip nao vale pro proximo animal
                    descartarChipPendente("⚠\nANIMAL SAIU SEM OK\nCHIP NÃO GRAVADO")
                }
            } else if (autoLigado && modoAuto == 1 && chipPendente.isBlank() && cargaGravada != cargaId && autoPesoKg >= pesoMinSemChip) {
                // SO COM CHIP: o peso parou, o chip nao veio e o animal saiu
                Aviso.alerta(this, "⚠\nSAIU SEM GRAVAR\n${fmtKg(autoPesoKg)} KG SEM CHIP")
                beep()
            }
            autoPesoKg = 0.0
            linhaAutoSemChip = null
        }
        if (tipo == "saida") mostrarChipPendente()

        // Pergunta PESAR SEM CHIP aberta: o peso mostrado e o peso que vai ser gravado
        val d = dlgSemChip
        if (d != null && d.isShowing) {
            if (!perguntaCongelada) {
                val cap = perguntaPesoKg
                if (cap > 0 && p < cap * 0.7) perguntaCongelada = true   // o animal esta saindo: vale o peso que estava
                else if (!vazia && estavel) {
                    // parou: vale o peso parado (um parado bem menor que o parado ja pego e o animal saindo: nao vale)
                    if (!perguntaPesoEstavel || p >= cap * 0.9) { perguntaPesoKg = p; perguntaPesoEstavel = true }
                } else if (!vazia && p > cap && (!perguntaPesoEstavel || pesoLonge(p, cap))) {
                    perguntaPesoKg = p; perguntaPesoEstavel = false   // ainda entrando/se mexendo: acompanha o peso subindo
                }
            }
            d.setMessage(textoSemChip())
            d.getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled = perguntaPesoKg > 0 || !balancaConectado
        }
    }

    /** Diferenca grande demais pra ser o mesmo animal parado (mais de 10 kg e mais de 10%). */
    private fun pesoLonge(a: Double, ref: Double) = kotlin.math.abs(a - ref) > maxOf(10.0, ref * 0.10)

    private fun textoSemChip(): String = when {
        perguntaPesoKg > 0 && (perguntaPesoEstavel || perguntaCongelada) -> "PESO: ${fmtKg(perguntaPesoKg)} KG"
        perguntaPesoKg > 0 -> "PESO: ${fmtKg(perguntaPesoKg)} KG\n\nA BALANÇA ESTÁ SE MEXENDO.\nSE PARAR, O PESO SE ACERTA SOZINHO."
        !balancaConectado -> "BALANÇA DESLIGADA.\n\nENTRA UMA LINHA SEM CHIP PARA DIGITAR O PESO."
        else -> "ESPERANDO O ANIMAL NA BALANÇA...\n\nO PESO APARECE AQUI."
    }

    private fun perguntarSemChip() {
        if (dlgSemChip?.isShowing == true) return
        // Peso que vai ser gravado: o peso PARADO deste animal; se ainda nao parou, o peso do momento
        perguntaCongelada = false
        val (pesoAgora, paradoAgora) = pesoDeAgora()
        perguntaPesoKg = pesoAgora
        perguntaPesoEstavel = paradoAgora
        val d = AlertDialog.Builder(this)
            .setTitle("PESAR SEM CHIP?")
            .setMessage(textoSemChip())
            .setPositiveButton("GRAVAR SEM CHIP") { _, _ -> gravarSemChip() }
            .setNegativeButton("NÃO", null)
            .setOnDismissListener { dlg -> if (dlgSemChip === dlg) dlgSemChip = null }
            .show()
        dlgSemChip = d
        // Letras grandes: e pra apertar no curral
        d.findViewById<android.widget.TextView>(android.R.id.message)?.textSize = 22f
        d.getButton(AlertDialog.BUTTON_POSITIVE)?.textSize = 18f
        d.getButton(AlertDialog.BUTTON_NEGATIVE)?.textSize = 18f
        d.getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled = perguntaPesoKg > 0 || !balancaConectado
    }

    private fun gravarSemChip() {
        val ult = animais.lastOrNull()
        if (ult != null && semPesoValido(ult)) {
            Aviso.alerta(this, "⚠\nFALTA NO ANTERIOR\nPESO")
            beep()
            return
        }
        val p = perguntaPesoKg  // o peso que a pergunta mostrou (0 = balanca desligada: digita na linha)
        if (p <= 0 && balancaConectado) {
            Aviso.alerta(this, "⚠\nSEM PESO NA BALANÇA\nNADA FOI GRAVADO")
            beep()
            return
        }
        val novo = Animal("")   // chip vazio = SEM CHIP
        if (p > 0) { novo.peso = fmtKg(p); novo.confirmado = true }
        animais.add(novo)
        if (p > 0 && !perguntaCongelada) {
            marcarPesoUsado(novo, p)   // o animal ainda esta na balanca
            // Peso pego com a balanca se mexendo: se parar com o mesmo animal em cima, o peso da linha se acerta
            if (!perguntaPesoEstavel) { provisorio = novo; provisorioTexto = novo.peso }
        }
        adapter.notifyItemInserted(animais.size - 1)
        b.rvAnimais.scrollToPosition(animais.size - 1)
        atualizarContador()
        beep()
        toast(if (p > 0) "SEM CHIP SALVO ✓" else "SEM CHIP: DIGITE O PESO NA LINHA")
    }

    // O animal foi pesado SEM CHIP e, ainda na balanca, o chip dele foi lido
    private fun perguntarMesmoAnimal(chip: String, sc: Animal) {
        if (dlgMesmoAnimal?.isShowing == true) return
        dlgSemChip?.dismiss()
        val d = AlertDialog.Builder(this)
            .setTitle("É O MESMO ANIMAL?")
            .setMessage("VOCÊ PESOU AGORA UM ANIMAL SEM CHIP (${sc.peso} KG).\n\nO CHIP LIDO É DESSE ANIMAL?")
            .setPositiveButton("SIM, É O MESMO") { _, _ -> porChipNaLinha(chip, sc) }
            .setNegativeButton("NÃO, É OUTRO") { _, _ -> if (animais.none { it.chip == chip }) segurarChip(chip) }
            .setCancelable(false)
            .setOnDismissListener { dlg -> if (dlgMesmoAnimal === dlg) dlgMesmoAnimal = null }
            .show()
        dlgMesmoAnimal = d
        d.findViewById<android.widget.TextView>(android.R.id.message)?.textSize = 20f
        d.getButton(AlertDialog.BUTTON_POSITIVE)?.textSize = 17f
        d.getButton(AlertDialog.BUTTON_NEGATIVE)?.textSize = 17f
        beep()
    }

    private fun porChipNaLinha(chip: String, sc: Animal) {
        if (animais.any { it.chip == chip }) return
        val idx = animais.indexOfFirst { it === sc }
        if (idx < 0) { segurarChip(chip); return }
        val comChip = sc.copy(chip = chip)
        animais[idx] = comChip
        if (animalNaBalanca === sc) animalNaBalanca = comChip
        if (provisorio === sc) provisorio = comChip
        if (linhaAutoSemChip === sc) linhaAutoSemChip = null
        adapter.notifyItemChanged(idx)
        beep()
        toast("CHIP COLOCADO NA LINHA ✓")
    }

    // ---------- SAIDA: chip em cima esperando o OK (v9.30) ----------
    /** O peso do animal que esta na balanca agora: o parado; se ainda nao parou, o do momento. Devolve (peso, parado). */
    private fun pesoDeAgora(): Pair<Double, Boolean> = when {
        !pesoNaBalancaAgora() -> Pair(0.0, false)
        pesoBalancaEstavel -> Pair(pesoBalanca, true)
        pesoEstavelKg >= pesoMinSemChip && !pesoLonge(pesoBalanca, pesoEstavelKg) -> Pair(pesoEstavelKg, true)
        else -> Pair(pesoBalanca, false)
    }

    private fun mostrarChipPendente() {
        // v9.35: com o GRAVAR SOZINHO ligado a faixa diz o que ja tem (chip ou peso parado) e o que esta esperando
        val auto = tipo == "saida" && modoAuto != 0 && balancaConectado
        // v9.37 SIM OU NAO: a faixa mostra o animal que esta esperando resposta. Laranja = ja saiu da balanca.
        val sn = modoSN()
        val e = if (sn) espera.firstOrNull() else null
        val naBalanca = sn && balancaConectado && !balancaVazia && cargaGravada != cargaId && cargaEmEspera != cargaId
        val texto = when {
            e != null ->
                "JÁ SAIU DA BALANÇA: ${fmtKg(e.pesoKg)} KG" + (if (!e.parado) " (NÃO PAROU)" else "") + "\n" +
                    (if (e.chip.isBlank()) "SEM CHIP" else "CHIP ${e.chip}") + "\nGRAVAR? SIM OU NÃO" +
                    (if (espera.size > 1) "   (MAIS ${espera.size - 1} ESPERANDO)" else "")
            naBalanca && cargaNegada == cargaId -> "ESTE ANIMAL: NÃO GRAVAR\n(O SIM GRAVA ASSIM MESMO)"
            naBalanca -> {
                val (pp, parado) = if (pesoNaBalancaAgora()) pesoDeAgora() else pesoDaCarga()
                val chipDele = if (chipPendente.isNotBlank() && chipPendenteCarga <= cargaId) chipPendente else ""
                "NA BALANÇA: ${fmtKg(pp)} KG" + (if (!parado) " (SE MEXENDO)" else "") + "\n" +
                    (if (chipDele.isBlank()) "SEM CHIP" else "CHIP $chipDele") + "\nGRAVAR? SIM OU NÃO"
            }
            sn && chipPendente.isNotBlank() && balancaConectado -> "CHIP LIDO: $chipPendente\nESPERANDO O ANIMAL NA BALANÇA"
            chipPendente.isNotBlank() && auto ->
                "CHIP LIDO: $chipPendente\n" +
                    (if (balancaVazia || chipPendenteCarga > cargaId) "ESPERANDO O ANIMAL NA BALANÇA" else "ESPERANDO O PESO PARAR (OU TOQUE AQUI)")
            chipPendente.isNotBlank() -> "CHIP LIDO: $chipPendente\nTOQUE AQUI OU NO OK PARA GRAVAR"
            auto && modoAuto == 1 && !balancaVazia && cargaGravada != cargaId && autoPesoKg >= pesoMinSemChip ->
                "PESO PARADO: ${fmtKg(autoPesoKg)} KG • ESPERANDO O CHIP\n(TOQUE AQUI PARA GRAVAR SEM CHIP)"
            else -> ""
        }
        if (texto == textoEspera) return
        textoEspera = texto
        if (texto.isEmpty()) { b.rowChipPendente.visibility = android.view.View.GONE; return }
        // no SIM OU NAO a primeira linha (o peso) fica maior
        if (e != null || naBalanca) {
            val sp = android.text.SpannableString(texto)
            val fim1 = texto.indexOf('\n').let { if (it < 0) texto.length else it }
            sp.setSpan(android.text.style.RelativeSizeSpan(1.35f), 0, fim1, 0)
            b.tvChipPendente.text = sp
        } else {
            b.tvChipPendente.text = texto
        }
        b.rowChipPendente.setBackgroundColor(android.graphics.Color.parseColor(if (e != null) "#FFB74D" else "#FFF176"))
        b.btnChipDescartar.visibility = if (chipPendente.isNotBlank() && !sn) android.view.View.VISIBLE else android.view.View.GONE
        b.rowChipPendente.visibility = android.view.View.VISIBLE
    }

    /** O chip lido fica em cima; o ultimo chip lido e o que vale. So vai pra lista no OK. */
    private fun segurarChip(chip: String) {
        if (chip == chipPendente) return
        dlgSemChip?.dismiss()   // o chip chegou: fecha a pergunta PESAR SEM CHIP, se estiver aberta
        chipPendente = chip
        // Animal ainda nao gravado em cima da balanca: o chip e dele. Senao (balanca vazia ou o anterior ja gravado): e do proximo
        val emCima = balancaConectado && !balancaVazia && System.currentTimeMillis() - pesoBalancaMs < 4000
        chipPendenteCarga = if (emCima && cargaGravada != cargaId) cargaId else cargaId + 1
        mostrarChipPendente()
        beep()
        // v9.35 GRAVAR SOZINHO: se o peso deste animal ja ficou parado, agora tem os dois: grava na hora
        if (modoAuto != 0) gravarSozinho()
    }

    // ---------- SAIDA: SIM OU NAO, o peso fica esperando a resposta (v9.37) ----------
    private fun modoSN() = tipo == "saida" && modoAuto == 0 && okDireto

    /** Toque dobrado no SIM ou no NAO (menos de um terco de segundo depois do anterior): nao vale, pra nao responder pelo animal seguinte. */
    private fun toqueDobradoSN(): Boolean {
        val agora = System.currentTimeMillis()
        if (agora - respostaMs < 350) return true
        respostaMs = agora
        return false
    }

    /** O peso do animal que esta (ou acabou de estar) na balanca: o parado; se nunca parou, o do meio das leituras com ele inteiro em cima. */
    private fun pesoDaCarga(): Pair<Double, Boolean> {
        val maior = cargaLeituras.maxOrNull() ?: 0.0
        // Peso parado so vale se for do animal inteiro (um parado bem menor que a maior leitura foi com ele subindo)
        if (autoPesoKg >= pesoMinSemChip && autoPesoKg >= maior * 0.85) return Pair(autoPesoKg, true)
        if (cargaParadoMaxKg >= pesoMinSemChip && cargaParadoMaxKg >= maior * 0.85) return Pair(cargaParadoMaxKg, true)
        val cheias = cargaLeituras.filter { it >= maior * 0.6 }.sorted()
        if (cheias.isEmpty()) return Pair(0.0, false)
        return Pair(cheias[cheias.size / 2], false)
    }

    /** Poe o animal que esta (ou acabou de estar) na balanca na fila de espera. Devolve false se nao tem peso que sirva. */
    private fun segurarCarga(): Boolean {
        val (pk, parado) = pesoDaCarga()
        // encostou e saiu rapido, sem o peso parar: nao e pesagem
        if (pk < pesoMinSemChip || (!parado && cargaLeituras.size < 4)) return false
        val chipDele = if (chipPendente.isNotBlank() && chipPendenteCarga <= cargaId) chipPendente else ""
        espera.add(Espera(chipDele, pk, parado))
        cargaEmEspera = cargaId
        if (chipDele.isNotBlank()) chipPendente = ""   // o chip vai junto com o peso dele
        dlgSemChip?.dismiss()
        beep()
        return true
    }

    /** SIM OU NAO: o animal saiu da balanca. Sem resposta, o peso dele (e o chip) fica esperando o SIM ou o NAO. */
    private fun fimDaCargaSN() {
        val temChipDele = chipPendente.isNotBlank() && chipPendenteCarga <= cargaId
        if (cargaGravada == cargaId || cargaNegada == cargaId || cargaEmEspera == cargaId) {
            if (temChipDele) chipPendente = ""   // chip lido de novo depois da resposta: nao vale pro proximo animal
            return
        }
        // Sem peso que sirva (so encostou): o chip lido continua em cima pro animal que subir
        if (!segurarCarga() && temChipDele) chipPendenteCarga = cargaId + 1
    }

    /** Responde o animal mais antigo que esta esperando: SIM grava a linha com o peso que ele teve; NAO nao grava. */
    private fun responderEspera(sim: Boolean) {
        val e = espera.firstOrNull() ?: return
        if (sim) {
            if (compradorSel.isBlank()) {
                Aviso.alerta(this, "⚠\nMARQUE O $rotuloParceiro\nANTES DE PESAR")
                beep()
                return
            }
            val ult = animais.lastOrNull()
            if (ult != null && semPesoValido(ult)) {
                Aviso.alerta(this, "⚠\nFALTA NO ANTERIOR\nPESO")
                beep()
                return
            }
            espera.removeAt(0)
            if (e.chip.isNotBlank() && animais.any { it.chip == e.chip }) {
                toast("Chip já no lote")
            } else {
                val novo = Animal(e.chip)
                novo.peso = fmtKg(e.pesoKg)
                novo.confirmado = true
                animais.add(novo)   // o animal ja saiu: nao marca como "o que esta na balanca"
                adapter.notifyItemInserted(animais.size - 1)
                b.rvAnimais.scrollToPosition(animais.size - 1)
                atualizarContador()
                beep()
                toast(if (e.chip.isBlank()) "SEM CHIP SALVO ✓" else "CHIP SALVO ✓")
            }
        } else {
            espera.removeAt(0)
            val hora = SimpleDateFormat("HH:mm", Locale("pt", "BR")).format(Date())
            b.tvStatus.text = "NÃO GRAVADO $hora: " + (if (e.chip.isBlank()) "SEM CHIP" else e.chip) + " • ${fmtKg(e.pesoKg)} KG"
            toast("NÃO GRAVADO")
        }
        mostrarChipPendente()
    }

    /** Botao NAO: nao grava o animal que esta esperando resposta (o que ja saiu; senao o que esta na balanca; senao o chip lido). */
    private fun responderNao() {
        if (!modoSN()) return
        if (toqueDobradoSN()) return
        if (espera.isNotEmpty()) { responderEspera(false); return }
        if (balancaConectado && !balancaVazia && cargaGravada != cargaId && cargaNegada != cargaId && cargaEmEspera != cargaId) {
            val (pp, _) = if (pesoNaBalancaAgora()) pesoDeAgora() else pesoDaCarga()
            val chipDele = if (chipPendente.isNotBlank() && chipPendenteCarga <= cargaId) chipPendente else ""
            cargaNegada = cargaId
            if (chipDele.isNotBlank()) chipPendente = ""
            dlgSemChip?.dismiss()
            val hora = SimpleDateFormat("HH:mm", Locale("pt", "BR")).format(Date())
            b.tvStatus.text = "NÃO GRAVADO $hora: " + (if (chipDele.isBlank()) "SEM CHIP" else chipDele) + " • ${fmtKg(pp)} KG"
            toast("NÃO GRAVADO")
            mostrarChipPendente()
            return
        }
        if (chipPendente.isNotBlank()) { descartarChipPendente(null); toast("CHIP DESCARTADO"); return }
        toast("NADA ESPERANDO RESPOSTA")
    }

    private fun descartarChipPendente(aviso: String?) {
        if (chipPendente.isBlank()) return
        chipPendente = ""
        mostrarChipPendente()
        if (aviso != null) { Aviso.alerta(this, aviso); beep() }
    }

    private fun perguntarDescartarChip() {
        if (chipPendente.isBlank()) return
        AlertDialog.Builder(this)
            .setTitle("DESCARTAR O CHIP LIDO?")
            .setMessage("CHIP $chipPendente\n\nELE NÃO VAI PARA A LISTA.")
            .setPositiveButton("DESCARTAR") { _, _ -> descartarChipPendente(null) }
            .setNegativeButton("NÃO", null)
            .show()
    }

    /** OK com chip em cima: grava a linha com o chip e o peso que esta na balanca agora. */
    private fun gravarChipPendente(forcar: Boolean, pesoAuto: Double = 0.0) {
        val chip = chipPendente
        if (chip.isBlank()) return
        if (animais.any { it.chip == chip }) { descartarChipPendente(null); toast("Chip já no lote"); return }
        val ult = animais.lastOrNull()
        if (ult != null && semPesoValido(ult)) {
            Aviso.alerta(this, "⚠\nFALTA NO ANTERIOR\nPESO")
            beep()
            return
        }
        if (compradorSel.isBlank()) {
            Aviso.alerta(this, "⚠\nMARQUE O $rotuloParceiro\nANTES DE PESAR")
            beep()
            return
        }
        var p = 0.0
        var parado = false
        if (pesoAuto > 0) {
            p = pesoAuto      // GRAVAR SOZINHO: o peso parado deste animal, que estava guardado esperando o chip
            parado = true
        } else if (balancaConectado) {
            if (!pesoNaBalancaAgora()) {
                Aviso.alerta(this, "⚠\nSEM PESO NA BALANÇA\nNADA FOI GRAVADO")
                beep()
                return
            }
            // A balanca nao esvaziou desde o ultimo animal gravado: pergunta antes, pra nao gravar dois chips com o mesmo peso
            if (!forcar && mesmoAnimalNaBalanca()) { perguntarOutroAnimal(); return }
            val (pp, est) = pesoDeAgora()
            p = pp
            parado = est
        }
        val novo = Animal(chip)
        if (p > 0) { novo.peso = fmtKg(p); novo.confirmado = true }
        animais.add(novo)
        if (p > 0) {
            marcarPesoUsado(novo, p)
            // Peso pego com a balanca se mexendo: se parar com o mesmo animal em cima, o peso da linha se acerta
            if (!parado) { provisorio = novo; provisorioTexto = novo.peso }
        }
        chipPendente = ""
        mostrarChipPendente()
        adapter.notifyItemInserted(animais.size - 1)
        b.rvAnimais.scrollToPosition(animais.size - 1)
        atualizarContador()
        beep()
        toast(if (p > 0) "CHIP SALVO ✓" else "CHIP NA LINHA: DIGITE O PESO")
    }

    private fun perguntarOutroAnimal() {
        val a = animalNaBalanca
        AlertDialog.Builder(this)
            .setTitle("É OUTRO ANIMAL?")
            .setMessage("A BALANÇA NÃO ESVAZIOU DESDE O ÚLTIMO ANIMAL GRAVADO (${a?.peso ?: ""} KG).\n\nGRAVAR O CHIP $chipPendente COM O PESO DE AGORA?")
            .setPositiveButton("SIM, GRAVAR") { _, _ -> gravarChipPendente(true) }
            .setNegativeButton("NÃO", null)
            .show()
    }

    // ---------- SAIDA: GRAVAR SOZINHO com o peso parado (v9.33) ----------
    // v9.36: 4 jeitos de gravar na SAIDA. Os dois primeiros no OK; os dois ultimos sozinho (peso parado 2 segundos).
    // v9.37: o segundo virou SIM OU NAO (o peso fica esperando a resposta, mesmo depois de o animal sair da balanca).
    private val nomesModo = arrayOf("NO OK (SEM CHIP PERGUNTA)", "SIM OU NÃO: COM CHIP E SEM CHIP", "SOZINHO: SÓ COM CHIP", "SOZINHO: COM CHIP E SEM CHIP")

    private fun modoEscolhido(): Int = when {
        modoAuto == 1 -> 2
        modoAuto == 2 -> 3
        okDireto -> 1
        else -> 0
    }

    private fun mostrarModoAuto() {
        b.btnAuto.text = "GRAVAR: " + nomesModo[modoEscolhido()]
        b.btnAuto.backgroundTintList = ContextCompat.getColorStateList(
            this, if (modoAuto == 0) android.R.color.darker_gray else R.color.verde
        )
        b.btnAuto.setTextColor(0xFFFFFFFF.toInt())
        // v9.37: na opcao SIM OU NAO o OK vira SIM e aparece o NAO do lado
        b.btnOk.text = if (modoSN()) "SIM" else "OK"
        b.btnNao.visibility = if (modoSN()) android.view.View.VISIBLE else android.view.View.GONE
    }

    private fun escolherModoAuto() {
        AlertDialog.Builder(this)
            .setTitle("COMO GRAVAR (SOZINHO = PESO PARADO 2 SEGUNDOS)")
            .setSingleChoiceItems(nomesModo, modoEscolhido()) { d, i ->
                if (espera.isNotEmpty() && i != 1) {   // tem peso esperando resposta: responde antes de mudar
                    d.dismiss()
                    Aviso.alerta(this, "⚠\nRESPONDA SIM OU NÃO\nANTES DE MUDAR")
                    beep()
                    return@setSingleChoiceItems
                }
                modoAuto = when (i) { 2 -> 1; 3 -> 2; else -> 0 }
                okDireto = i == 1
                paradoDesdeMs = 0L
                prefs.edit().putInt("saidaAuto", modoAuto).putBoolean("saidaOkDireto", okDireto).apply()
                mostrarModoAuto()
                mostrarChipPendente()
                d.dismiss()
            }
            .setNegativeButton("FECHAR", null)
            .show()
    }

    /**
     * GRAVAR SOZINHO (v9.35): grava sem OK quando tem os dois juntos, o peso PARADO 2 segundos deste animal e o chip dele,
     * venha qual vier primeiro (chamado quando o peso para e quando o chip chega). Na opcao COM CHIP E SEM CHIP o peso
     * parado sem chip grava como SEM CHIP, e o chip que chegar com o animal ainda na balanca entra nessa linha.
     */
    private fun gravarSozinho() {
        if (tipo != "saida" || modoAuto == 0) return
        if (cargaGravada == cargaId || mesmoAnimalNaBalanca()) return   // este animal ja foi gravado
        if (balancaVazia) return                                          // nao tem animal na balanca
        if (dlgSemChip?.isShowing == true || dlgMesmoAnimal?.isShowing == true) return   // pergunta aberta: espera a resposta
        val ult = animais.lastOrNull()
        if (ult != null && semPesoValido(ult)) return   // linha anterior esperando o peso
        val p = autoPesoKg
        if (p < pesoMinSemChip) return                  // o peso deste animal ainda nao ficou parado 2 segundos
        // O peso guardado tem que ser do animal inteiro: se a balanca agora marca bem MAIS, ele ainda estava subindo
        if (pesoBalanca > p && pesoLonge(pesoBalanca, p)) return
        val temChip = chipPendente.isNotBlank() && chipPendenteCarga <= cargaId
        if (!temChip && modoAuto != 2) return           // SO COM CHIP: o peso parado fica guardado esperando o chip
        if (compradorSel.isBlank()) {
            if (avisouClienteCarga != cargaId) {
                avisouClienteCarga = cargaId
                Aviso.alerta(this, "⚠\nMARQUE O $rotuloParceiro\nPARA GRAVAR")
                beep()
            }
            return
        }
        if (temChip) {
            gravarChipPendente(true, p)
        } else {
            perguntaPesoKg = p
            perguntaPesoEstavel = true
            perguntaCongelada = false
            val antes = animais.size
            gravarSemChip()
            if (animais.size == antes + 1) { linhaAutoSemChip = animais.last(); linhaAutoCarga = cargaId }
        }
    }

    // ---------- Lote ----------
    private fun removerAnimal(pos: Int) {
        if (pos < 0 || pos >= animais.size) return
        animais.removeAt(pos)
        adapter.notifyItemRemoved(pos)
        adapter.notifyItemRangeChanged(pos, animais.size - pos)
        atualizarContador()
    }

    private fun limparLote() {
        if (animais.isEmpty()) return
        AlertDialog.Builder(this)
            .setTitle("Limpar lote")
            .setMessage("Apagar todos os ${animais.size} animais da lista?")
            .setPositiveButton("Apagar") { _, _ ->
                animais.clear(); adapter.notifyDataSetChanged(); atualizarContador()
                descartarChipPendente(null)
                espera.clear(); mostrarChipPendente()
            }
            .setNegativeButton("Não", null).show()
    }

    private fun atualizarContador() {
        b.tvContador.text = "Animais: ${animais.size}"
        atualizarResumoPeso()
    }

    private fun atualizarResumoPeso() {
        var total = 0.0; var n = 0
        for (a in animais) {
            val p = a.peso.replace(",", ".").toDoubleOrNull()
            if (p != null && p > 0) { total += p; n++ }
        }
        val media = if (n > 0) total / n else 0.0
        b.tvPesoResumo.text = "PESO TOTAL: ${fmtKg(total)} kg   •   MÉDIO: ${fmtKg(media)} kg"
        // Total e media tambem em arroba (peso dividido por 30): SAIDA (v9.31), ENTRADA e CONTAGEM GERAL (v9.32)
        if (tipo == "saida" || tipo == "entrada" || tipo == "contagem") {
            b.tvArrobaResumo.visibility = android.view.View.VISIBLE
            b.tvArrobaResumo.text = "TOTAL: ${fmtArroba(total / kgPorArroba)} @   •   MÉDIA: ${fmtArroba(media / kgPorArroba)} @"
        }
        // v9.39 SAIDA: MAIOR PESO e MENOR PESO do lote (a mais pesada e a mais leve entre os animais ja gravados na lista),
        // ao lado do total e da media. Muda sozinho a cada animal gravado, apagado ou com o peso corrigido.
        if (tipo == "saida") {
            val (maior, menor) = ResumoPeso.maiorMenor(animais.map { it.peso })
            b.tvMaiorPeso.visibility = android.view.View.VISIBLE
            b.tvMenorPeso.visibility = android.view.View.VISIBLE
            b.tvMaiorPeso.text = "MAIOR PESO: ${fmtKg(maior)} kg"
            b.tvMenorPeso.text = "MENOR PESO: ${fmtKg(menor)} kg"
        }
    }

    private val kgPorArroba = 30.0
    private fun fmtArroba(v: Double) = String.format(Locale("pt", "BR"), "%.2f", v)

    private fun fmtKg(v: Double) =
        if (v == Math.floor(v)) v.toLong().toString()
        else String.format(Locale("pt", "BR"), "%.1f", v)

    private fun fecharLote() {
        // SAIDA: tem chip lido em cima esperando o OK. Avisa antes de enviar, pra ele nao ficar de fora sem querer
        // v9.37 SIM OU NAO: tem peso esperando resposta (animal que ja saiu, ou o que esta na balanca)
        if (modoSN() && (espera.isNotEmpty() ||
                (balancaConectado && !balancaVazia && cargaGravada != cargaId && cargaNegada != cargaId && cargaEmEspera != cargaId))) {
            Aviso.alerta(this, "⚠\nTEM PESO ESPERANDO\nRESPONDA SIM OU NÃO")
            beep()
            return
        }
        if (tipo == "saida" && chipPendente.isNotBlank()) {
            Aviso.alerta(this, if (modoSN()) "⚠\nTEM CHIP LIDO ESPERANDO\nAPERTE SIM OU NÃO" else "⚠\nTEM CHIP LIDO ESPERANDO O OK\nAPERTE OK, OU O ✕ PARA DESCARTAR")
            beep()
            return
        }
        if (animais.isEmpty()) { toast("Nenhum animal no lote"); return }
        // Trava: so envia com TODOS os campos preenchidos (todo animal precisa de peso valido)
        // Contagem (INDEA) nao tem peso: pula essa trava
        if (tipo != "contagemsimples") {
            val semPeso = animais.count { (it.peso.replace(",", ".").toDoubleOrNull() ?: 0.0) <= 0.0 }
            if (semPeso > 0) {
                toast("Preencha o peso de todos antes de enviar ($semPeso sem peso)")
                return
            }
        }
        // Na entrada, todo animal precisa ter MACHO ou FÊMEA marcado
        if (tipo == "entrada") {
            val semSexo = animais.count { it.sexo.isBlank() }
            if (semSexo > 0) { toast("Marque MACHO (M) ou FÊMEA (F) de todos ($semSexo sem marcar)"); return }
            val semRaca = animais.count { it.raca.isBlank() }
            if (semRaca > 0) { toast("Selecione a RAÇA de todos ($semRaca sem raça)"); return }
            val semIdade = animais.count { it.idade.isBlank() }
            if (semIdade > 0) { toast("Selecione a IDADE de todos ($semIdade sem idade)"); return }
            if (compradorSel.isBlank()) { toast("Marque o $rotuloParceiro"); return }
        }
        if (tipo == "saida" && compradorSel.isBlank()) { toast("Marque o $rotuloParceiro"); return }
        // v9.38 SAIDA: nao envia sem MOTIVO. Abre a lista na hora; escolhido o motivo, segue pro envio.
        if (tipo == "saida" && motivo.isBlank()) { escolherMotivoSaida { fecharLote() }; return }
        if (tipo == "contagemsimples" && b.etMotivo.text.toString().trim().isBlank()) { toast("Escreva o NOME DO LOTE"); return }
        if (!Sync.temToken(this)) { abrirConfig(); toast("CONFIGURE O TOKEN DE SINCRONIZAÇÃO"); return }
        // Pesagem de rotina: no envio pergunta MOTIVO e CÓDIGO (código já vem aleatório)
        if (tipo == "pesagem") {
            val dp2 = resources.displayMetrics.density
            val pad = (16 * dp2).toInt()
            val ll = android.widget.LinearLayout(this)
            ll.orientation = android.widget.LinearLayout.VERTICAL
            ll.setPadding(pad, (8 * dp2).toInt(), pad, 0)
            val etMot = android.widget.EditText(this)
            etMot.hint = "Motivo da pesagem"
            etMot.inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            val etCod = android.widget.EditText(this)
            etCod.hint = "Código do lote"
            etCod.inputType = android.text.InputType.TYPE_CLASS_NUMBER
            etCod.setText(Lote.aleatorio())
            ll.addView(etMot); ll.addView(etCod)
            AlertDialog.Builder(this)
                .setTitle("Fechar lote")
                .setMessage("Enviar ${animais.size} animais?")
                .setView(ll)
                .setPositiveButton("Enviar") { _, _ ->
                    val mot = etMot.text.toString().trim()
                    if (mot.isBlank()) { toast("Escreva o MOTIVO da pesagem"); return@setPositiveButton }
                    b.etMotivo.setText(mot)
                    b.etCodigo.setText(etCod.text.toString().trim().ifBlank { Lote.aleatorio() })
                    enviar()
                }
                .setNegativeButton("Não", null).show()
            return
        }
        val et = android.widget.EditText(this)
        et.hint = "Observação (opcional)"
        et.setText(observacao)
        val dp = resources.displayMetrics.density
        val m = (16 * dp).toInt()
        val cont = android.widget.FrameLayout(this)
        cont.setPadding(m, (8 * dp).toInt(), m, 0)
        cont.addView(et)
        val nSemChip = animais.count { it.chip.isBlank() }
        AlertDialog.Builder(this)
            .setTitle("Fechar lote")
            .setMessage("Enviar ${animais.size} animais?" + (if (nSemChip > 0) "\n$nSemChip SEM CHIP" else "") +
                (if (tipo == "saida") "\n\nMOTIVO: $motivo\n$rotuloParceiro: $compradorSel" else ""))
            .setView(cont)
            .setPositiveButton("Enviar") { _, _ -> observacao = et.text.toString().trim(); enviar() }
            .setNegativeButton("Não", null).show()
    }

    private fun enviar() {
        val body = JSONObject()
        body.put("tipo", tipo)
        val motivoFinal = if (tipo == "pesagem" || tipo == "contagemsimples") b.etMotivo.text.toString().trim() else motivo
        if (motivoFinal.isNotBlank()) body.put("motivo", motivoFinal)
        val codigoLote = b.etCodigo.text.toString().trim()
        // v9.38: na SAIDA o numero do lote e dado pelo SERVIDOR; o aplicativo nao manda mais o dele (02, 03...)
        if (codigoLote.isNotBlank() && tipo != "saida") body.put("codigo", codigoLote)
        if (observacao.isNotBlank()) body.put("observacao", observacao)
        val resp = Session.nome(this)
        if (resp.isNotBlank()) body.put("responsavel", resp)
        if (compradorSel.isNotBlank()) body.put("comprador", compradorSel)
        body.put("data", SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.time))
        body.put("registradoEm", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(Date()))
        val arr = JSONArray()
        for (a in animais) {
            val o = JSONObject()
            o.put("chip", a.chip)
            if (a.chip.isBlank()) o.put("semChip", true)
            o.put("peso", a.peso.replace(",", ".").toDoubleOrNull() ?: 0.0)
            if (tipo == "entrada") { o.put("sexo", a.sexo); o.put("raca", a.raca); o.put("idade", a.idade) }
            arr.put(o)
        }
        body.put("animais", arr)

        val chipsEnviados = animais.map { it.chip }

        // v9.34: o lote e guardado no aparelho e a lista ja e limpa na hora; o envio nao depende mais de ter internet agora
        b.btnFechar.isEnabled = false
        b.tvStatus.text = "GUARDANDO O LOTE..."
        var qtd = 0
        Sync.enviarOuGuardar(this, body, aoGuardar = {
            // Entrada: marca os chips como cadastrados JA no aparelho, pra nao virar nascimento/entrada de novo
            if (tipo == "entrada") {
                Chips.adicionarLocal(this, chipsEnviados)
                chipsCadastrados.addAll(chipsEnviados)
            }
            // Saida: tira os chips do rebanho JA no aparelho (nao contam mais)
            if (tipo == "saida") {
                Chips.removerLocal(this, chipsEnviados)
                chipsCadastrados.removeAll(chipsEnviados.toSet())
            }
            qtd = animais.size
            ultimoEnvioId = body.optString("envioId")
            animais.clear(); adapter.notifyDataSetChanged(); atualizarContador()
            descartarChipPendente(null)
            // Lote guardado: avança o código pro próximo (01 -> 02...). Pesagem usa código aleatório, nao mexe no contador.
            if (tipo != "pesagem" && tipo != "saida") {
                Lote.usado(this, codigoLote)
                b.etCodigo.setText(Lote.proximo(this))
            }
            b.btnFechar.isEnabled = true
            b.tvStatus.text = "LOTE GUARDADO. ENVIANDO..."
        }) { r ->
            if (isFinishing || isDestroyed) return@enviarOuGuardar
            when (r) {
                Sync.Envio.ERRO -> {
                    b.btnFechar.isEnabled = true
                    b.tvStatus.text = "NÃO CONSEGUI GUARDAR O LOTE"
                    toast("Não consegui guardar o lote. A lista continua na tela, tente de novo.")
                }
                Sync.Envio.ENVIADO -> {
                    esperandoFila = false
                    val loteSrv = Fila.codigoDoServidor(ultimoEnvioId)
                    b.tvStatus.text = "ENVIADO E SALVO" + (if (loteSrv.isNotBlank()) " • LOTE $loteSrv" else "")
                    avisoGrandeEnviado(qtd, loteSrv)
                }
                Sync.Envio.GUARDADO -> {
                    esperandoFila = true   // a tela avisa quando ele for entregue
                    b.tvStatus.text = "GUARDADO NO TABLET. VAI ENVIAR SOZINHO QUANDO TIVER INTERNET"
                    avisoGrandeGuardado(qtd)
                }
            }
        }
    }

    private fun postJson(urlStr: String, token: String, json: String): Boolean {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15000
                readTimeout = 15000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                if (token.isNotBlank()) setRequestProperty("Authorization", "Bearer $token")
            }
            conn.outputStream.use { it.write(json.toByteArray(Charsets.UTF_8)) }
            conn.responseCode in 200..299
        } catch (e: Exception) {
            false
        } finally {
            conn?.disconnect()
        }
    }

    // ---------- Config ----------
    private fun abrirConfig() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 0)
        }
        val etUrl = EditText(this).apply {
            hint = "Endereço do sistema (https://...)"
            setText(prefs.getString("url", ""))
            inputType = InputType.TYPE_TEXT_VARIATION_URI
        }
        val etFazenda = EditText(this).apply {
            hint = "Fazenda"
            setText(prefs.getString("fazenda", ""))
        }
        val etToken = EditText(this).apply {
            hint = "Token de sincronização"
            setText(prefs.getString("token", ""))
        }
        container.addView(etUrl); container.addView(etFazenda); container.addView(etToken)
        AlertDialog.Builder(this)
            .setTitle("Configuração • v" + (packageManager.getPackageInfo(packageName, 0).versionName ?: ""))
            .setView(container)
            .setPositiveButton("Salvar") { _, _ ->
                prefs.edit()
                    .putString("url", etUrl.text.toString().trim())
                    .putString("fazenda", etFazenda.text.toString().trim())
                    .putString("token", etToken.text.toString().trim())
                    .apply()
                toast("Configuração salva")
            }
            .setNegativeButton("Cancelar", null).show()
    }

    // Aviso grande na tela quando o lote foi enviado e salvo; some sozinho
    private fun avisoGrandeEnviado(qtd: Int, loteSrv: String = "") {
        val tv = android.widget.TextView(this).apply {
            text = "✔\nENVIADO E SALVO\n$qtd ANIMAIS" + (if (loteSrv.isNotBlank()) "\nLOTE $loteSrv" else "")
            textSize = 34f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(android.graphics.Color.WHITE)
            gravity = android.view.Gravity.CENTER
            setBackgroundColor(android.graphics.Color.parseColor("#2E7D32"))
            setPadding(40, 80, 40, 80)
        }
        val d = AlertDialog.Builder(this).setView(tv).create()
        tv.setOnClickListener { d.dismiss() }
        d.show()
        beep()
        tv.postDelayed({ if (d.isShowing && !isFinishing) d.dismiss() }, 2500)
    }

    // v9.34: sem internet o lote fica guardado no aparelho e vai sozinho depois
    private fun avisoGrandeGuardado(qtd: Int) {
        val tv = android.widget.TextView(this).apply {
            text = "✔\nGUARDADO NO TABLET\n$qtd ANIMAIS\n\nVAI ENVIAR SOZINHO\nQUANDO TIVER INTERNET"
            textSize = 28f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(android.graphics.Color.WHITE)
            gravity = android.view.Gravity.CENTER
            setBackgroundColor(android.graphics.Color.parseColor("#EF6C00"))
            setPadding(40, 80, 40, 80)
        }
        val d = AlertDialog.Builder(this).setView(tv).create()
        tv.setOnClickListener { d.dismiss() }
        d.show()
        beep()
        tv.postDelayed({ if (d.isShowing && !isFinishing) d.dismiss() }, 4000)
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    override fun onResume() {
        super.onResume()
        // Recarrega os chips cadastrados do cache (pega entradas feitas agora)
        val cache = prefs.getString("chipsCache", "") ?: ""
        chipsCadastrados.clear()
        if (cache.isNotBlank()) chipsCadastrados.addAll(cache.split(",").filter { it.isNotBlank() })
        Fila.ouvir(ouvinteFila)
    }

    override fun onDestroy() {
        super.onDestroy()
        Fila.parar(ouvinteFila)
        pollHandler.removeCallbacks(pedirPeso)
        dlgSemChip?.dismiss()
        dlgMesmoAnimal?.dismiss()
        spp?.stop()
        sppBalanca?.stop()
    }
}
