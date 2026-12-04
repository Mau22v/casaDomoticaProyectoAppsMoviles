package com.example.proyecto

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

data class Dispositivo(
    val codigo: String,
    val nombre: String,
    val ubicacion: String
)

class DispositivoAdapter(
    private var items: List<Dispositivo>,
    private val onClick: (Dispositivo) -> Unit
) : RecyclerView.Adapter<DispositivoAdapter.ViewHolder>() {

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvNombre: TextView = view.findViewById(R.id.tvNombreDispositivo)
        val tvUbicacion: TextView = view.findViewById(R.id.tvUbicacionDispositivo)
        val tvCodigo: TextView = view.findViewById(R.id.tvCodigoDispositivo)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val vista = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_dispositivo, parent, false)
        return ViewHolder(vista)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = items[position]
        holder.tvNombre.text = item.nombre
        holder.tvUbicacion.text = if (item.ubicacion.isNotBlank()) item.ubicacion else "Sin ubicación"
        holder.tvCodigo.text = "Código: ${item.codigo}"
        holder.itemView.setOnClickListener { onClick(item) }
    }

    override fun getItemCount(): Int = items.size

    fun actualizarLista(nuevos: List<Dispositivo>) {
        items = nuevos
        notifyDataSetChanged()
    }
}