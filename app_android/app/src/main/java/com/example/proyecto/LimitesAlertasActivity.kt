package com.example.proyecto

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.android.volley.Request
import com.android.volley.toolbox.JsonObjectRequest
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.json.JSONObject
import java.nio.charset.StandardCharsets

class LimitesAlertasActivity : AppCompatActivity() {

    private lateinit var tvEstacionLimitesAlertas: TextView
    private lateinit var etLimiteTemperatura: EditText
    private lateinit var etLimiteHumedad: EditText
    private lateinit var btnGuardarLimites: Button
    private lateinit var progressLimitesAlertas: ProgressBar
    private lateinit var btnRefrescarAlertas: Button
    private lateinit var tvEstadoAlertas: TextView
    private lateinit var rvAlertas: RecyclerView
    private lateinit var adapter: AlertaAdapter
    private lateinit var rgFiltroAlertas: RadioGroup
    private lateinit var rbFiltroPendientes: RadioButton
    private lateinit var rbFiltroTodas: RadioButton

    private var codigoEstacion: String = "ESP32_01"

    /** Todas las alertas que devolvió el servidor; el filtro decide cuáles se ven. */
    private var todasLasAlertas: List<AlertaItem> = emptyList()

    companion object {
        /** Número que se abre en el marcador ante una alerta de fuego. */
        private const val NUMERO_EMERGENCIAS = "911"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_limites_alertas)

        tvEstacionLimitesAlertas = findViewById(R.id.tvEstacionLimitesAlertas)
        etLimiteTemperatura = findViewById(R.id.etLimiteTemperatura)
        etLimiteHumedad = findViewById(R.id.etLimiteHumedad)
        btnGuardarLimites = findViewById(R.id.btnGuardarLimites)
        progressLimitesAlertas = findViewById(R.id.progressLimitesAlertas)
        btnRefrescarAlertas = findViewById(R.id.btnRefrescarAlertas)
        tvEstadoAlertas = findViewById(R.id.tvEstadoAlertas)
        rvAlertas = findViewById(R.id.rvAlertas)
        rgFiltroAlertas = findViewById(R.id.rgFiltroAlertas)
        rbFiltroPendientes = findViewById(R.id.rbFiltroPendientes)
        rbFiltroTodas = findViewById(R.id.rbFiltroTodas)

        codigoEstacion = getSharedPreferences("sesion_app", MODE_PRIVATE)
            .getString("estacion_codigo", "ESP32_01") ?: "ESP32_01"
        tvEstacionLimitesAlertas.text = "Habitación: $codigoEstacion"

        adapter = AlertaAdapter(
            emptyList(),
            onAtenderClick = { alerta -> atenderAlerta(alerta.id) },
            onAccionClick = { alerta -> ejecutarAccion(alerta) }
        )
        rvAlertas.layoutManager = LinearLayoutManager(this)
        rvAlertas.adapter = adapter

        rgFiltroAlertas.setOnCheckedChangeListener { _, _ -> aplicarFiltro() }

        btnGuardarLimites.setOnClickListener { guardarLimites() }
        btnRefrescarAlertas.setOnClickListener { consultarAlertas() }

        consultarAlertas()
    }

    private fun guardarLimites() {
        val tempStr = etLimiteTemperatura.text.toString().trim()
        val humStr = etLimiteHumedad.text.toString().trim()

        val temp = tempStr.toDoubleOrNull()
        val hum = humStr.toDoubleOrNull()

        if (temp == null || temp < -40.0 || temp > 80.0) {
            Toast.makeText(this, "Temperatura entre -40 y 80 °C", Toast.LENGTH_SHORT).show()
            return
        }
        if (hum == null || hum < 0.0 || hum > 100.0) {
            Toast.makeText(this, "Humedad entre 0 y 100 %", Toast.LENGTH_SHORT).show()
            return
        }

        val cuerpoJson = JSONObject().apply {
            put("codigo", codigoEstacion)
            put("limite_temperatura", temp)
            put("limite_humedad", hum)
        }

        progressLimitesAlertas.visibility = View.VISIBLE
        btnGuardarLimites.isEnabled = false

        val url = "${ApiClient.BASE_URL}limites.php"
        val request = JsonObjectRequest(
            Request.Method.POST,
            url,
            cuerpoJson,
            { response ->
                progressLimitesAlertas.visibility = View.GONE
                btnGuardarLimites.isEnabled = true
                val mensaje = response.optString("mensaje", "Límites guardados")
                Toast.makeText(this, mensaje, Toast.LENGTH_SHORT).show()
            },
            { error ->
                progressLimitesAlertas.visibility = View.GONE
                btnGuardarLimites.isEnabled = true
                val codigoHttp = error.networkResponse?.statusCode
                val detalle = extraerErrorServidor(error.networkResponse?.data)
                val mensaje = when {
                    detalle != null -> detalle
                    codigoHttp != null -> "Error HTTP $codigoHttp al guardar límites"
                    else -> "No se pudieron guardar los límites"
                }
                Toast.makeText(this, mensaje, Toast.LENGTH_SHORT).show()
            }
        )

        ApiClient.getQueue(this).add(request)
    }

    /** Lo usa AlertaMonitor para refrescar la lista cuando llega una alerta nueva. */
    fun recargarAlertas() = consultarAlertas()

    private fun consultarAlertas() {
        progressLimitesAlertas.visibility = View.VISIBLE
        tvEstadoAlertas.visibility = View.GONE

        val url = "${ApiClient.BASE_URL}alertas.php?codigo=${codigoEstacion}"
        val request = JsonObjectRequest(
            Request.Method.GET,
            url,
            null,
            { response ->
                progressLimitesAlertas.visibility = View.GONE
                val array = response.optJSONArray("alertas")
                val lista = mutableListOf<AlertaItem>()

                if (array != null) {
                    for (i in 0 until array.length()) {
                        val obj = array.optJSONObject(i) ?: continue
                        val id = obj.optInt("id", -1)
                        if (id < 1) continue
                        val tipo = obj.optString("tipo", "alerta")
                        val valor = obj.optDouble("valor", 0.0)
                        val limite = obj.optDouble("limite", 0.0)
                        val fecha = obj.optString("fecha", "--")
                        val atendida = obj.optBoolean("atendida", false)
                        lista.add(AlertaItem(id, tipo, valor, limite, fecha, atendida))
                    }
                }

                todasLasAlertas = lista
                aplicarFiltro()
            },
            { error ->
                progressLimitesAlertas.visibility = View.GONE
                val codigoHttp = error.networkResponse?.statusCode
                val detalle = extraerErrorServidor(error.networkResponse?.data)
                val mensaje = when {
                    detalle != null -> detalle
                    codigoHttp != null -> "Error HTTP $codigoHttp al consultar alertas"
                    else -> "No se pudieron consultar las alertas"
                }
                tvEstadoAlertas.text = mensaje
                tvEstadoAlertas.visibility = View.VISIBLE
                Toast.makeText(this, mensaje, Toast.LENGTH_SHORT).show()
            }
        )

        ApiClient.getQueue(this).add(request)
    }

    // ---------- Filtro Pendientes / Todas ----------

    private fun aplicarFiltro() {
        val pendientes = todasLasAlertas.filter { !it.atendida }
        rbFiltroPendientes.text = "Pendientes (${pendientes.size})"
        rbFiltroTodas.text = "Todas (${todasLasAlertas.size})"

        val soloPendientes = rbFiltroPendientes.isChecked
        val visibles = if (soloPendientes) pendientes else todasLasAlertas
        adapter.actualizarLista(visibles)

        if (visibles.isEmpty()) {
            tvEstadoAlertas.text = when {
                todasLasAlertas.isEmpty() -> "Sin alertas registradas"
                soloPendientes -> "✅ Todo en orden: no hay alertas pendientes"
                else -> "Sin alertas registradas"
            }
            tvEstadoAlertas.visibility = View.VISIBLE
        } else {
            tvEstadoAlertas.visibility = View.GONE
        }
    }

    // ---------- Acciones rápidas según el tipo de alerta ----------

    private fun ejecutarAccion(alerta: AlertaItem) {
        when (alerta.tipo.lowercase()) {
            "temperatura" -> MaterialAlertDialogBuilder(this)
                .setTitle("🌀 Encender ventilador")
                .setMessage(
                    "La casa pasará a modo manual con el ventilador encendido. " +
                        "La lámpara se queda como está.\n\n" +
                        "Puedes volver a automático desde \"Controlar casa\"."
                )
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Encender") { _, _ -> encenderVentilador(alerta.id) }
                .show()

            "flama" -> MaterialAlertDialogBuilder(this)
                .setTitle("🔥 Fuego detectado")
                .setMessage(
                    "Los aspersores ya se activaron.\n\n" +
                        "¿Quieres llamar a emergencias ($NUMERO_EMERGENCIAS)? " +
                        "Se abrirá el marcador; la llamada no se hace sola."
                )
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Llamar") { _, _ ->
                    try {
                        startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$NUMERO_EMERGENCIAS")))
                    } catch (_: ActivityNotFoundException) {
                        Toast.makeText(this, "Este dispositivo no puede hacer llamadas", Toast.LENGTH_SHORT).show()
                    }
                    atenderAlerta(alerta.id, "Alerta de fuego marcada como atendida")
                }
                .show()

            "humedad" -> {
                atenderAlerta(alerta.id, "Alerta de humedad marcada como atendida")
                startActivity(Intent(this, LecturaActualActivity::class.java))
            }
        }
    }

    /**
     * Pasa la casa a modo manual con el ventilador encendido. Antes consulta el
     * estado actual de la lámpara para no apagarla ni encenderla sin querer.
     */
    private fun encenderVentilador(alertaId: Int) {
        progressLimitesAlertas.visibility = View.VISIBLE
        val urlEstado = "${ApiClient.BASE_URL}estado_led.php?codigo=${codigoEstacion}"

        val consulta = JsonObjectRequest(
            Request.Method.GET,
            urlEstado,
            null,
            { estado ->
                val lamparaEncendida =
                    if (estado.isNull("estado_luz")) false else estado.optBoolean("estado_luz", false)
                enviarOrdenVentilador(alertaId, lamparaEncendida)
            },
            { error ->
                progressLimitesAlertas.visibility = View.GONE
                val detalle = extraerErrorServidor(error.networkResponse?.data)
                Toast.makeText(this, detalle ?: "No se pudo consultar el estado de la casa", Toast.LENGTH_SHORT).show()
            }
        )
        ApiClient.getQueue(this).add(consulta)
    }

    private fun enviarOrdenVentilador(alertaId: Int, lamparaEncendida: Boolean) {
        val cuerpoJson = JSONObject().apply {
            put("codigo", codigoEstacion)
            put("modo", "manual")
            put("led_manual", true)              // ventilador
            put("luz_manual", lamparaEncendida)  // lámpara: se respeta su estado
        }

        val orden = JsonObjectRequest(
            Request.Method.POST,
            "${ApiClient.BASE_URL}control.php",
            cuerpoJson,
            { _ ->
                atenderAlerta(alertaId, "🌀 Ventilador encendido. La placa responde en unos 5 segundos.")
            },
            { error ->
                progressLimitesAlertas.visibility = View.GONE
                val codigoHttp = error.networkResponse?.statusCode
                val detalle = extraerErrorServidor(error.networkResponse?.data)
                val mensaje = when {
                    detalle != null -> detalle
                    codigoHttp != null -> "Error HTTP $codigoHttp al encender el ventilador"
                    else -> "No se pudo encender el ventilador"
                }
                Toast.makeText(this, mensaje, Toast.LENGTH_SHORT).show()
            }
        )
        ApiClient.getQueue(this).add(orden)
    }

    // ---------- Atender ----------

    /** [mensajeExito] reemplaza el mensaje del servidor cuando se atiende desde una acción rápida. */
    private fun atenderAlerta(alertaId: Int, mensajeExito: String? = null) {
        val cuerpoJson = JSONObject().apply {
            put("alerta_id", alertaId)
        }

        progressLimitesAlertas.visibility = View.VISIBLE
        val url = "${ApiClient.BASE_URL}atender_alerta.php"

        val request = JsonObjectRequest(
            Request.Method.POST,
            url,
            cuerpoJson,
            { response ->
                progressLimitesAlertas.visibility = View.GONE
                val mensaje = mensajeExito ?: response.optString("mensaje", "Alerta atendida")
                Toast.makeText(this, mensaje, Toast.LENGTH_SHORT).show()
                consultarAlertas()
            },
            { error ->
                progressLimitesAlertas.visibility = View.GONE
                val codigoHttp = error.networkResponse?.statusCode
                val detalle = extraerErrorServidor(error.networkResponse?.data)
                val mensaje = when {
                    detalle != null -> detalle
                    codigoHttp != null -> "Error HTTP $codigoHttp al atender alerta"
                    else -> "No se pudo marcar la alerta como atendida"
                }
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