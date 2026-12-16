package com.fazendavs.curral

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

/** Avisos grandes que somem sozinhos. Verde = ok; Vermelho = alerta. */
object Aviso {
    fun grande(act: AppCompatActivity, texto: String) = flash(act, texto, "#2E7D32", 2500)

    /** Alerta vermelho bem destacado (ex: chip já cadastrado). */
    fun alerta(act: AppCompatActivity, texto: String) = flash(act, texto, "#D32F2F", 2200)

    private fun escurecer(cor: Int): Int =
        Color.rgb((Color.red(cor) * 0.55).toInt(), (Color.green(cor) * 0.55).toInt(), (Color.blue(cor) * 0.55).toInt())

    /** Resultado do ultrassom com a plaquinha do pasto (mesmo desenho do relatório: VS NN). */
    fun plaquinhaPasto(act: AppCompatActivity, titulo: String, pasto: String, corHex: String, ms: Long = 2600) {
        val cor = Color.parseColor(corHex)
        val dp = act.resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()
        val root = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.WHITE)
            setPadding(px(28), px(30), px(28), px(30))
        }
        root.addView(TextView(act).apply {
            text = titulo; textSize = 30f; setTypeface(typeface, Typeface.BOLD)
            setTextColor(cor); gravity = Gravity.CENTER
        })
        root.addView(TextView(act).apply {
            text = "LEVAR PRO PASTO"; textSize = 15f; setTextColor(Color.parseColor("#555555"))
            gravity = Gravity.CENTER; setPadding(0, px(14), 0, px(8))
        })
        root.addView(TextView(act).apply {
            text = "VS $pasto"; textSize = 36f; setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setPadding(px(22), px(12), px(22), px(12))
            background = GradientDrawable().apply {
                setColor(cor); cornerRadius = px(10).toFloat(); setStroke(px(3), escurecer(cor))
            }
        })
        val d = AlertDialog.Builder(act).setView(root).create()
        root.setOnClickListener { d.dismiss() }
        d.show()
        root.postDelayed({ if (d.isShowing && !act.isFinishing) d.dismiss() }, ms)
    }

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
