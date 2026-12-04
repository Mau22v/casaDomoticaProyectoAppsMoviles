package com.example.proyecto

import android.content.Intent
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

class DispositivosActivity : AppCompatActivity() {

    private lateinit var rvDispositivos: RecyclerView
    private lateinit var progressDispositivos: ProgressBar
    private lateinit var tvEstadoLista: TextView
    private lateinit var btnRecargarEstaciones: Button
    private lateinit var adapter: DispositivoAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_dispositivos)

        rvDispositivos = findViewById(R.id.rvDispositivos)
        progressDispositivos = findViewById(R.id.progressDispositivos)
        tvEstadoLista = findViewById(R.id.tvEstadoLista)
        btnRecargarEstaciones = findViewById(R.id.btnRecargarEstaciones)

        adapter = DispositivoAdapter(emptyList()) { dispositivo ->
            getSharedPreferences("sesion_app", MODE_PRIVATE)
                .edit()
                .putString("estacion_codigo", dispositivo.codigo)
                .putString("estacion_nombre", dispositivo.nombre)
                .apply()

            startActivity(Intent(this, MenuEstacionActivity::class.java))
        }

        rvDispositivos.layoutManager = LinearLayoutManager(this)
        rvDispositivos.adapter = adapter

        btnRecargarEstaciones.setOnClickListener { cargarDispositivos() }

        cargarDispositivos()
    }

    private fun cargarDispositivos() {
        progressDispositivos.visibility = View.VISIBLE
        tvEstadoLista.visibility = View.GONE

        val url = "${ApiClient.BASE_URL}dispositivos.php"

        val request = JsonObjectRequest(
            Request.Method.GET,
            url,
            null,
            { response ->
                progressDispositivos.visibility = View.GONE
                val array = response.optJSONArray("dispositivos")
                val lista = mutableListOf<Dispositivo>()

                if (array != null) {
                    for (i in 0 until array.length()) {
                        val obj = array.optJSONObject(i) ?: continue
                        val codigo = obj.optString("codigo", "")
                        val nombre = obj.optString("nombre", codigo)
                        val ubicacion = obj.optString("ubicacion", "")
                        if (codigo.isNotEmpty()) {
                            lista.add(Dispositivo(codigo, nombre, ubicacion))
                        }
                    }
                }

                adapter.actualizarLista(lista)

                if (lista.isEmpty()) {
                    tvEstadoLista.text = "🏠\nAún no hay habitaciones registradas."
                    tvEstadoLista.visibility = View.VISIBLE
                }
            },
            { error ->
                progressDispositivos.visibility = View.GONE
                val codigoHttp = error.networkResponse?.statusCode
                val detalle = extraerErrorServidor(error.networkResponse?.data)
                val mensaje = when {
                    detalle != null -> detalle
                    codigoHttp != null -> "Error HTTP $codigoHttp al cargar habitaciones"
                    else -> "No se pudo obtener la lista de habitaciones"
                }
                tvEstadoLista.text = mensaje
                tvEstadoLista.visibility = View.VISIBLE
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