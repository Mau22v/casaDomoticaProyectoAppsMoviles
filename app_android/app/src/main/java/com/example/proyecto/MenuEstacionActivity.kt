package com.example.proyecto

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MenuEstacionActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_menu_estacion)

        // Permiso para mostrar notificaciones de alertas (Android 13+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100)
        }

        val prefs = getSharedPreferences("sesion_app", MODE_PRIVATE)
        val codigo = prefs.getString("estacion_codigo", "ESP32_01") ?: "ESP32_01"
        val nombre = prefs.getString("estacion_nombre", "") ?: ""

        findViewById<TextView>(R.id.tvNombreEstacionMenu).text =
            if (nombre.isNotBlank()) nombre else "Mi habitación"
        findViewById<TextView>(R.id.tvCodigoEstacionMenu).text = "Código: $codigo"

        findViewById<Button>(R.id.btnIrLecturaActual).setOnClickListener {
            startActivity(Intent(this, LecturaActualActivity::class.java))
        }
        findViewById<Button>(R.id.btnIrHistorialResumen).setOnClickListener {
            startActivity(Intent(this, HistorialResumenActivity::class.java))
        }
        findViewById<Button>(R.id.btnIrControlEstado).setOnClickListener {
            startActivity(Intent(this, ControlEstadoActivity::class.java))
        }
        findViewById<Button>(R.id.btnIrLimitesAlertas).setOnClickListener {
            startActivity(Intent(this, LimitesAlertasActivity::class.java))
        }
        findViewById<Button>(R.id.btnIrExportarSesion).setOnClickListener {
            startActivity(Intent(this, ExportarSesionActivity::class.java))
        }
        findViewById<Button>(R.id.btnCambiarEstacionMenu).setOnClickListener {
            startActivity(Intent(this, DispositivosActivity::class.java))
            finish()
        }
    }
}