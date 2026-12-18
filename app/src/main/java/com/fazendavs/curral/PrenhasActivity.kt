package com.fazendavs.curral

import android.annotation.SuppressLint
import android.os.Bundle
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.appcompat.app.AppCompatActivity

/**
 * Abre a tela PRENHAS (pagina web do curral-sync) dentro do app:
 * previsao de nascimentos por mes, a mesma que aparece no computador.
 * So consulta — nao lanca nem apaga nada.
 */
class PrenhasActivity : AppCompatActivity() {

    private lateinit var wv: WebView

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "PRENHAS"

        wv = WebView(this)
        wv.settings.javaScriptEnabled = true
        wv.settings.domStorageEnabled = true
        wv.settings.cacheMode = WebSettings.LOAD_NO_CACHE
        wv.webViewClient = WebViewClient()
        setContentView(wv)

        val faz = Sync.fazenda(this)
        val url = Sync.URL_PADRAO + "/curral?fazenda=" + faz + "&tab=prenhas&semexcluir=1"
        wv.loadUrl(url)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (wv.canGoBack()) wv.goBack() else super.onBackPressed()
    }
}
