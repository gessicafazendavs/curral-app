package com.fazendavs.curral

import android.annotation.SuppressLint
import android.os.Bundle
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.appcompat.app.AppCompatActivity

/**
 * Abre o relatorio do IATF (pagina web do curral-sync) dentro do app.
 * Deixa ver os lotes, abrir e EDITAR. NAO deixa excluir (semexcluir=1).
 */
class RelatorioIatfActivity : AppCompatActivity() {

    private lateinit var wv: WebView

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "RELATÓRIO IATF"

        wv = WebView(this)
        wv.settings.javaScriptEnabled = true
        wv.settings.domStorageEnabled = true
        wv.settings.cacheMode = WebSettings.LOAD_NO_CACHE
        wv.webViewClient = WebViewClient()
        setContentView(wv)

        val faz = Sync.fazenda(this)
        val url = Sync.URL_PADRAO + "/curral?fazenda=" + faz + "&tab=iatf&semexcluir=1"
        wv.loadUrl(url)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (wv.canGoBack()) wv.goBack() else super.onBackPressed()
    }
}
