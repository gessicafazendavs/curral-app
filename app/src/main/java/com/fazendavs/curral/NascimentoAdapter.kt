package com.fazendavs.curral

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

/** Um nascimento do lote: chip da mae, chip do filho, peso e sexo. */
data class NascimentoItem(
    val chipMae: String,
    val chipFilho: String,
    val peso: String,
    val sexo: String
)

class NascimentoAdapter(
    private val itens: MutableList<NascimentoItem>,
    private val onRemover: (Int) -> Unit
) : RecyclerView.Adapter<NascimentoAdapter.VH>() {

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val tvOrdem: TextView = v.findViewById(R.id.tvOrdem)
        val tvInfo: TextView = v.findViewById(R.id.tvInfo)
        val btnRemover: Button = v.findViewById(R.id.btnRemover)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_nascimento, parent, false)
        return VH(v)
    }

    override fun getItemCount() = itens.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val n = itens[position]
        holder.tvOrdem.text = (position + 1).toString()
        val mae = if (n.chipMae.isBlank()) "sem chip" else n.chipMae
        holder.tvInfo.text = "MÃE $mae • FILHO ${n.chipFilho} • ${n.peso}kg • ${n.sexo.uppercase()}"
        holder.btnRemover.setOnClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) onRemover(pos)
        }
    }
}
