package com.example.proyecto

import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.android.volley.Request
import com.android.volley.toolbox.JsonObjectRequest
import org.json.JSONObject
import java.nio.charset.StandardCharsets

class RegistroActivity : AppCompatActivity() {

    private lateinit var etNombreRegistro: EditText
    private lateinit var etCorreoRegistro: EditText
    private lateinit var etPasswordRegistro: EditText
    private lateinit var btnRegistrar: Button
    private lateinit var btnVolverLogin: Button
    private lateinit var progressRegistro: ProgressBar

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_registro)

        etNombreRegistro = findViewById(R.id.etNombreRegistro)
        etCorreoRegistro = findViewById(R.id.etCorreoRegistro)
        etPasswordRegistro = findViewById(R.id.etPasswordRegistro)
        btnRegistrar = findViewById(R.id.btnRegistrar)
        btnVolverLogin = findViewById(R.id.btnVolverLogin)
        progressRegistro = findViewById(R.id.progressRegistro)

        btnRegistrar.setOnClickListener { intentarRegistro() }
        btnVolverLogin.setOnClickListener { finish() }
    }

    private fun intentarRegistro() {
        val nombre = etNombreRegistro.text.toString().trim()
        val correo = etCorreoRegistro.text.toString().trim()
        val password = etPasswordRegistro.text.toString()

        if (nombre.isEmpty() || nombre.length > 100) {
            Toast.makeText(this, "Escribe un nombre de 1 a 100 caracteres", Toast.LENGTH_SHORT).show()
            return
        }
        if (correo.isEmpty() || !android.util.Patterns.EMAIL_ADDRESS.matcher(correo).matches()) {
            Toast.makeText(this, "Escribe un correo electrónico válido", Toast.LENGTH_SHORT).show()
            return
        }
        if (password.length < 8 || password.toByteArray(StandardCharsets.UTF_8).size > 72) {
            Toast.makeText(this, "La contraseña debe tener al menos 8 caracteres", Toast.LENGTH_SHORT).show()
            return
        }

        val cuerpoJson = JSONObject().apply {
            put("nombre", nombre)
            put("correo", correo)
            put("password", password)
        }

        setCargando(true)
        val url = "${ApiClient.BASE_URL}registro.php"

        val request = JsonObjectRequest(
            Request.Method.POST,
            url,
            cuerpoJson,
            { response ->
                setCargando(false)
                val mensaje = response.optString("mensaje", "Usuario registrado")
                Toast.makeText(this, mensaje, Toast.LENGTH_SHORT).show()
                finish()
            },
            { error ->
                setCargando(false)
                val codigoHttp = error.networkResponse?.statusCode
                val detalle = extraerErrorServidor(error.networkResponse?.data)
                val mensaje = when {
                    detalle != null -> detalle
                    codigoHttp != null -> "Error HTTP $codigoHttp al registrar"
                    else -> "No se pudo conectar con el servidor"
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

    private fun setCargando(cargando: Boolean) {
        progressRegistro.visibility = if (cargando) View.VISIBLE else View.GONE
        btnRegistrar.isEnabled = !cargando
        btnVolverLogin.isEnabled = !cargando
    }
}