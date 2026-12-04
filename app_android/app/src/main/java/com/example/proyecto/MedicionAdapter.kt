package com.example.proyecto

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView


data class MedicionItem(
    val id: Int,
    val temperatura: Double,
    val humedad: Double,
    val fecha: String,
    val presencia: Boolean? = null,
    val nivelLuz: Int? = null,
    val flama: Boolean? = null
)

class MedicionAdapter(
    private var items: List<MedicionItem>
) : RecyclerView.Adapter<MedicionAdapter.ViewHolder>() {

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvValores: TextView = view.findViewById(R.id.tvValoresMedicion)
        val tvFecha: TextView = view.findViewById(R.id.tvFechaMedicion)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val vista = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_medicion, parent, false)
        return ViewHolder(vista)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = items[position]
        val extra = buildString {
            item.presencia?.let { append(if (it) "🧍 Ocupado" else "🚪 Vacío") }
            item.nivelLuz?.let {
                if (isNotEmpty()) append("     ")
                append("☀️ Luz $it %")
            }
        }
        holder.tvValores.text = buildString {
            append("🌡️ ${item.temperatura} °C     💧 ${item.humedad} %")
            if (extra.isNotEmpty()) append("\n$extra")
            if (item.flama == true) append("  |  FUEGO")
        }
        holder.tvFecha.text = item.fecha
    }

    override fun getItemCount(): Int = items.size

    fun actualizarLista(nuevas: List<MedicionItem>) {
        items = nuevas
        notifyDataSetChanged()
    }
}