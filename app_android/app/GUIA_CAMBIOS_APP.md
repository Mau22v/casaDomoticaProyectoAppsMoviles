# Guía de cambios en la app Android — Casa inteligente

> **Para quien la use:** esta guía describe exactamente qué cambiar en el proyecto Android `proyecto` (Kotlin + Volley + layouts XML) para adaptarlo al nuevo enfoque de **hogar inteligente**. Si la vas a pasar a un asistente de IA, pégale este documento completo junto con los archivos mencionados y pídele que aplique **solo** estos cambios.

---

## 1. Contexto

El proyecto pasó de "estación de monitoreo ambiental" a **casa inteligente**. El ESP32 ahora tiene:

| Hardware | Qué hace |
|---|---|
| DHT11 | Temperatura y humedad |
| PIR | Detecta si hay alguien en el cuarto |
| LDR (fotoresistencia) | Nivel de luz, 0 a 100 % |
| Relé K1 | **Ventilador** |
| Relé K2 | **Lámpara** |
| LED rojo + buzzer | Alerta de temperatura o humedad |

**Lógica automática del ESP32:**
- Ventilador: se enciende si **hay alguien** y la temperatura o la humedad pasan su límite.
- Lámpara: se enciende si **hay alguien** y la luz está debajo del umbral (40 % por defecto).
- Si el cuarto queda vacío 30 s, apaga todo.
- En modo **manual**, obedece lo que mande la app.

**Ya está hecho y probado** (no hay que tocarlo):
- Base de datos con las columnas nuevas.
- Los PHP `mediciones.php`, `configuracion.php`, `control.php` y `estado_led.php` actualizados.
- Firmware del ESP32 enviando datos (HTTP 201).

---

## 2. Reglas importantes

1. **No renombrar** ids existentes de los layouts ni claves del JSON.
2. **`led_manual` y `estado_led` ahora significan el VENTILADOR.** Se conservaron esos nombres para no romper nada. Solo cambian los textos que ve el usuario.
3. **Lo nuevo de la lámpara** se llama `luz_manual` (orden) y `estado_luz` (estado reportado).
4. No tocar `LoginActivity`, `RegistroActivity`, `DispositivosActivity`, `LimitesAlertasActivity`, `ExportarSesionActivity`, `MenuEstacionActivity` ni `AlertaAdapter`: funcionan igual.
5. `ApiClient` ya maneja la cookie de sesión con `CookieManager`. **No quitarlo.**

---

## 3. Contrato de la API (lo que cambió)

### GET `mediciones.php?codigo=ESP32_01&vista=actual` (sin sesión)
```json
{
  "codigo": "ESP32_01",
  "medicion": {
    "id": 153,
    "temperatura": 25.8,
    "humedad": 23.0,
    "presencia": true,
    "nivel_luz": 97,
    "fecha": "2026-12-03 12:50:10"
  }
}
```
- `presencia` puede ser `true`, `false` o **`null`** (mediciones viejas).
- `nivel_luz` es un entero 0–100 o **`null`**.

### GET `mediciones.php?codigo=ESP32_01` (historial, últimas 20)
Cada elemento trae `presencia` y `nivel_luz`, **pero como texto** (`"1"`, `"0"`, `"97"` o `null`), porque esa consulta no convierte tipos. Hay que parsearlos con `toIntOrNull()`.

### GET `estado_led.php?codigo=ESP32_01` (con sesión)
```json
{
  "codigo": "ESP32_01",
  "estado_led": false,
  "estado_luz": true,
  "fecha_reporte_led": "2026-12-03 12:50:20"
}
```
`estado_led` = ventilador, `estado_luz` = lámpara.

### POST `control.php` (con sesión)
```json
{ "codigo": "ESP32_01", "modo": "manual", "led_manual": true, "luz_manual": false }
```
- En modo manual se puede mandar `led_manual`, `luz_manual` o los dos.
- En modo automático basta con `{"codigo": "ESP32_01", "modo": "automatico"}`.
- Respuesta: `200 {"mensaje": "Orden guardada", ...}`.

---

## 4. Cambios obligatorios

### 4.1 `ApiClient.kt` — IP del servidor

Cambiar `BASE_URL` por la IP de la computadora con XAMPP **en la red del hotspot** (se obtiene con `ipconfig` en esa computadora):

```kotlin
const val BASE_URL = "http://IP_DEL_SERVIDOR:8012/monitoreo_api/"
```

> La IP cambia cada vez que la computadora cambia de red. Revisarla antes de cada prueba y antes de la demo.

---

### 4.2 Lectura actual: mostrar presencia y luz

**`res/layout/activity_lectura_actual.xml`** — agregar estos dos `TextView` **justo después** de `tvHumedadActual`:

```xml
<TextView
    android:id="@+id/tvPresenciaActual"
    android:layout_width="match_parent"
    android:layout_height="wrap_content"
    android:layout_marginTop="10dp"
    android:text="Presencia: Sin mediciones"
    android:textSize="18sp" />

<TextView
    android:id="@+id/tvLuzActual"
    android:layout_width="match_parent"
    android:layout_height="wrap_content"
    android:layout_marginTop="10dp"
    android:text="Luz: Sin mediciones"
    android:textSize="18sp" />
```

**`LecturaActualActivity.kt`**

1. Declarar las vistas junto a las demás:
```kotlin
private lateinit var tvPresenciaActual: TextView
private lateinit var tvLuzActual: TextView
```

2. En `onCreate`, después de `tvHumedadActual = findViewById(...)`:
```kotlin
tvPresenciaActual = findViewById(R.id.tvPresenciaActual)
tvLuzActual = findViewById(R.id.tvLuzActual)
```

3. En `consultarLecturaActual()`, dentro del `else` donde se muestran temperatura y humedad, agregar:
```kotlin
val presencia: Boolean? =
    if (medicion.isNull("presencia")) null else medicion.optBoolean("presencia")
val luz: Int? =
    if (medicion.isNull("nivel_luz")) null else medicion.optInt("nivel_luz")

tvPresenciaActual.text = "Presencia: " + when (presencia) {
    true -> "Hay alguien"
    false -> "Cuarto vacío"
    null -> "Sin dato"
}
tvLuzActual.text = "Luz: " + (luz?.let { "$it %" } ?: "Sin dato")
```

4. En `mostrarSinMediciones()` agregar:
```kotlin
tvPresenciaActual.text = "Presencia: Sin mediciones"
tvLuzActual.text = "Luz: Sin mediciones"
```

---

### 4.3 Control: ventilador y lámpara

**`res/layout/activity_control_estado.xml`**

1. Cambiar solo los **textos** (no los ids):

| id | Texto nuevo |
|---|---|
| `tvTituloControl` | `Estado y control de la casa` |
| `tvEstadoLedPlaca` | `Ventilador reportado: --` |
| `tvFechaReporteLed` | `Último reporte: --` |
| `swLedManual` | `Ventilador encendido (manual)` |

2. Agregar **después** de `tvEstadoLedPlaca`:
```xml
<TextView
    android:id="@+id/tvEstadoLuzPlaca"
    android:layout_width="match_parent"
    android:layout_height="wrap_content"
    android:layout_marginTop="6dp"
    android:text="Lámpara reportada: --"
    android:textSize="16sp" />
```

3. Agregar **después** de `swLedManual`:
```xml
<com.google.android.material.switchmaterial.SwitchMaterial
    android:id="@+id/swLuzManual"
    android:layout_width="match_parent"
    android:layout_height="wrap_content"
    android:layout_marginTop="8dp"
    android:enabled="false"
    android:text="Lámpara encendida (manual)" />
```

**`ControlEstadoActivity.kt`**

1. Declarar:
```kotlin
private lateinit var tvEstadoLuzPlaca: TextView
private lateinit var swLuzManual: SwitchMaterial
```

2. En `onCreate`, con los demás `findViewById`:
```kotlin
tvEstadoLuzPlaca = findViewById(R.id.tvEstadoLuzPlaca)
swLuzManual = findViewById(R.id.swLuzManual)
```

3. Reemplazar el listener de `rgModo` para habilitar **los dos** switches:
```kotlin
rgModo.setOnCheckedChangeListener { _, checkedId ->
    val manual = checkedId == R.id.rbManual
    swLedManual.isEnabled = manual
    swLuzManual.isEnabled = manual
}
```

4. En `consultarEstadoLed()`, reemplazar el bloque de la respuesta exitosa (después de `progressControl.visibility = View.GONE`) por:
```kotlin
val fechaReporte = if (response.isNull("fecha_reporte_led")) null
else response.optString("fecha_reporte_led", "")

if (fechaReporte.isNullOrEmpty() || response.isNull("estado_led")) {
    tvEstadoLedPlaca.text = "Ventilador reportado: Sin reporte"
    tvEstadoLuzPlaca.text = "Lámpara reportada: Sin reporte"
    tvFechaReporteLed.text = "Último reporte: --"
} else {
    val ventilador = response.optBoolean("estado_led", false)
    tvEstadoLedPlaca.text =
        "Ventilador reportado: ${if (ventilador) "Encendido" else "Apagado"}"

    tvEstadoLuzPlaca.text = if (response.isNull("estado_luz")) {
        "Lámpara reportada: Sin reporte"
    } else {
        val lampara = response.optBoolean("estado_luz", false)
        "Lámpara reportada: ${if (lampara) "Encendida" else "Apagada"}"
    }

    tvFechaReporteLed.text = "Último reporte: $fechaReporte"
}
```
Y en el bloque de error, cambiar el texto del Toast a `"Error al consultar el estado de la casa"`.

5. En `enviarOrdenControl()`, dentro de `if (esManual)`, agregar la lámpara:
```kotlin
if (esManual) {
    put("led_manual", swLedManual.isChecked)   // ventilador
    put("luz_manual", swLuzManual.isChecked)   // lámpara
}
```

> El ESP32 consulta la configuración cada 5 s y reporta su estado cuando cambia, así que después de "Enviar orden" el estado reportado se actualiza en unos 5–7 s. Presionar "Actualizar estado" para verlo.

---

## 5. Cambios opcionales (suman puntos)

### 5.1 Historial con presencia y luz
En `MedicionAdapter.kt`, ampliar el modelo:
```kotlin
data class MedicionItem(
    val id: Int,
    val temperatura: Double,
    val humedad: Double,
    val fecha: String,
    val presencia: Boolean? = null,
    val nivelLuz: Int? = null
)
```
En `onBindViewHolder`:
```kotlin
val extra = buildString {
    item.presencia?.let { append(if (it) "  |  Ocupado" else "  |  Vacío") }
    item.nivelLuz?.let { append("  |  Luz $it %") }
}
holder.tvValores.text = "${item.temperatura} °C  |  ${item.humedad} %$extra"
```
En `HistorialResumenActivity.cargarHistorial()`, al armar cada elemento (recordar que en el historial vienen **como texto**):
```kotlin
val presencia = obj.optString("presencia", "").toIntOrNull()?.let { it == 1 }
val luz = obj.optString("nivel_luz", "").toIntOrNull()
lista.add(MedicionItem(id, temp, hum, fecha, presencia, luz))
```

### 5.2 Textos "Estación" → "Habitación"
Opcional y solo visual: cambiar los textos "Estación" por "Habitación" en layouts y `MenuEstacionActivity`. **No** cambiar claves de `SharedPreferences` (`estacion_codigo`, `estacion_nombre`).

### 5.3 Gráfica en el historial (RF06)
El requisito RF06 ya se cumple con los promedios de `resumen.php` (estadísticas). Si sobra tiempo, una gráfica de línea de temperatura en el historial suma valor (por ejemplo, con la librería MPAndroidChart).

---

## 6. Pruebas

Requisitos: servidor con XAMPP encendido, ESP32 conectado y celular en **el mismo hotspot**.

| # | Prueba | Resultado esperado |
|---|---|---|
| 1 | Iniciar sesión | Entra a Dispositivos sin error 401 |
| 2 | Lectura actual → Actualizar | Muestra temperatura, humedad, **presencia y luz** reales |
| 3 | Pasar la mano frente al PIR, esperar ~15 s y actualizar | Presencia: "Hay alguien" |
| 4 | Tapar la LDR, esperar ~15 s y actualizar | El % de luz baja |
| 5 | Control → Manual → solo **Lámpara** activada → Enviar orden | Lámpara física se enciende en ≤ 5 s; "Lámpara reportada: Encendida" al actualizar |
| 6 | Control → Manual → solo **Ventilador** activado → Enviar orden | Motor gira en ≤ 5 s; "Ventilador reportado: Encendido" |
| 7 | Control → Automático → Enviar orden | El ESP32 vuelve a decidir solo |
| 8 | Límites → bajar la temperatura a 1 °C menos de la actual | Alerta en la lista; LED rojo y buzzer en la maqueta |
| 9 | Historial y Exportar | Siguen funcionando igual |

Si algo responde **401 "Primero inicia sesión"**: volver a iniciar sesión (la sesión se pierde si se cierra la app o se reinicia XAMPP). Si responde **error de conexión**: revisar `BASE_URL`, que todos estén en el hotspot y el firewall (puerto TCP 8012).
