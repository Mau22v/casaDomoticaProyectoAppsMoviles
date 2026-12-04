package com.example.proyecto

import android.Manifest
import android.app.Activity
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.appcompat.app.AlertDialog
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.android.volley.Request
import com.android.volley.toolbox.JsonObjectRequest
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Clase Application: arranca el monitor de alertas al abrir la app.
 */
class CasaApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AlertaMonitor.iniciar(this)
    }
}

/**
 * Consulta alertas.php cada pocos segundos mientras la app está en pantalla
 * (en cualquier actividad). Si aparece una alerta pendiente nueva, muestra un
 * aviso dentro de la app y una notificación del sistema.
 *
 * Solo consulta si hay sesión iniciada y una habitación elegida. Se detiene
 * sola cuando la app pasa a segundo plano.
 */
object AlertaMonitor : Application.ActivityLifecycleCallbacks {

    private const val INTERVALO_MS = 10_000L
    private const val CANAL_ID = "alertas_limites"

    private lateinit var app: Application
    private val handler = Handler(Looper.getMainLooper())

    private var actividadesVisibles = 0
    private var actividadActual: Activity? = null
    private var dialogo: AlertDialog? = null

    /** Mayor id de alerta ya conocido. -1 = aún no se toma la línea base. */
    private var ultimoIdVisto = -1
    private var codigoVisto: String? = null
    private var consultando = false
    private var idNotificacion = 1000

    private val tarea = object : Runnable {
        override fun run() {
            consultar()
            handler.postDelayed(this, INTERVALO_MS)
        }
    }

    fun iniciar(application: Application) {
        app = application
        crearCanal()
        app.registerActivityLifecycleCallbacks(this)
    }

    // ---------- Consulta periódica ----------

    private fun consultar() {
        val prefs = app.getSharedPreferences("sesion_app", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("logueado", false)) {
            codigoVisto = null
            ultimoIdVisto = -1
            return
        }
        val codigo = prefs.getString("estacion_codigo", null) ?: return

        // Si cambió la habitación, se vuelve a tomar la línea base para no avisar alertas viejas
        if (codigo != codigoVisto) {
            codigoVisto = codigo
            ultimoIdVisto = -1
        }
        if (consultando) return
        consultando = true

        val url = "${ApiClient.BASE_URL}alertas.php?codigo=$codigo"
        val request = JsonObjectRequest(
            Request.Method.GET,
            url,
            null,
            { response ->
                consultando = false
                if (codigo != codigoVisto) return@JsonObjectRequest

                val array = response.optJSONArray("alertas")
                val nuevas = mutableListOf<AlertaItem>()
                var maxId = maxOf(ultimoIdVisto, 0)

                if (array != null) {
                    for (i in 0 until array.length()) {
                        val obj = array.optJSONObject(i) ?: continue
                        val id = obj.optInt("id", -1)
                        if (id < 1) continue
                        if (id > maxId) maxId = id
                        val atendida = obj.optBoolean("atendida", false)
                        if (ultimoIdVisto >= 0 && id > ultimoIdVisto && !atendida) {
                            nuevas.add(
                                AlertaItem(
                                    id,
                                    obj.optString("tipo", "alerta"),
                                    obj.optDouble("valor", 0.0),
                                    obj.optDouble("limite", 0.0),
                                    obj.optString("fecha", "--"),
                                    false
                                )
                            )
                        }
                    }
                }

                ultimoIdVisto = maxId
                if (nuevas.isNotEmpty()) {
                    avisar(nuevas.sortedByDescending { it.id })
                }
            },
            {
                // Sin conexión o sin sesión (401): se intenta de nuevo en la siguiente vuelta
                consultando = false
            }
        )
        request.setShouldCache(false)
        ApiClient.getQueue(app).add(request)
    }

    // ---------- Avisos ----------

    private fun avisar(nuevas: List<AlertaItem>) {
        val principal = nuevas.first()
        val unidad = if (principal.tipo.equals("temperatura", ignoreCase = true)) "°C" else "%"
        val nombreTipo = principal.tipo.replaceFirstChar { it.uppercase() }
        var mensaje = "$nombreTipo: ${principal.valor} $unidad (límite ${principal.limite} $unidad)"
        if (nuevas.size > 1) mensaje += "\ny ${nuevas.size - 1} alerta(s) más"

        mostrarNotificacion(mensaje)

        val actividad = actividadActual ?: return
        if (actividad is LimitesAlertasActivity) actividad.recargarAlertas()

        dialogo?.dismiss()
        val builder = MaterialAlertDialogBuilder(actividad)
            .setTitle("⚠️ Límite superado")
            .setMessage(mensaje)
            .setNegativeButton("Cerrar", null)
        if (actividad !is LimitesAlertasActivity) {
            builder.setPositiveButton("Ver alertas") { _, _ ->
                actividad.startActivity(Intent(actividad, LimitesAlertasActivity::class.java))
            }
        }
        dialogo = builder.show()
    }

    private fun mostrarNotificacion(mensaje: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) return

        val intent = Intent(app, LimitesAlertasActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pendiente = PendingIntent.getActivity(
            app, 0, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notificacion = NotificationCompat.Builder(app, CANAL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle("⚠️ Límite superado")
            .setContentText(mensaje.lineSequence().first())
            .setStyle(NotificationCompat.BigTextStyle().bigText(mensaje))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setAutoCancel(true)
            .setContentIntent(pendiente)
            .build()

        NotificationManagerCompat.from(app).notify(idNotificacion++, notificacion)
    }

    private fun crearCanal() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val canal = NotificationChannel(
                CANAL_ID,
                "Alertas de límites",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Avisa cuando la temperatura o la humedad superan su límite"
                enableVibration(true)
            }
            app.getSystemService(NotificationManager::class.java).createNotificationChannel(canal)
        }
    }

    // ---------- Ciclo de vida: solo consulta con la app visible ----------

    override fun onActivityStarted(activity: Activity) {
        actividadesVisibles++
        if (actividadesVisibles == 1) {
            handler.removeCallbacks(tarea)
            handler.post(tarea)
        }
    }

    override fun onActivityStopped(activity: Activity) {
        actividadesVisibles = maxOf(0, actividadesVisibles - 1)
        if (actividadesVisibles == 0) handler.removeCallbacks(tarea)
    }

    override fun onActivityResumed(activity: Activity) {
        actividadActual = activity
    }

    override fun onActivityPaused(activity: Activity) {
        if (actividadActual === activity) {
            actividadActual = null
            dialogo?.dismiss()
            dialogo = null
        }
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
    override fun onActivityDestroyed(activity: Activity) {}
}
