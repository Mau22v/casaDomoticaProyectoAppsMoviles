package com.example.proyecto

import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.android.volley.Request
import com.android.volley.toolbox.JsonObjectRequest
import com.google.android.material.switchmaterial.SwitchMaterial
import org.json.JSONObject
import java.nio.charset.StandardCharsets

class ControlEstadoActivity : AppCompatActivity() {

    private lateinit var tvEstacionControl: TextView
    private lateinit var tvEstadoConexion: TextView
    private lateinit var tvUltimaConexion: TextView
    private lateinit var tvEstadoLedPlaca: TextView
    private lateinit var tvFechaReporteLed: TextView
    private lateinit var tvEstadoLuzPlaca: TextView
    private lateinit var swLuzManual: SwitchMaterial
    private lateinit var progressControl: ProgressBar
    private lateinit var btnRefrescarEstado: Button
    private lateinit var rgModo: RadioGroup
    private lateinit var rbAutomatico: RadioButton
    private lateinit var rbManual: RadioButton
    private lateinit var swLedManual: SwitchMaterial
    private lateinit var btnEnviarOrden: Button
    private lateinit var grupoManual: View
    private lateinit var tvAyudaModo: TextView

    private var codigoEstacion: String = "ESP32_01"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_control_estado)

        tvEstacionControl = findViewById(R.id.tvEstacionControl)
        tvEstadoConexion = findViewById(R.id.tvEstadoConexion)
        tvUltimaConexion = findViewById(R.id.tvUltimaConexion)
        tvEstadoLedPlaca = findViewById(R.id.tvEstadoLedPlaca)
        tvFechaReporteLed = findViewById(R.id.tvFechaReporteLed)
        progressControl = findViewById(R.id.progressControl)
        btnRefrescarEstado = findViewById(R.id.btnRefrescarEstado)
        rgModo = findViewById(R.id.rgModo)
        rbAutomatico = findViewById(R.id.rbAutomatico)
        rbManual = findViewById(R.id.rbManual)
        swLedManual = findViewById(R.id.swLedManual)
        tvEstadoLuzPlaca = findViewById(R.id.tvEstadoLuzPlaca)
        swLuzManual = findViewById(R.id.swLuzManual)
        btnEnviarOrden = findViewById(R.id.btnEnviarOrden)
        grupoManual = findViewById(R.id.grupoManual)
        tvAyudaModo = findViewById(R.id.tvAyudaModo)

        codigoEstacion = getSharedPreferences("sesion_app", MODE_PRIVATE)
            .getString("estacion_codigo", "ESP32_01") ?: "ESP32_01"
        tvEstacionControl.text = "Habitación: $codigoEstacion"

        rgModo.setOnCheckedChangeListener { _, checkedId ->
            val manual = checkedId == R.id.rbManual
            swLedManual.isEnabled = manual
            swLuzManual.isEnabled = manual
            actualizarAyudaModo(manual)
        }
        actualizarAyudaModo(rbManual.isChecked)

        btnRefrescarEstado.setOnClickListener { consultarEstados() }
        btnEnviarOrden.setOnClickListener { enviarOrdenControl() }

        consultarEstados()
    }

    private fun consultarEstados() {
        progressControl.visibility = View.VISIBLE
        consultarDisponibilidad()
        consultarEstadoLed()
    }

    private fun consultarDisponibilidad() {
        val url = "${ApiClient.BASE_URL}estado.php?codigo=${codigoEstacion}"
        val request = JsonObjectRequest(
            Request.Method.GET,
            url,
            null,
            { response ->
                val estado = response.optString("estado", "sin_datos")
                val ultima = if (response.isNull("ultima_conexion")) "--"
                else response.optString("ultima_conexion", "--")
                val segundos = if (response.isNull("segundos_desde_envio")) null
                else response.optInt("segundos_desde_envio", -1).takeIf { it >= 0 }

                val (etiquetaEstado, colorTexto, colorFondo) = when (estado) {
                    "en_linea" -> Triple("● En línea", R.color.estado_ok, R.color.estado_ok_fondo)
                    "sin_reporte_reciente" -> Triple("● Sin reporte reciente", R.color.estado_aviso, R.color.estado_aviso_fondo)
                    else -> Triple("● Sin datos", R.color.estado_neutro, R.color.estado_neutro_fondo)
                }

                tvEstadoConexion.text = etiquetaEstado
                pintarInsignia(tvEstadoConexion, colorTexto, colorFondo)
                tvUltimaConexion.text = if (segundos != null) {
                    "Última conexión: $ultima (hace ${segundos}s)"
                } else {
                    "Última conexión: $ultima"
                }
            },
            { error ->
                val detalle = extraerErrorServidor(error.networkResponse?.data)
                Toast.makeText(this, detalle ?: "Error al consultar disponibilidad", Toast.LENGTH_SHORT).show()
            }
        )
        ApiClient.getQueue(this).add(request)
    }

    private fun consultarEstadoLed() {
        val url = "${ApiClient.BASE_URL}estado_led.php?codigo=${codigoEstacion}"
        val request = JsonObjectRequest(
            Request.Method.GET,
            url,
            null,
            { response ->
                progressControl.visibility = View.GONE
                val fechaReporte = if (response.isNull("fecha_reporte_led")) null
                else response.optString("fecha_reporte_led", "")

                if (fechaReporte.isNullOrEmpty() || response.isNull("estado_led")) {
                    mostrarEstado(tvEstadoLedPlaca, null, "Encendido", "Apagado")
                    mostrarEstado(tvEstadoLuzPlaca, null, "Encendida", "Apagada")
                    tvFechaReporteLed.text = "La placa aún no reporta su estado"
                } else {
                    val ventilador = response.optBoolean("estado_led", false)
                    mostrarEstado(tvEstadoLedPlaca, ventilador, "Encendido", "Apagado")

                    val lampara: Boolean? =
                        if (response.isNull("estado_luz")) null else response.optBoolean("estado_luz", false)
                    mostrarEstado(tvEstadoLuzPlaca, lampara, "Encendida", "Apagada")

                    tvFechaReporteLed.text = "Último reporte: $fechaReporte"
                }
            },
            { error ->
                progressControl.visibility = View.GONE
                val detalle = extraerErrorServidor(error.networkResponse?.data)
                Toast.makeText(this, detalle ?: "Error al consultar el estado de la casa", Toast.LENGTH_SHORT).show()
            }
        )
        ApiClient.getQueue(this).add(request)
    }

    private fun enviarOrdenControl() {
        val esManual = rbManual.isChecked
        val modo = if (esManual) "manual" else "automatico"

        val cuerpoJson = JSONObject().apply {
            put("codigo", codigoEstacion)
            put("modo", modo)
            if (esManual) {
                put("led_manual", swLedManual.isChecked)   // ventilador
                put("luz_manual", swLuzManual.isChecked)   // lámpara
            }
        }

        progressControl.visibility = View.VISIBLE
        btnEnviarOrden.isEnabled = false

        val url = "${ApiClient.BASE_URL}control.php"
        val request = JsonObjectRequest(
            Request.Method.POST,
            url,
            cuerpoJson,
            { response ->
                progressControl.visibility = View.GONE
                btnEnviarOrden.isEnabled = true
                val mensaje = response.optString("mensaje", "Orden guardada")
                Toast.makeText(this, "$mensaje ($modo)", Toast.LENGTH_SHORT).show()
                consultarEstadoLed()
            },
            { error ->
                progressControl.visibility = View.GONE
                btnEnviarOrden.isEnabled = true
                val codigoHttp = error.networkResponse?.statusCode
                val detalle = extraerErrorServidor(error.networkResponse?.data)
                val mensaje = when {
                    detalle != null -> detalle
                    codigoHttp != null -> "Error HTTP $codigoHttp al enviar orden"
                    else -> "No se pudo enviar la orden"
                }
                Toast.makeText(this, mensaje, Toast.LENGTH_SHORT).show()
            }
        )

        ApiClient.getQueue(this).add(request)
    }

    private fun actualizarAyudaModo(manual: Boolean) {
        grupoManual.alpha = if (manual) 1f else 0.45f
        tvAyudaModo.text = if (manual) {
            "Tú decides: elige qué encender y pulsa \"Aplicar cambios\". La placa responde en unos 5 segundos."
        } else {
            "La casa decide sola: enciende el ventilador y la lámpara cuando hay alguien y hace falta."
        }
    }

    private fun mostrarEstado(vista: TextView, encendido: Boolean?, textoOn: String, textoOff: String) {
        when (encendido) {
            true -> {
                vista.text = "● $textoOn"
                vista.setTextColor(ContextCompat.getColor(this, R.color.estado_ok))
            }
            false -> {
                vista.text = "○ $textoOff"
                vista.setTextColor(ContextCompat.getColor(this, R.color.estado_neutro))
            }
            null -> {
                vista.text = "Sin reporte"
                vista.setTextColor(ContextCompat.getColor(this, R.color.estado_neutro))
            }
        }
    }

    private fun pintarInsignia(vista: TextView, colorTexto: Int, colorFondo: Int) {
        vista.setTextColor(ContextCompat.getColor(this, colorTexto))
        vista.backgroundTintList = ContextCompat.getColorStateList(this, colorFondo)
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