package com.fazendavs.curral

import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class AnimalAdapter(
    private val itens: MutableList<Animal>,
    private val onRemover: (Int) -> Unit,
    private val onPesoChange: () -> Unit = {}
) : RecyclerView.Adapter<AnimalAdapter.VH>() {

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val tvOrdem: TextView = v.findViewById(R.id.tvOrdem)
        val tvChip: TextView = v.findViewById(R.id.tvChip)
        val etPeso: EditText = v.findViewById(R.id.etPeso)
        val btnRemover: Button = v.findViewById(R.id.btnRemover)
        var watcher: TextWatcher? = null
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_animal, parent, false)
        return VH(v)
    }

    override fun getItemCount() = itens.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val animal = itens[position]
        holder.tvOrdem.text = (position + 1).toString()
        holder.tvChip.text = animal.chip

        holder.watcher?.let { holder.etPeso.removeTextChangedListener(it) }
        holder.etPeso.setText(animal.peso)
        val w = object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                val pos = holder.bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) {
                    itens[pos].peso = s?.toString() ?: ""
                    onPesoChange()
                }
            }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        }
        holder.etPeso.addTextChangedListener(w)
        holder.watcher = w

        holder.btnRemover.setOnClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) onRemover(pos)
        }
    }
}
