package com.fazendavs.curral

import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

/** Avisos grandes que somem sozinhos. Verde = ok; Vermelho = alerta. */
object Aviso {
    fun grande(act: AppCompatActivity, texto: String) = flash(act, texto, "#2E7D32", 2500)

    /** Alerta vermelho bem destacado (ex: chip já cadastrado). */
    fun alerta(act: AppCompatActivity, texto: String) = flash(act, texto, "#D32F2F", 2200)

    private fun flash(act: AppCompatActivity, texto: String, corFundo: String, ms: Long) {
        val tv = TextView(act).apply {
            text = texto
            textSize = 32f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor(corFundo))
            setPadding(40, 72, 40, 72)
        }
        val d = AlertDialog.Builder(act).setView(tv).create()
        tv.setOnClickListener { d.dismiss() }
        d.show()
        tv.postDelayed({ if (d.isShowing && !act.isFinishing) d.dismiss() }, ms)
    }
}
