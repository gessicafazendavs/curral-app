package com.fazendavs.curral

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Atualizacao automatica: ao abrir, consulta um version.json fixo.
 * Se houver versao mais nova, oferece baixar e instalar o novo APK.
 */
object Updater {

    // Endereco fixo que informa a ultima versao disponivel (GitHub Releases).
    private const val VERSION_URL =
        "https://github.com/gessicafazendavs/curral-app/releases/latest/download/version.json"

    private val main = Handler(Looper.getMainLooper())

    fun check(act: Activity) {
        Thread {
            try {
                val txt = httpGet(VERSION_URL) ?: return@Thread
                val o = JSONObject(txt)
                val latest = o.getInt("versionCode")
                val atual = versaoAtual(act)
                if (latest > atual) {
                    val apkUrl = o.getString("apkUrl")
                    val nome = o.optString("versionName", latest.toString())
                    main.post { oferecer(act, nome, apkUrl) }
                }
            } catch (_: Exception) {
                // silencioso: sem internet ou sem info, segue normal
            }
        }.start()
    }

    /** Forca a verificacao agora (botao ATUALIZAR), com retorno pro usuario mesmo se ja estiver atualizado. */
    fun forcar(act: Activity) {
        main.post { if (!act.isFinishing) Toast.makeText(act, "Verificando atualização…", Toast.LENGTH_SHORT).show() }
        Thread {
            try {
                val txt = httpGet(VERSION_URL)
                if (txt == null) {
                    main.post { if (!act.isFinishing) Toast.makeText(act, "Sem internet para verificar.", Toast.LENGTH_SHORT).show() }
                    return@Thread
                }
                val o = JSONObject(txt)
                val latest = o.getInt("versionCode")
                val atual = versaoAtual(act)
                if (latest > atual) {
                    val apkUrl = o.getString("apkUrl")
                    val nome = o.optString("versionName", latest.toString())
                    main.post { oferecer(act, nome, apkUrl) }
                } else {
                    main.post { if (!act.isFinishing) Toast.makeText(act, "Você já está na versão mais recente.", Toast.LENGTH_SHORT).show() }
                }
            } catch (_: Exception) {
                main.post { if (!act.isFinishing) Toast.makeText(act, "Não consegui verificar agora.", Toast.LENGTH_SHORT).show() }
            }
        }.start()
    }

    private fun versaoAtual(act: Activity): Int {
        return try {
            val pi = act.packageManager.getPackageInfo(act.packageName, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P)
                pi.longVersionCode.toInt() else @Suppress("DEPRECATION") pi.versionCode
        } catch (e: Exception) { 0 }
    }

    private fun oferecer(act: Activity, nome: String, apkUrl: String) {
        if (act.isFinishing) return
        AlertDialog.Builder(act)
            .setTitle("Atualização disponível")
            .setMessage("Tem uma versão nova do app (${nome}). Deseja atualizar agora?")
            .setCancelable(false)
            .setPositiveButton("Atualizar") { _, _ -> baixar(act, apkUrl) }
            .setNegativeButton("Agora não", null)
            .show()
    }

    private fun baixar(act: Activity, apkUrl: String) {
        // v9.31: janela com o andamento. Antes so aparecia "Baixando atualizacao..." e, com internet fraca, parecia parado.
        var dlg: AlertDialog? = null
        var texto: android.widget.TextView? = null
        var barra: android.widget.ProgressBar? = null
        try {
            if (!act.isFinishing) {
                val dp = act.resources.displayMetrics.density
                val t = android.widget.TextView(act).apply { text = "BAIXANDO ATUALIZAÇÃO..."; textSize = 18f }
                val bar = android.widget.ProgressBar(act, null, android.R.attr.progressBarStyleHorizontal).apply {
                    max = 100; isIndeterminate = true
                }
                val caixa = android.widget.LinearLayout(act).apply {
                    orientation = android.widget.LinearLayout.VERTICAL
                    setPadding((24 * dp).toInt(), (16 * dp).toInt(), (24 * dp).toInt(), (12 * dp).toInt())
                    addView(t); addView(bar)
                }
                dlg = AlertDialog.Builder(act).setTitle("ATUALIZAÇÃO").setView(caixa).setCancelable(false).show()
                texto = t; barra = bar
            }
        } catch (_: Exception) { }
        if (dlg == null) Toast.makeText(act, "Baixando atualização...", Toast.LENGTH_SHORT).show()
        val janela = dlg
        Thread {
            try {
                val destino = File(act.getExternalFilesDir(null), "update.apk")
                val conn = (URL(apkUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 30000; readTimeout = 60000
                    instanceFollowRedirects = true
                }
                val total = conn.contentLength.toLong()   // -1 quando o servidor nao diz o tamanho
                var lido = 0L
                var ultimoPct = -2
                conn.inputStream.use { input ->
                    destino.outputStream().use { out ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            lido += n
                            val pct = if (total > 0) (lido * 100 / total).toInt() else -1
                            if (pct != ultimoPct || pct < 0) {
                                ultimoPct = pct
                                val mb = String.format(java.util.Locale("pt", "BR"), "%.1f", lido / 1048576.0)
                                main.post {
                                    try {
                                        if (pct >= 0) {
                                            barra?.isIndeterminate = false
                                            barra?.progress = pct
                                            texto?.text = "BAIXANDO ATUALIZAÇÃO... $pct%  ($mb MB)"
                                        } else {
                                            texto?.text = "BAIXANDO ATUALIZAÇÃO... $mb MB"
                                        }
                                    } catch (_: Exception) { }
                                }
                            }
                        }
                    }
                }
                conn.disconnect()
                if (total > 0 && lido < total) throw java.io.IOException("o arquivo veio pela metade")
                main.post {
                    try { janela?.dismiss() } catch (_: Exception) { }
                    instalar(act, destino)
                }
            } catch (e: Exception) {
                main.post {
                    try { janela?.dismiss() } catch (_: Exception) { }
                    falhaAoBaixar(act, apkUrl, e.message ?: "")
                }
            }
        }.start()
    }

    private fun falhaAoBaixar(act: Activity, apkUrl: String, motivo: String) {
        try {
            if (act.isFinishing) return
            AlertDialog.Builder(act)
                .setTitle("NÃO BAIXOU A ATUALIZAÇÃO")
                .setMessage("A INTERNET CAIU OU ESTÁ FRACA.\n\n$motivo")
                .setPositiveButton("TENTAR DE NOVO") { _, _ -> baixar(act, apkUrl) }
                .setNegativeButton("AGORA NÃO", null)
                .show()
        } catch (_: Exception) {
            Toast.makeText(act, "Falha ao baixar: $motivo", Toast.LENGTH_LONG).show()
        }
    }

    private fun instalar(act: Activity, apk: File) {
        try {
            val uri: Uri = FileProvider.getUriForFile(
                act, act.packageName + ".fileprovider", apk
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            act.startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(act, "Baixou, mas não abriu o instalador: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun httpGet(urlStr: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10000; readTimeout = 10000
            }
            if (conn.responseCode in 200..299)
                conn.inputStream.bufferedReader().use { it.readText() } else null
        } catch (e: Exception) { null } finally { conn?.disconnect() }
    }
}
