package com.example.proyecto

import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.android.volley.Request
import com.android.volley.toolbox.JsonObjectRequest
import org.json.JSONObject
import java.nio.charset.StandardCharsets

class HistorialResumenActivity : AppCompatActivity() {

    private lateinit var tvSubtituloHistorial: TextView
    private lateinit var tvResumenPromedios: TextView
    private lateinit var progressHistorial: ProgressBar
    private lateinit var tvEstadoHistorial: TextView
    private lateinit var rvHistorialMediciones: RecyclerView
    private lateinit var btnRefrescarHistorial: Button
    private lateinit var adapter: MedicionAdapter

    private var codigoEstacion: String = "ESP32_01"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_historial_resumen)

        tvSubtituloHistorial = findViewById(R.id.tvSubtituloHistorial)
        tvResumenPromedios = findViewById(R.id.tvResumenPromedios)
        progressHistorial = findViewById(R.id.progressHistorial)
        tvEstadoHistorial = findViewById(R.id.tvEstadoHistorial)
        rvHistorialMediciones = findViewById(R.id.rvHistorialMediciones)
        btnRefrescarHistorial = findViewById(R.id.btnRefrescarHistorial)

        codigoEstacion = getSharedPreferences("sesion_app", MODE_PRIVATE)
            .getString("estacion_codigo", "ESP32_01") ?: "ESP32_01"
        tvSubtituloHistorial.text = "Habitación: $codigoEstacion"

        adapter = MedicionAdapter(emptyList())
        rvHistorialMediciones.layoutManager = LinearLayoutManager(this)
        rvHistorialMediciones.adapter = adapter

        btnRefrescarHistorial.setOnClickListener { cargarDatos() }

        cargarDatos()
    }

    private fun cargarDatos() {
        progressHistorial.visibility = View.VISIBLE
        tvEstadoHistorial.visibility = View.GONE
        cargarResumen()
        cargarHistorial()
    }

    private fun cargarResumen() {
        val url = "${ApiClient.BASE_URL}resumen.php?codigo=${codigoEstacion}"
        val request = JsonObjectRequest(
            Request.Method.GET,
            url,
            null,
            { response ->
                val total = response.optInt("total_mediciones", 0)
                val tempProm = if (response.isNull("temperatura_promedio")) null
                else response.optDouble("temperatura_promedio", Double.NaN).takeIf { !it.isNaN() }
                val humProm = if (response.isNull("humedad_promedio")) null
                else response.optDouble("humedad_promedio", Double.NaN).takeIf { !it.isNaN() }

                val tempTexto = tempProm?.let { "$it °C" } ?: "--"
                val humTexto = humProm?.let { "$it %" } ?: "--"
                tvResumenPromedios.text = "$total mediciones registradas\n🌡️ Promedio $tempTexto    💧 Promedio $humTexto"
            },
            { error ->
                val detalle = extraerErrorServidor(error.networkResponse?.data)
                Toast.makeText(this, detalle ?: "Error al cargar resumen", Toast.LENGTH_SHORT).show()
            }
        )
        ApiClient.getQueue(this).add(request)
    }

    private fun cargarHistorial() {
        val url = "${ApiClient.BASE_URL}mediciones.php?codigo=${codigoEstacion}"
        val request = JsonObjectRequest(
            Request.Method.GET,
            url,
            null,
            { response ->
                progressHistorial.visibility = View.GONE
                val array = response.optJSONArray("mediciones")
                val lista = mutableListOf<MedicionItem>()

                if (array != null) {
                    for (i in 0 until array.length()) {
                        val obj = array.optJSONObject(i) ?: continue
                        val id = obj.optInt("id", i)
                        val temp = obj.optString("temperatura", "").toDoubleOrNull() ?: continue
                        val hum = obj.optString("humedad", "").toDoubleOrNull() ?: continue
                        val fecha = obj.optString("fecha", "--")
                        val presencia = obj.optString("presencia", "").toIntOrNull()?.let { it == 1 }
                        val luz = obj.optString("nivel_luz", "").toIntOrNull()
                        val flama = obj.optString("flama", "").toIntOrNull()?.let { it == 1 }
                        lista.add(MedicionItem(id, temp, hum, fecha, presencia, luz, flama))
                    }
                }

                adapter.actualizarLista(lista)
                if (lista.isEmpty()) {
                    tvEstadoHistorial.text = "Sin mediciones"
                    tvEstadoHistorial.visibility = View.VISIBLE
                }
            },
            { error ->
                progressHistorial.visibility = View.GONE
                val codigoHttp = error.networkResponse?.statusCode
                val detalle = extraerErrorServidor(error.networkResponse?.data)
                val mensaje = when {
                    detalle != null -> detalle
                    codigoHttp != null -> "Error HTTP $codigoHttp al cargar historial"
                    else -> "No se pudo cargar el historial"
                }
                tvEstadoHistorial.text = mensaje
                tvEstadoHistorial.visibility = View.VISIBLE
                Toast.makeText(this, mensaje, Toast.LENGTH_SHORT).show()
            }
        )
        ApiClient.getQueue(this).add(request)
    }

    private fun extraerErrorServidor(data: ByteArray?): String? {
        if (data == null || data.isEmpty()) return null
        return try {
            val texto = String(data, StandardCharsets.UTF_8)
            JSONObject(texto).optString("error", null)
        } catch (_: Exception) {
            null
        }
    }
}