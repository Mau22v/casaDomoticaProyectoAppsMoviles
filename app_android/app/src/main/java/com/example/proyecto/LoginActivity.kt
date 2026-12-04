package com.example.proyecto

import android.content.Intent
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

class LoginActivity : AppCompatActivity() {

    private lateinit var etCorreo: EditText
    private lateinit var etPassword: EditText
    private lateinit var btnEntrar: Button
    private lateinit var btnIrRegistro: Button
    private lateinit var progressLogin: ProgressBar

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_login)

        etCorreo = findViewById(R.id.etCorreo)
        etPassword = findViewById(R.id.etPassword)
        btnEntrar = findViewById(R.id.btnEntrar)
        btnIrRegistro = findViewById(R.id.btnIrRegistro)
        progressLogin = findViewById(R.id.progressLogin)

        btnEntrar.setOnClickListener { intentarLogin() }

        btnIrRegistro.setOnClickListener {
            startActivity(Intent(this, RegistroActivity::class.java))
        }
    }

    private fun intentarLogin() {
        val correo = etCorreo.text.toString().trim()
        val password = etPassword.text.toString()

        if (correo.isEmpty() || password.isEmpty()) {
            Toast.makeText(this, "Escribe tu correo y contraseña", Toast.LENGTH_SHORT).show()
            return
        }

        val cuerpoJson = JSONObject().apply {
            put("correo", correo)
            put("password", password)
        }

        setCargando(true)
        val url = "${ApiClient.BASE_URL}login.php"

        val request = JsonObjectRequest(
            Request.Method.POST,
            url,
            cuerpoJson,
            { response ->
                setCargando(false)
                val usuario = response.optJSONObject("usuario")
                val nombre = usuario?.optString("nombre", "") ?: ""

                getSharedPreferences("sesion_app", MODE_PRIVATE)
                    .edit()
                    .putBoolean("logueado", true)
                    .putString("usuario_nombre", nombre)
                    .putString("usuario_correo", usuario?.optString("correo", correo) ?: correo)
                    .apply()

                Toast.makeText(
                    this,
                    if (nombre.isNotEmpty()) "Bienvenido, $nombre" else "Sesión iniciada",
                    Toast.LENGTH_SHORT
                ).show()

                startActivity(Intent(this, DispositivosActivity::class.java))
                finish()
            },
            { error ->
                setCargando(false)
                val codigoHttp = error.networkResponse?.statusCode
                val detalleServidor = extraerErrorServidor(error.networkResponse?.data)
                val mensaje = when {
                    detalleServidor != null -> detalleServidor
                    codigoHttp != null -> "Error HTTP $codigoHttp al iniciar sesión"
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
        progressLogin.visibility = if (cargando) View.VISIBLE else View.GONE
        btnEntrar.isEnabled = !cargando
        btnIrRegistro.isEnabled = !cargando
    }
}