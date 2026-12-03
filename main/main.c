// ============================================
// CASA INTELIGENTE - CONFORT, AHORRO DE ENERGIA Y SEGURIDAD
// ESP32 (ESP-IDF) + DHT11 + PIR + LDR + FLAMA + RELE 2 CANALES
// API REST (PHP) + MySQL
// Basado en el firmware de monitoreo ambiental del equipo
// ============================================

#include <stdio.h>
#include <string.h>
#include <stdlib.h>
#include <stdbool.h>
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "driver/gpio.h"
#include "esp_adc/adc_oneshot.h"
#include "esp_log.h"
#include "esp_timer.h"
#include "esp_rom_sys.h"
#include "esp_wifi.h"
#include "esp_event.h"
#include "esp_netif.h"
#include "nvs_flash.h"
#include "esp_http_client.h"

// WiFi, URL del servidor y token (archivo privado, no se sube a GitHub)
#include "secretos.h"

#define CODIGO "ESP32_01"

// ============================================
// PINES
// ============================================
#define PIN_DHT        GPIO_NUM_4
#define PIN_RELE_VENT  GPIO_NUM_18   // K1: ventilador
#define PIN_RELE_LUZ   GPIO_NUM_19   // K2: lampara
#define PIN_LED_ROJO   GPIO_NUM_25   // alerta de temperatura/humedad
#define PIN_LED_VERDE  GPIO_NUM_26   // conectado al WiFi
#define PIN_BUZZER     GPIO_NUM_27
#define PIN_PIR        GPIO_NUM_35   // solo entrada
#define PIN_FLAMA      GPIO_NUM_32   // DO del sensor de flama
#define PIN_ASPERSOR   GPIO_NUM_33   // LED azul que simula los aspersores
#define LDR_CANAL      ADC_CHANNEL_6 // GPIO 34 (ADC1, funciona con WiFi)

#define RELE_ON  0   // el modulo de rele se activa con 0
#define RELE_OFF 1

// Nivel de DO cuando el sensor detecta flama (en estos modulos suele ser 0)
#define FLAMA_ACTIVA 1
// Lecturas seguidas iguales para confirmar un cambio (evita falsas alarmas)
#define FLAMA_CONFIRMAR 3

// ============================================
// TIEMPOS (milisegundos)
// ============================================
#define PERIODO_SENSOR 3000    // DHT11
#define PERIODO_LUZ    250     // LDR
#define PERIODO_CONFIG 5000    // consultar configuracion
#define PERIODO_ENVIO  15000   // enviar medicion y reporte
#define ESPERA_PIR     60000   // el PIR se estabiliza ~1 min

static const char *TAG = "casa";

// ============================================
// VARIABLES
// ============================================

// Lecturas
static float temperatura = 0, humedad = 0;
static bool lecturaValida = false;   // la ultima lectura del DHT fue correcta
static bool hayLectura = false;      // ya hubo al menos una lectura correcta
static int nivelLuz = 0;             // 0 a 100 %
static bool presenciaPir = false;    // el PIR detecta algo en este momento
static bool ocupado = false;         // hubo presencia dentro de tiempoVacio
static bool huboPresencia = false;
static int64_t ultimaPresencia = 0;

// Configuracion (se actualiza desde configuracion.php)
static float limiteTemperatura = 30, limiteHumedad = 75;
static int umbralLuz = 40;           // debajo de este % esta oscuro
static int tiempoVacio = 30;         // segundos sin presencia para apagar todo
static bool automatico = true;
static bool ventiladorManual = false;  // led_manual en la base de datos
static bool luzManual = false;

// Seguridad
static bool hayFuego = false;        // flama confirmada
static int  contadorFlama = 0;
static bool envioUrgente = false;    // mandar medicion ya, sin esperar 15 s

// Estado de los actuadores
static bool estadoVentilador = false, estadoLuz = false, alertaActiva = false;
static bool estadoAspersor = false;
static bool reportePendiente = true;

static volatile bool wifiConectado = false;
static adc_oneshot_unit_handle_t adc1;
static portMUX_TYPE dht_mux = portMUX_INITIALIZER_UNLOCKED;
static char respuesta[512];

static int64_t ms(void) { return esp_timer_get_time() / 1000; }

// ============================================
// AYUDANTES DE HARDWARE
// ============================================

static void salida(gpio_num_t pin, int nivel)
{
    gpio_reset_pin(pin);
    gpio_set_direction(pin, GPIO_MODE_OUTPUT);
    gpio_set_level(pin, nivel);
}

static void escribir_rele(gpio_num_t pin, bool encender)
{
    gpio_set_level(pin, encender ? RELE_ON : RELE_OFF);
}

static void pitido(int duracion)
{
    gpio_set_level(PIN_BUZZER, 1);
    vTaskDelay(pdMS_TO_TICKS(duracion));
    gpio_set_level(PIN_BUZZER, 0);
}

// ============================================
// DHT11
// ============================================

static int esperar(int nivel, int limite_us)
{
    int64_t inicio = esp_timer_get_time();
    while (gpio_get_level(PIN_DHT) == nivel) {
        if (esp_timer_get_time() - inicio > limite_us) return -1;
    }
    return (int)(esp_timer_get_time() - inicio);
}

static bool leer_dht11(float *t, float *h)
{
    uint8_t d[5] = {0};

    gpio_set_level(PIN_DHT, 0);
    esp_rom_delay_us(20000);          // senal de inicio: 20 ms
    gpio_set_level(PIN_DHT, 1);
    esp_rom_delay_us(30);

    portENTER_CRITICAL(&dht_mux);
    bool ok = esperar(1, 60) >= 0 && esperar(0, 100) >= 0 && esperar(1, 100) >= 0;
    for (int i = 0; ok && i < 40; i++) {
        if (esperar(0, 70) < 0) { ok = false; break; }
        int alto = esperar(1, 100);
        if (alto < 0) { ok = false; break; }
        d[i / 8] <<= 1;
        if (alto > 40) d[i / 8] |= 1;
    }
    portEXIT_CRITICAL(&dht_mux);

    if (!ok) return false;
    if ((uint8_t)(d[0] + d[1] + d[2] + d[3]) != d[4]) return false;

    *h = d[0] + d[1] / 10.0f;
    *t = d[2] + d[3] / 10.0f;
    return true;
}

// ============================================
// SENSORES
// ============================================

static void actualizar_presencia(void)
{
    // Ignorar el PIR mientras se estabiliza
    if (ms() < ESPERA_PIR) {
        presenciaPir = false;
        ocupado = false;
        return;
    }

    presenciaPir = gpio_get_level(PIN_PIR) == 1;

    if (presenciaPir) {
        ultimaPresencia = ms();
        huboPresencia = true;
    }

    // Sigue "ocupado" hasta tiempoVacio segundos despues de la ultima
    // deteccion (el PIR no detecta a alguien que esta quieto).
    ocupado = huboPresencia && (ms() - ultimaPresencia) < (int64_t) tiempoVacio * 1000;
}

static void leer_luz(void)
{
    int crudo = 0;
    if (adc_oneshot_read(adc1, LDR_CANAL, &crudo) == ESP_OK) {
        nivelLuz = crudo * 100 / 4095;
    }
}

static void leer_flama(void)
{
    bool detecta = gpio_get_level(PIN_FLAMA) == FLAMA_ACTIVA;

    // Solo cambiar el estado si se repite FLAMA_CONFIRMAR veces seguidas
    if (detecta != hayFuego) {
        contadorFlama++;
        if (contadorFlama >= FLAMA_CONFIRMAR) {
            hayFuego = detecta;
            contadorFlama = 0;
            envioUrgente = true;
            if (hayFuego) {
                ESP_LOGW(TAG, "FUEGO DETECTADO: aspersores encendidos");
            } else {
                ESP_LOGI(TAG, "Fuego controlado: aspersores apagados");
            }
        }
    } else {
        contadorFlama = 0;
    }
}

static void leer_sensor(void)
{
    float t, h;
    lecturaValida = leer_dht11(&t, &h);

    if (!lecturaValida) {
        ESP_LOGW(TAG, "Error de lectura del DHT11.");
        return;
    }

    temperatura = t;
    humedad = h;
    hayLectura = true;

    ESP_LOGI(TAG, "Temp: %.1f C | Hum: %.1f %% | Luz: %d%% | PIR: %s | Ocupado: %s | "
             "Fuego: %s | Ventilador: %s | Lampara: %s | Aspersor: %s | Modo: %s",
             temperatura, humedad, nivelLuz,
             presenciaPir ? "SI" : "no",
             ocupado ? "SI" : "no",
             hayFuego ? "SI" : "no",
             estadoVentilador ? "ON" : "off",
             estadoLuz ? "ON" : "off",
             estadoAspersor ? "ON" : "off",
             automatico ? "automatico" : "manual");
}

// ============================================
// CONTROL AUTOMATICO Y MANUAL
// ============================================

static void aplicar_control(void)
{
    bool calor = hayLectura &&
                 (temperatura >= limiteTemperatura || humedad >= limiteHumedad);

    bool nuevoVentilador, nuevaLuz;

    if (automatico) {
        nuevoVentilador = ocupado && calor;              // alguien + calor/humedad
        nuevaLuz = ocupado && nivelLuz < umbralLuz;      // alguien + oscuro
    } else {
        nuevoVentilador = ventiladorManual;
        nuevaLuz = luzManual;
    }

    // SEGURIDAD: con fuego, el ventilador se apaga siempre (no avivar la flama),
    // aunque este en modo manual. Los aspersores son siempre automaticos.
    if (hayFuego) {
        nuevoVentilador = false;
    }

    if (hayFuego != estadoAspersor) {
        gpio_set_level(PIN_ASPERSOR, hayFuego ? 1 : 0);
        estadoAspersor = hayFuego;
        reportePendiente = true;
    }

    if (nuevoVentilador != estadoVentilador) {
        escribir_rele(PIN_RELE_VENT, nuevoVentilador);
        estadoVentilador = nuevoVentilador;
        reportePendiente = true;
        ESP_LOGI(TAG, "%s", estadoVentilador ? "Ventilador encendido" : "Ventilador apagado");
    }

    if (nuevaLuz != estadoLuz) {
        escribir_rele(PIN_RELE_LUZ, nuevaLuz);
        estadoLuz = nuevaLuz;
        reportePendiente = true;
        ESP_LOGI(TAG, "%s", estadoLuz ? "Lampara encendida" : "Lampara apagada");
    }

    // Alarma de fuego: LED rojo y buzzer intermitentes mientras dure
    if (hayFuego) {
        bool fase = (ms() / 250) % 2;   // cambia cada 250 ms
        gpio_set_level(PIN_LED_ROJO, fase);
        gpio_set_level(PIN_BUZZER, fase);
        alertaActiva = calor;
        return;
    }
    gpio_set_level(PIN_BUZZER, 0);

    // Alerta de calor/humedad: LED rojo fijo, pitido solo al empezar
    gpio_set_level(PIN_LED_ROJO, calor ? 1 : 0);

    if (calor && !alertaActiva) {
        ESP_LOGW(TAG, "ALERTA: temperatura o humedad sobre el limite");
        pitido(300);
    }
    alertaActiva = calor;
}

// ============================================
// LECTURA SENCILLA DEL JSON DE configuracion.php
// (el formato lo controla nuestro PHP, asi que no hace falta una libreria)
// ============================================

static const char *buscar_valor(const char *json, const char *clave)
{
    char patron[48];
    snprintf(patron, sizeof(patron), "\"%s\":", clave);
    const char *p = strstr(json, patron);
    if (!p) return NULL;
    p += strlen(patron);
    while (*p == ' ') p++;
    return p;
}

static bool json_numero(const char *json, const char *clave, float *salida_valor)
{
    const char *p = buscar_valor(json, clave);
    if (!p) return false;
    char *fin;
    float v = strtof(p, &fin);
    if (fin == p) return false;
    *salida_valor = v;
    return true;
}

static bool json_bool(const char *json, const char *clave, bool *salida_valor)
{
    const char *p = buscar_valor(json, clave);
    if (!p) return false;
    if (strncmp(p, "true", 4) == 0)  { *salida_valor = true;  return true; }
    if (strncmp(p, "false", 5) == 0) { *salida_valor = false; return true; }
    return false;
}

static bool json_texto(const char *json, const char *clave, char *salida_texto, size_t tam)
{
    const char *p = buscar_valor(json, clave);
    if (!p || *p != '"') return false;
    p++;
    size_t i = 0;
    while (*p && *p != '"' && i < tam - 1) salida_texto[i++] = *p++;
    salida_texto[i] = '\0';
    return true;
}

// ============================================
// SOLICITUDES HTTP
// cuerpo == NULL -> GET; si no -> POST con JSON
// ============================================

static int solicitar(const char *ruta, const char *cuerpo)
{
    char url[200];
    snprintf(url, sizeof(url), "%s%s", URL_BASE, ruta);

    esp_http_client_config_t cfg = {
        .url = url,
        .timeout_ms = 3000,
    };
    esp_http_client_handle_t cliente = esp_http_client_init(&cfg);
    if (cliente == NULL) return -1;

    esp_http_client_set_header(cliente, "X-Device-Token", TOKEN);

    int largo = 0;
    if (cuerpo != NULL) {
        largo = strlen(cuerpo);
        esp_http_client_set_method(cliente, HTTP_METHOD_POST);
        esp_http_client_set_header(cliente, "Content-Type", "application/json");
    } else {
        esp_http_client_set_method(cliente, HTTP_METHOD_GET);
    }

    int codigoHttp = -1;
    respuesta[0] = '\0';

    if (esp_http_client_open(cliente, largo) == ESP_OK) {
        if (largo > 0) {
            esp_http_client_write(cliente, cuerpo, largo);
        }
        esp_http_client_fetch_headers(cliente);
        codigoHttp = esp_http_client_get_status_code(cliente);

        int total = 0, n;
        while (total < (int) sizeof(respuesta) - 1 &&
               (n = esp_http_client_read(cliente, respuesta + total,
                                         sizeof(respuesta) - 1 - total)) > 0) {
            total += n;
        }
        respuesta[total] = '\0';
    }

    esp_http_client_close(cliente);
    esp_http_client_cleanup(cliente);

    if (codigoHttp < 200 || codigoHttp >= 300) {
        ESP_LOGW(TAG, "%s | HTTP %d | %s", ruta, codigoHttp, respuesta);
    }
    return codigoHttp;
}

// ============================================
// CONSULTAR CONFIGURACION (configuracion.php)
// ============================================

static void consultar_configuracion(void)
{
    if (solicitar("configuracion.php?codigo=" CODIGO, NULL) != 200) return;

    char modo[16];
    float limT, limH;
    bool vent;

    if (!json_texto(respuesta, "modo", modo, sizeof(modo)) ||
        (strcmp(modo, "automatico") != 0 && strcmp(modo, "manual") != 0) ||
        !json_numero(respuesta, "limite_temperatura", &limT) ||
        !json_numero(respuesta, "limite_humedad", &limH) ||
        !json_bool(respuesta, "led_manual", &vent)) {
        ESP_LOGW(TAG, "La configuracion recibida esta incompleta: %s", respuesta);
        return;
    }

    automatico = strcmp(modo, "automatico") == 0;
    limiteTemperatura = limT;
    limiteHumedad = limH;
    ventiladorManual = vent;

    // Campos nuevos (si no vienen, se quedan igual)
    bool luz;
    float valor;
    if (json_bool(respuesta, "luz_manual", &luz)) luzManual = luz;
    if (json_numero(respuesta, "umbral_luz", &valor)) umbralLuz = (int) valor;
    if (json_numero(respuesta, "tiempo_vacio", &valor) && valor > 0) tiempoVacio = (int) valor;
}

// ============================================
// ENVIAR MEDICION (mediciones.php)
// ============================================

static void enviar_medicion(void)
{
    char cuerpo[220];
    snprintf(cuerpo, sizeof(cuerpo),
             "{\"codigo\":\"%s\",\"temperatura\":%.1f,\"humedad\":%.1f,"
             "\"presencia\":%s,\"nivel_luz\":%d,\"flama\":%s}",
             CODIGO, temperatura, humedad,
             ocupado ? "true" : "false", nivelLuz,
             hayFuego ? "true" : "false");

    if (solicitar("mediciones.php", cuerpo) == 201) {
        ESP_LOGI(TAG, "Medicion guardada | HTTP 201 | %s", respuesta);
    }
}

// ============================================
// REPORTAR ACTUADORES (estado_led.php)
// estado_led = ventilador, estado_luz = lampara
// ============================================

static void reportar_estado(void)
{
    char cuerpo[120];
    snprintf(cuerpo, sizeof(cuerpo),
             "{\"codigo\":\"%s\",\"estado_led\":%s,\"estado_luz\":%s}",
             CODIGO,
             estadoVentilador ? "true" : "false",
             estadoLuz ? "true" : "false");

    if (solicitar("estado_led.php", cuerpo) == 200) {
        reportePendiente = false;
        ESP_LOGI(TAG, "Estado reportado | Ventilador: %s | Lampara: %s",
                 estadoVentilador ? "ON" : "off", estadoLuz ? "ON" : "off");
    }
}

// ============================================
// WIFI
// ============================================

static void manejador_wifi(void *arg, esp_event_base_t base, int32_t id, void *datos)
{
    if (base == WIFI_EVENT && id == WIFI_EVENT_STA_START) {
        esp_wifi_connect();
    } else if (base == WIFI_EVENT && id == WIFI_EVENT_STA_DISCONNECTED) {
        wifi_event_sta_disconnected_t *d = (wifi_event_sta_disconnected_t *) datos;
        ESP_LOGW(TAG, "WiFi desconectado, motivo: %d", d->reason);
        wifiConectado = false;
        vTaskDelay(pdMS_TO_TICKS(1000));   // esperar un poco antes de reintentar
        esp_wifi_connect();
    } else if (base == IP_EVENT && id == IP_EVENT_STA_GOT_IP) {
        ip_event_got_ip_t *evento = (ip_event_got_ip_t *) datos;
        ESP_LOGI(TAG, "WiFi conectado. IP del ESP32: " IPSTR, IP2STR(&evento->ip_info.ip));
        wifiConectado = true;
    }
}

static void iniciar_wifi(void)
{
    esp_err_t r = nvs_flash_init();
    if (r == ESP_ERR_NVS_NO_FREE_PAGES || r == ESP_ERR_NVS_NEW_VERSION_FOUND) {
        ESP_ERROR_CHECK(nvs_flash_erase());
        r = nvs_flash_init();
    }
    ESP_ERROR_CHECK(r);

    ESP_ERROR_CHECK(esp_netif_init());
    ESP_ERROR_CHECK(esp_event_loop_create_default());
    esp_netif_create_default_wifi_sta();

    wifi_init_config_t cfg = WIFI_INIT_CONFIG_DEFAULT();
    ESP_ERROR_CHECK(esp_wifi_init(&cfg));

    ESP_ERROR_CHECK(esp_event_handler_instance_register(
        WIFI_EVENT, ESP_EVENT_ANY_ID, &manejador_wifi, NULL, NULL));
    ESP_ERROR_CHECK(esp_event_handler_instance_register(
        IP_EVENT, IP_EVENT_STA_GOT_IP, &manejador_wifi, NULL, NULL));

    wifi_config_t wc = {0};
    strncpy((char *) wc.sta.ssid, WIFI_SSID, sizeof(wc.sta.ssid));
    strncpy((char *) wc.sta.password, WIFI_PASSWORD, sizeof(wc.sta.password));

    ESP_ERROR_CHECK(esp_wifi_set_mode(WIFI_MODE_STA));
    ESP_ERROR_CHECK(esp_wifi_set_config(WIFI_IF_STA, &wc));
    ESP_ERROR_CHECK(esp_wifi_start());
}

// ============================================
// TAREA PRINCIPAL (en el nucleo 1, separada del WiFi)
// ============================================

static void tarea_principal(void *arg)
{
    int64_t ultimaLectura = 0, ultimaLuz = 0, ultimaConsulta = 0;
    int64_t ultimoEnvio = 0, ultimoReporte = 0;
    bool estabaConectado = false;

    vTaskDelay(pdMS_TO_TICKS(2000));   // el DHT11 necesita ~2 s al encender

    while (1) {
        int64_t ahora = ms();

        if (ahora - ultimaLuz >= PERIODO_LUZ) {
            ultimaLuz = ahora;
            leer_luz();
        }

        if (ahora - ultimaLectura >= PERIODO_SENSOR) {
            ultimaLectura = ahora;
            leer_sensor();
        }

        leer_flama();        // cada 50 ms, para reaccionar rapido
        actualizar_presencia();
        aplicar_control();   // funciona aunque no haya WiFi

        bool conectado = wifiConectado;
        gpio_set_level(PIN_LED_VERDE, conectado ? 1 : 0);

        if (conectado) {
            bool recienConectado = !estabaConectado;
            estabaConectado = true;

            if (recienConectado || ahora - ultimaConsulta >= PERIODO_CONFIG) {
                ultimaConsulta = ahora;
                consultar_configuracion();
            }

            // Normal: cada 15 s. Si cambia el fuego: de inmediato.
            if (hayLectura && (envioUrgente ||
                (lecturaValida && ahora - ultimoEnvio >= PERIODO_ENVIO))) {
                ultimoEnvio = ahora;
                envioUrgente = false;
                enviar_medicion();
            }

            bool tocaReintento = reportePendiente && ahora - ultimoReporte >= 2000;
            if (recienConectado || tocaReintento || ahora - ultimoReporte >= PERIODO_ENVIO) {
                ultimoReporte = ahora;
                reportar_estado();
            }
        } else {
            estabaConectado = false;
        }

        vTaskDelay(pdMS_TO_TICKS(50));
    }
}

// ============================================
// APP_MAIN
// ============================================

void app_main(void)
{
    // Actuadores apagados
    salida(PIN_RELE_VENT, RELE_OFF);
    salida(PIN_RELE_LUZ, RELE_OFF);
    salida(PIN_LED_ROJO, 0);
    salida(PIN_LED_VERDE, 0);
    salida(PIN_BUZZER, 0);
    salida(PIN_ASPERSOR, 0);

    // Sensor de flama
    gpio_reset_pin(PIN_FLAMA);
    gpio_set_direction(PIN_FLAMA, GPIO_MODE_INPUT);

    // PIR
    gpio_reset_pin(PIN_PIR);
    gpio_set_direction(PIN_PIR, GPIO_MODE_INPUT);

    // DHT11
    gpio_reset_pin(PIN_DHT);
    gpio_set_direction(PIN_DHT, GPIO_MODE_INPUT_OUTPUT_OD);
    gpio_set_pull_mode(PIN_DHT, GPIO_PULLUP_ONLY);
    gpio_set_level(PIN_DHT, 1);

    // LDR
    adc_oneshot_unit_init_cfg_t cu = { .unit_id = ADC_UNIT_1 };
    ESP_ERROR_CHECK(adc_oneshot_new_unit(&cu, &adc1));
    adc_oneshot_chan_cfg_t cc = { .atten = ADC_ATTEN_DB_12, .bitwidth = ADC_BITWIDTH_DEFAULT };
    ESP_ERROR_CHECK(adc_oneshot_config_channel(adc1, LDR_CANAL, &cc));

    ESP_LOGI(TAG, "Iniciando casa inteligente %s...", CODIGO);
    ESP_LOGI(TAG, "El PIR se ignora el primer minuto mientras se estabiliza.");
    pitido(100);

    iniciar_wifi();

    xTaskCreatePinnedToCore(tarea_principal, "principal", 8192, NULL, 5, NULL, 1);
}