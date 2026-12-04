package com.example.proyecto

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView

data class AlertaItem(
    val id: Int,
    val tipo: String,
    val valor: Double,
    val limite: Double,
    val fecha: String,
    val atendida: Boolean
)

class AlertaAdapter(
    private var items: List<AlertaItem>,
    private val onAtenderClick: (AlertaItem) -> Unit,
    private val onAccionClick: (AlertaItem) -> Unit = {}
) : RecyclerView.Adapter<AlertaAdapter.ViewHolder>() {

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvIcono: TextView = view.findViewById(R.id.tvIconoAlerta)
        val tvDetalle: TextView = view.findViewById(R.id.tvDetalleAlerta)
        val colorOriginal: Int = tvDetalle.currentTextColor
        val tvMeta: TextView = view.findViewById(R.id.tvMetaAlerta)
        val btnAccion: Button = view.findViewById(R.id.btnAccionAlerta)
        val btnAtender: Button = view.findViewById(R.id.btnAtenderAlerta)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val vista = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_alerta, parent, false)
        return ViewHolder(vista)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = items[position]
        val tipo = item.tipo.lowercase()

        holder.tvDetalle.text = when (tipo) {
            "temperatura" -> "TEMPERATURA: ${item.valor}°C (límite ${item.limite}°C)"
            "humedad" -> "HUMEDAD: ${item.valor}% (límite ${item.limite}%)"
            "flama" -> "FUEGO DETECTADO: aspersores activados"
            else -> "${item.tipo.uppercase()}: ${item.valor} (límite ${item.limite})"
        }
        holder.tvDetalle.setTextColor(
            if (tipo == "flama") android.graphics.Color.RED else holder.colorOriginal
        )

        // Ícono según el tipo de alerta
        val (icono, tinte) = when (tipo) {
            "temperatura" -> "🌡️" to R.color.tinte_temperatura
            "humedad" -> "💧" to R.color.tinte_humedad
            "flama" -> "🔥" to R.color.tinte_alerta
            else -> "⚠️" to R.color.tinte_alerta
        }
        holder.tvIcono.text = icono
        holder.tvIcono.backgroundTintList =
            ContextCompat.getColorStateList(holder.itemView.context, tinte)

        val estadoTexto = if (item.atendida) "Atendida" else "Pendiente"
        holder.tvMeta.text = "${item.fecha}  ·  ${if (item.atendida) "✓" else "●"} $estadoTexto"
        holder.itemView.alpha = if (item.atendida) 0.6f else 1f

        // Acción rápida: solo en alertas pendientes de un tipo conocido
        val textoAccion = when (tipo) {
            "temperatura" -> "🌀 Ventilador"
            "flama" -> "📞 Emergencias"
            "humedad" -> "📊 Ver lectura"
            else -> null
        }
        if (!item.atendida && textoAccion != null) {
            holder.btnAccion.visibility = View.VISIBLE
            holder.btnAccion.text = textoAccion
            holder.btnAccion.setOnClickListener { onAccionClick(item) }
        } else {
            holder.btnAccion.visibility = View.GONE
            holder.btnAccion.setOnClickListener(null)
        }

        holder.btnAtender.isEnabled = !item.atendida
        holder.btnAtender.text = if (item.atendida) "Atendida" else "✓ Marcar atendida"
        holder.btnAtender.setOnClickListener { onAtenderClick(item) }
    }

    override fun getItemCount(): Int = items.size

    fun actualizarLista(nuevas: List<AlertaItem>) {
        items = nuevas
        notifyDataSetChanged()
    }
}
