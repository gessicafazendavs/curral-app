package com.fazendavs.curral

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView

/** Um animal de aplicacao (implante/hormonio/inseminacao): chip + aplicado SIM/NAO. */
data class IatfAplic(
    val chip: String,
    var aplicado: Boolean = true
)

class IatfAplicadorAdapter(
    private val itens: MutableList<IatfAplic>,
    private val onRemover: (Int) -> Unit
) : RecyclerView.Adapter<IatfAplicadorAdapter.VH>() {

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val tvOrdem: TextView = v.findViewById(R.id.tvOrdem)
        val tvChip: TextView = v.findViewById(R.id.tvChip)
        val btnStatus: Button = v.findViewById(R.id.btnStatus)
        val btnRemover: Button = v.findViewById(R.id.btnRemover)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_iatf_aplic, parent, false)
        return VH(v)
    }

    override fun getItemCount() = itens.size

    private fun pintar(holder: VH, aplicado: Boolean) {
        holder.btnStatus.text = if (aplicado) "SIM" else "NÃO"
        holder.btnStatus.backgroundTintList = ContextCompat.getColorStateList(
            holder.itemView.context, if (aplicado) R.color.verde else R.color.vermelho
        )
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val a = itens[position]
        holder.tvOrdem.text = (position + 1).toString()
        holder.tvChip.text = a.chip
        pintar(holder, a.aplicado)

        holder.btnStatus.setOnClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) {
                itens[pos].aplicado = !itens[pos].aplicado
                pintar(holder, itens[pos].aplicado)
            }
        }
        holder.btnRemover.setOnClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) onRemover(pos)
        }
    }
}
