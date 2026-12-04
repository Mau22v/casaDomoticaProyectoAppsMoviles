package com.example.proyecto

import android.content.Intent
import android.os.Bundle
import android.os.Environment
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.android.volley.NetworkResponse
import com.android.volley.Request
import com.android.volley.Response
import com.android.volley.toolbox.HttpHeaderParser
import com.android.volley.toolbox.JsonObjectRequest
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets

class ExportarSesionActivity : AppCompatActivity() {

    private lateinit var tvEstacionExportar: TextView
    private lateinit var tvUsuarioActivo: TextView
    private lateinit var btnExportarCsv: Button
    private lateinit var tvRutaArchivoCsv: TextView
    private lateinit var progressExportarSesion: ProgressBar
    private lateinit var btnCerrarSesion: Button

    private var codigoEstacion: String = "ESP32_01"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_exportar_sesion)

        tvEstacionExportar = findViewById(R.id.tvEstacionExportar)
        tvUsuarioActivo = findViewById(R.id.tvUsuarioActivo)
        btnExportarCsv = findViewById(R.id.btnExportarCsv)
        tvRutaArchivoCsv = findViewById(R.id.tvRutaArchivoCsv)
        progressExportarSesion = findViewById(R.id.progressExportarSesion)
        btnCerrarSesion = findViewById(R.id.btnCerrarSesion)

        val prefs = getSharedPreferences("sesion_app", MODE_PRIVATE)
        codigoEstacion = prefs.getString("estacion_codigo", "ESP32_01") ?: "ESP32_01"
        val correoUsuario = prefs.getString("usuario_correo", "--") ?: "--"

        tvEstacionExportar.text = "Habitación: $codigoEstacion"
        tvUsuarioActivo.text = "Usuario: $correoUsuario"

        btnExportarCsv.setOnClickListener { exportarCsv() }
        btnCerrarSesion.setOnClickListener { cerrarSesion() }
    }

    private fun exportarCsv() {
        val url = "${ApiClient.BASE_URL}exportar.php?codigo=${codigoEstacion}"
        setCargando(true)
        tvRutaArchivoCsv.visibility = View.GONE

        val bytesRequest = object : Request<ByteArray>(
            Method.GET,
            url,
            Response.ErrorListener { error ->
                setCargando(false)
                val codigoHttp = error.networkResponse?.statusCode
                val detalle = extraerErrorServidor(error.networkResponse?.data)
                val mensaje = when {
                    detalle != null -> detalle
                    codigoHttp != null -> "Error HTTP $codigoHttp al exportar CSV"
                    else -> "No se pudo descargar el CSV"
                }
                Toast.makeText(this, mensaje, Toast.LENGTH_SHORT).show()
            }
        ) {
            override fun parseNetworkResponse(response: NetworkResponse): Response<ByteArray> {
                return Response.success(
                    response.data,
                    HttpHeaderParser.parseCacheHeaders(response)
                )
            }

            override fun deliverResponse(response: ByteArray) {
                setCargando(false)
                try {
                    val carpeta = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: filesDir
                    val archivo = File(carpeta, "mediciones_${codigoEstacion}.csv")
                    FileOutputStream(archivo).use { it.write(response) }

                    tvRutaArchivoCsv.text = "Guardado en:\n${archivo.absolutePath}"
                    tvRutaArchivoCsv.visibility = View.VISIBLE
                    Toast.makeText(
                        this@ExportarSesionActivity,
                        "CSV exportado correctamente",
                        Toast.LENGTH_SHORT
                    ).show()
                } catch (e: Exception) {
                    Toast.makeText(
                        this@ExportarSesionActivity,
                        "Error al guardar el archivo CSV",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }

        ApiClient.getQueue(this).add(bytesRequest)
    }

    private fun cerrarSesion() {
        val url = "${ApiClient.BASE_URL}logout.php"
        setCargando(true)

        val request = JsonObjectRequest(
            Request.Method.POST,
            url,
            JSONObject(),
            { response ->
                setCargando(false)
                limpiarSesionLocal()
                val mensaje = response.optString("mensaje", "Sesión cerrada")
                Toast.makeText(this, mensaje, Toast.LENGTH_SHORT).show()
                irALogin()
            },
            { error ->
                setCargando(false)
                val codigoHttp = error.networkResponse?.statusCode
                val detalle = extraerErrorServidor(error.networkResponse?.data)
                // Si la sesión ya expiró o no existía (401), igual limpiamos local y volvemos al login
                if (codigoHttp == 401) {
                    limpiarSesionLocal()
                    irALogin()
                    return@JsonObjectRequest
                }
                val mensaje = when {
                    detalle != null -> detalle
                    codigoHttp != null -> "Error HTTP $codigoHttp al cerrar sesión"
                    else -> "No se pudo cerrar la sesión"
                }
                Toast.makeText(this, mensaje, Toast.LENGTH_SHORT).show()
            }
        )

        ApiClient.getQueue(this).add(request)
    }

    private fun limpiarSesionLocal() {
        getSharedPreferences("sesion_app", MODE_PRIVATE)
            .edit()
            .clear()
            .apply()
    }

    private fun irALogin() {
        val intent = Intent(this, LoginActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        startActivity(intent)
        finish()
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

    private fun setCargando(cargando: Boolean) {
        progressExportarSesion.visibility = if (cargando) View.VISIBLE else View.GONE
        btnExportarCsv.isEnabled = !cargando
        btnCerrarSesion.isEnabled = !cargando
    }
}