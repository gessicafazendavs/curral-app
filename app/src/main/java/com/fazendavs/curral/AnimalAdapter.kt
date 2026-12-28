package com.fazendavs.curral

import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView

class AnimalAdapter(
    private val itens: MutableList<Animal>,
    private val onRemover: (Int) -> Unit,
    private val onPesoChange: () -> Unit = {},
    private val mostrarSexo: Boolean = false,
    private val racas: () -> List<String> = { emptyList() },
    private val onEditar: (Int) -> Unit = {},
    private val mostrarPeso: Boolean = true
) : RecyclerView.Adapter<AnimalAdapter.VH>() {

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val tvOrdem: TextView = v.findViewById(R.id.tvOrdem)
        val tvChip: TextView = v.findViewById(R.id.tvChip)
        val etPeso: EditText = v.findViewById(R.id.etPeso)
        val btnEditar: Button = v.findViewById(R.id.btnEditar)
        val btnRemover: Button = v.findViewById(R.id.btnRemover)
        val btnMacho: Button = v.findViewById(R.id.btnMacho)
        val btnFemea: Button = v.findViewById(R.id.btnFemea)
        val btnRaca: Button = v.findViewById(R.id.btnRaca)
        val btnIdade: Button = v.findViewById(R.id.btnIdade)
        var watcher: TextWatcher? = null
    }

    private val faixasIdade = arrayOf(
        "0 a 4 meses", "5 a 12 meses", "13 a 24 meses", "25 a 36 meses", "acima de 36 meses"
    )

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_animal, parent, false)
        return VH(v)
    }

    override fun getItemCount() = itens.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val animal = itens[position]
        holder.tvOrdem.text = (position + 1).toString()
        holder.tvChip.text = animal.chip.ifBlank { "SEM CHIP" }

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

        // Contagem (INDEA): sem peso, so conta o chip
        holder.etPeso.visibility = if (mostrarPeso) View.VISIBLE else View.GONE

        // Sexo (M/F) e Raça - so na entrada
        if (mostrarSexo) {
            holder.btnMacho.visibility = View.VISIBLE
            holder.btnFemea.visibility = View.VISIBLE
            pintarSexo(holder, animal.sexo)
            holder.btnMacho.setOnClickListener {
                val pos = holder.bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) { itens[pos].sexo = "macho"; pintarSexo(holder, "macho") }
            }
            holder.btnFemea.setOnClickListener {
                val pos = holder.bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) { itens[pos].sexo = "femea"; pintarSexo(holder, "femea") }
            }
            holder.btnRaca.visibility = View.VISIBLE
            holder.btnRaca.text = "RAÇA: " + animal.raca.ifBlank { "—" }
            holder.btnRaca.setOnClickListener {
                val pos = holder.bindingAdapterPosition
                if (pos == RecyclerView.NO_POSITION) return@setOnClickListener
                val nomes = racas()
                val ctx = holder.itemView.context
                if (nomes.isEmpty()) {
                    android.widget.Toast.makeText(ctx, "Nenhuma raça cadastrada (cadastre no painel do Curral)", android.widget.Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val arr = nomes.toTypedArray()
                androidx.appcompat.app.AlertDialog.Builder(ctx)
                    .setTitle("Raça")
                    .setItems(arr) { _, i ->
                        val p = holder.bindingAdapterPosition
                        if (p != RecyclerView.NO_POSITION) { itens[p].raca = arr[i]; holder.btnRaca.text = "RAÇA: " + arr[i] }
                    }
                    .setNegativeButton("Fechar", null)
                    .show()
            }
            holder.btnIdade.visibility = View.VISIBLE
            holder.btnIdade.text = "IDADE: " + animal.idade.ifBlank { "—" }
            holder.btnIdade.setOnClickListener {
                val pos = holder.bindingAdapterPosition
                if (pos == RecyclerView.NO_POSITION) return@setOnClickListener
                androidx.appcompat.app.AlertDialog.Builder(holder.itemView.context)
                    .setTitle("Idade")
                    .setItems(faixasIdade) { _, i ->
                        val p = holder.bindingAdapterPosition
                        if (p != RecyclerView.NO_POSITION) { itens[p].idade = faixasIdade[i]; holder.btnIdade.text = "IDADE: " + faixasIdade[i] }
                    }
                    .setNegativeButton("Fechar", null)
                    .show()
            }
        } else {
            holder.btnMacho.visibility = View.GONE
            holder.btnFemea.visibility = View.GONE
            holder.btnRaca.visibility = View.GONE
            holder.btnIdade.visibility = View.GONE
        }

        // Botao EDITAR: aparece na linha que ja tem peso (pra corrigir/re-pesar)
        holder.btnEditar.visibility = if (mostrarPeso && animal.peso.isNotBlank()) View.VISIBLE else View.GONE
        holder.btnEditar.setOnClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) onEditar(pos)
        }

        holder.btnRemover.setOnClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) onRemover(pos)
        }
    }

    private fun pintarSexo(holder: VH, sexo: String) {
        val ctx = holder.itemView.context
        val verde = ContextCompat.getColorStateList(ctx, R.color.verde)
        val cinza = ContextCompat.getColorStateList(ctx, android.R.color.darker_gray)
        holder.btnMacho.backgroundTintList = if (sexo == "macho") verde else cinza
        holder.btnFemea.backgroundTintList = if (sexo == "femea") verde else cinza
        holder.btnMacho.setTextColor(0xFFFFFFFF.toInt())
        holder.btnFemea.setTextColor(0xFFFFFFFF.toInt())
    }
}
