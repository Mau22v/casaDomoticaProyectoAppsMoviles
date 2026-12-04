package com.example.proyecto

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.android.volley.Request
import com.android.volley.toolbox.JsonObjectRequest
import org.json.JSONObject
import java.nio.charset.StandardCharsets

class LecturaActualActivity : AppCompatActivity() {

    private lateinit var tvTituloEstacion: TextView
    private lateinit var tvSubtituloEstacion: TextView
    private lateinit var tvTemperaturaActual: TextView
    private lateinit var tvHumedadActual: TextView
    private lateinit var tvPresenciaActual: TextView
    private lateinit var tvLuzActual: TextView
    private lateinit var tvFuegoActual: TextView
    private lateinit var tvFechaActual: TextView
    private lateinit var progressLectura: ProgressBar
    private lateinit var btnRefrescarLectura: Button
    private lateinit var btnCambiarEstacion: Button

    private var codigoEstacion: String = "ESP32_01"
    private var colorTextoFuego: Int = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_lectura_actual)

        tvTituloEstacion = findViewById(R.id.tvTituloEstacion)
        tvSubtituloEstacion = findViewById(R.id.tvSubtituloEstacion)
        tvTemperaturaActual = findViewById(R.id.tvTemperaturaActual)
        tvHumedadActual = findViewById(R.id.tvHumedadActual)
        tvPresenciaActual = findViewById(R.id.tvPresenciaActual)
        tvLuzActual = findViewById(R.id.tvLuzActual)
        tvFuegoActual = findViewById(R.id.tvFuegoActual)
        colorTextoFuego = tvFuegoActual.currentTextColor
        tvFechaActual = findViewById(R.id.tvFechaActual)
        progressLectura = findViewById(R.id.progressLectura)
        btnRefrescarLectura = findViewById(R.id.btnRefrescarLectura)
        btnCambiarEstacion = findViewById(R.id.btnCambiarEstacion)

        val prefs = getSharedPreferences("sesion_app", MODE_PRIVATE)
        codigoEstacion = prefs.getString("estacion_codigo", "ESP32_01") ?: "ESP32_01"
        val nombreEstacion = prefs.getString("estacion_nombre", "") ?: ""

        tvTituloEstacion.text = if (nombreEstacion.isNotBlank()) nombreEstacion else "Sensores ahora"
        tvSubtituloEstacion.text = "Lectura en tiempo real · $codigoEstacion"

        mostrarSinMediciones()

        btnRefrescarLectura.setOnClickListener { consultarLecturaActual() }
        btnCambiarEstacion.setOnClickListener {
            startActivity(Intent(this, DispositivosActivity::class.java))
            finish()
        }

        consultarLecturaActual()
    }

    private fun consultarLecturaActual() {
        val url = "${ApiClient.BASE_URL}mediciones.php?codigo=${codigoEstacion}&vista=actual"
        setCargando(true)

        val request = JsonObjectRequest(
            Request.Method.GET,
            url,
            null,
            { response ->
                setCargando(false)
                if (response.isNull("medicion")) {
                    mostrarSinMediciones()
                    return@JsonObjectRequest
                }

                val medicion = response.optJSONObject("medicion")
                if (medicion == null) {
                    mostrarSinMediciones()
                    return@JsonObjectRequest
                }

                val temp = medicion.optDouble("temperatura", Double.NaN)
                val hum = medicion.optDouble("humedad", Double.NaN)
                val fecha = medicion.optString("fecha", "--")

                if (temp.isNaN() || hum.isNaN()) {
                    mostrarSinMediciones()
                } else {
                    tvTemperaturaActual.text = "$temp °C"
                    tvHumedadActual.text = "$hum %"
                    tvFechaActual.text = "Última lectura: $fecha"

                    val presencia: Boolean? =
                        if (medicion.isNull("presencia")) null else medicion.optBoolean("presencia")
                    val luz: Int? =
                        if (medicion.isNull("nivel_luz")) null else medicion.optInt("nivel_luz")

                    tvPresenciaActual.text = when (presencia) {
                        true -> "Hay alguien"
                        false -> "Cuarto vacío"
                        null -> "Sin dato"
                    }
                    tvPresenciaActual.setTextColor(
                        color(if (presencia == true) R.color.estado_ok else R.color.texto)
                    )
                    tvLuzActual.text = luz?.let { "$it %" } ?: "Sin dato"

                    val flama: Boolean? = if (medicion.isNull("flama")) null else medicion.optBoolean("flama")
                    when (flama) {
                        true -> {
                            tvFuegoActual.text = "Fuego: ¡DETECTADO! Aspersores activados"
                            tvFuegoActual.setTextColor(android.graphics.Color.RED)
                        }
                        false -> {
                            tvFuegoActual.text = "Fuego: No detectado"
                            tvFuegoActual.setTextColor(colorTextoFuego)
                        }
                        null -> {
                            tvFuegoActual.text = "Fuego: Sin dato"
                            tvFuegoActual.setTextColor(colorTextoFuego)
                        }
                    }
                }
            },
            { error ->
                setCargando(false)
                val codigoHttp = error.networkResponse?.statusCode
                val detalle = extraerErrorServidor(error.networkResponse?.data)
                val mensaje = when {
                    detalle != null -> detalle
                    codigoHttp != null -> "Error HTTP $codigoHttp al consultar lectura"
                    else -> "No se pudo consultar la lectura actual"
                }
                Toast.makeText(this, mensaje, Toast.LENGTH_SHORT).show()
            }
        )

        ApiClient.getQueue(this).add(request)
    }

    private fun mostrarSinMediciones() {
        tvTemperaturaActual.text = "--"
        tvHumedadActual.text = "--"
        tvFechaActual.text = "Aún no hay mediciones"
        tvPresenciaActual.text = "--"
        tvPresenciaActual.setTextColor(color(R.color.texto))
        tvLuzActual.text = "--"
        tvFuegoActual.text = "Fuego: Sin mediciones"
        tvFuegoActual.setTextColor(colorTextoFuego)
    }

    private fun color(id: Int): Int = ContextCompat.getColor(this, id)

    private fun extraerErrorServidor(data: ByteArray?): String? {
        if (data == null || data.isEmpty()) return null
        return try {
            val texto = String(data, StandardCharsets.UTF_8)
            JSONObject(texto).optString("error", null)
        } catch (_: Exception) {
            null
        }
    }

    private fun setCargando(cargando: Boolean) {
        progressLectura.visibility = if (cargando) View.VISIBLE else View.GONE
        btnRefrescarLectura.isEnabled = !cargando
    }
}