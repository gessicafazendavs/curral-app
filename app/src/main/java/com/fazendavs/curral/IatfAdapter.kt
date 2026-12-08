package com.fazendavs.curral

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView

/** Um animal do ultrassom: chip lido pelo bastao + resultado prenha/vazia. */
data class IatfAnimal(
    val chip: String,
    val prenha: Boolean
)

class IatfAdapter(
    private val itens: MutableList<IatfAnimal>,
    private val onRemover: (Int) -> Unit
) : RecyclerView.Adapter<IatfAdapter.VH>() {

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val tvOrdem: TextView = v.findViewById(R.id.tvOrdem)
        val tvChip: TextView = v.findViewById(R.id.tvChip)
        val tvResultado: TextView = v.findViewById(R.id.tvResultado)
        val btnRemover: Button = v.findViewById(R.id.btnRemover)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_iatf, parent, false)
        return VH(v)
    }

    override fun getItemCount() = itens.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val a = itens[position]
        holder.tvOrdem.text = (position + 1).toString()
        holder.tvChip.text = a.chip
        holder.tvResultado.text = if (a.prenha) "PRENHA" else "VAZIA"
        holder.tvResultado.setTextColor(
            ContextCompat.getColor(
                holder.itemView.context,
                if (a.prenha) R.color.verde else R.color.vermelho
            )
        )
        holder.btnRemover.setOnClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) onRemover(pos)
        }
    }
}
