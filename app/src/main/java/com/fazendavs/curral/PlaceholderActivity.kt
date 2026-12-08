package com.fazendavs.curral

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.fazendavs.curral.databinding.ActivityPlaceholderBinding

class PlaceholderActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val b = ActivityPlaceholderBinding.inflate(layoutInflater)
        setContentView(b.root)
        b.tvTitulo.text = intent.getStringExtra("titulo") ?: "Seção"
        b.btnVoltar.setOnClickListener { finish() }
    }
}
