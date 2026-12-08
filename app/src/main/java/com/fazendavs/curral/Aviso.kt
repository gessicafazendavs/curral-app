package com.fazendavs.curral

import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

/** Aviso grande verde de "enviado e salvo", que some sozinho. Usado em todas as telas. */
object Aviso {
    fun grande(act: AppCompatActivity, texto: String) {
        val tv = TextView(act).apply {
            text = texto
            textSize = 32f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#2E7D32"))
            setPadding(40, 72, 40, 72)
        }
        val d = AlertDialog.Builder(act).setView(tv).create()
        tv.setOnClickListener { d.dismiss() }
        d.show()
        tv.postDelayed({ if (d.isShowing && !act.isFinishing) d.dismiss() }, 2500)
    }
}
