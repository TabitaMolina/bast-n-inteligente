/*
 * =========================================================================
 *  BASTÓN IoT - FIRMWARE PROTOTIPO FÍSICO CON SEGURIDAD MQTTS/TLS (ESP32)
 *  Asignatura: TI3042 - Aplicaciones Móviles para IoT (Unidad 4)
 *  Autor: Tabita Molina (migración Wokwi -> Hardware Real + Seguridad TLS)
 * =========================================================================
 *  Librería requerida en Arduino IDE:
 *    - PubSubClient (by Nick O'Leary)
 *
 *  Placa en Arduino IDE:
 *    - ESP32 Dev Module (paquete "esp32 by Espressif Systems")
 *
 *  Compatibilidad 100% con la App Android y Wear OS (com.tabita.baston):
 *    - Broker: broker.emqx.io (puerto 8883 con TLS / 1883 si USAR_TLS=false)
 *    - Telemetría (pub): tabita_molina/baston/telemetria
 *      JSON: {"distancia":45,"luz":1000,"peligro":false,"motivo":""}
 *    - Comandos  (sub): tabita_molina/baston/comandos
 *      Payload: "SILENCIAR"
 * =========================================================================
 */

#include <WiFi.h>
#include <WiFiClientSecure.h>
#include <PubSubClient.h>
#include <time.h>

// ===================== 1. CONFIGURACIÓN DE RED =====================
// IMPORTANTE: El ESP32 SOLO se conecta a redes WiFi de 2.4 GHz (NO 5 GHz).
const char* WIFI_SSID     = "Luis Santelices";
const char* WIFI_PASSWORD = "klapaucius";

// ===================== 2. CONFIGURACIÓN MQTTS (TLS) ================
const bool  USAR_TLS         = true;              // true = TLS puerto 8883 (Criterio 4.1.2.9)
const char* MQTT_SERVER      = "broker.emqx.io";
const int   MQTT_PORT        = USAR_TLS ? 8883 : 1883;
const char* TOPIC_TELEMETRIA = "tabita_molina/baston/telemetria";
const char* TOPIC_COMANDOS   = "tabita_molina/baston/comandos";

// Bundle de certificados raíz CA auténticos (DigiCert Global Root G2 + ISRG Root X1)
// Permite validar la identidad criptográfica de broker.emqx.io sin usar setInsecure()
static const char ROOT_CA_BUNDLE[] PROGMEM = R"EOF(
-----BEGIN CERTIFICATE-----
MIIDjjCCAnagAwIBAgIQAzrx5qcRqaC7KGSxHQn65TANBgkqhkiG9w0BAQsFADBhMQswCQYDVQQG
EwJVUzEVMBMGA1UEChMMRGlnaUNlcnQgSW5jMRkwFwYDVQQLExB3d3cuZGlnaWNlcnQuY29tMSAw
HgYDVQQDExdEaWdpQ2VydCBHbG9iYWwgUm9vdCBHMjAeFw0xMzA4MDExMjAwMDBaFw0zODAxMTUx
MjAwMDBaMGExCzAJBgNVBAYTAlVTMRUwEwYDVQQKEwxEaWdpQ2VydCBJbmMxGTAXBgNVBAsTEHd3
dy5kaWdpY2VydC5jb20xIDAeBgNVBAMTF0RpZ2lDZXJ0IEdsb2JhbCBSb290IEcyMIIBIjANBgkq
hkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEAuzfNNNx7a8myaJCtSnX/RrohCgiN9RlUyfuI2/Ou8jqJ
kTx65qsGGmvPrC3oXgkkRLpimn7Wo6h+4FR1IAWsULecYxpsMNzaHxmx1x7e/dfgy5SDN67sH0NO
3Xss0r0upS/kqbitOtSZpLYl6ZtrAGCSYP9PIUkY92eQq2EGnI/yuum06ZIya7XzV+hdG82MHauV
BJVJ8zUtluNJbd134/tJS7SsVQepj5WztCO7TG1F8PapspUwtP1MVYwnSlcUfIKdzXOS0xZKBgyM
UNGPHgm+F6HmIcr9g+UQvIOlCsRnKPZzFBQ9RnbDhxSJITRNrw9FDKZJobq7nMWxM4MphQIDAQAB
o0IwQDAPBgNVHRMBAf8EBTADAQH/MA4GA1UdDwEB/wQEAwIBhjAdBgNVHQ4EFgQUTiJUIBiV5uNu
5g/6+rkS7QYXjzkwDQYJKoZIhvcNAQELBQADggEBAGBnKJRvDkhj6zHd6mcY1Yl9PMWLSn/pvtsr
F9+wX3N3KjITOYFnQoQj8kVnNeyIv/iPsGEMNKSuIEyExtv4NeF22d+mQrvHRAiGfzZ0JFrabA0U
WTW98kndth/Jsw1HKj2ZL7tcu7XUIOGZX1NGFdtom/DzMNU+MeKNhJ7jitralj41E6Vf8PlwUHBH
QRFXGU7Aj64GxJUTFy8bJZ918rGOmaFvE7FBcf6IKshPECBV1/MUReXgRPTqh5Uykw7+U0b6LJ3/
iyK5S9kJRaTepLiaWN0bfVKfjllDiIGknibVb63dDcY3fe0Dkhvld1927jyNxF1WW6LZZm6zNTfl
MrY=
-----END CERTIFICATE-----
-----BEGIN CERTIFICATE-----
MIIFazCCA1OgAwIBAgIRAIIQz7DSQONZRGPgu2OCiwAwDQYJKoZIhvcNAQELBQAwTzELMAkGA1UE
BhMCVVMxKTAnBgNVBAoTIEludGVybmV0IFNlY3VyaXR5IFJlc2VhcmNoIEdyb3VwMRUwEwYDVQQD
EwxJU1JHIFJvb3QgWDEwHhcNMTUwNjA0MTEwNDM4WhcNMzUwNjA0MTEwNDM4WjBPMQswCQYDVQQG
EwJVUzEpMCcGA1UEChMgSW50ZXJuZXQgU2VjdXJpdHkgUmVzZWFyY2ggR3JvdXAxFTATBgNVBAMT
DElTUkcgUm9vdCBYMTCCAiIwDQYJKoZIhvcNAQEBBQADggIPADCCAgoCggIBAK3oJHP0FDfzm54r
Vygch77ct984kIxuPOZXoHj3dcKi/vVqbvYATyjb3miGbESTtrFj/RQSa78f0uoxmyF+0TM8ukj1
3Xnfs7j/EvEhmkvBioZxaUpmZmyPfjxwv60pIgbz5MDmgK7iS4+3mX6UA5/TR5d8mUgjU+g4rk8K
b4Mu0UlXjIB0ttov0DiNewNwIRt18jA8+o+u3dpjq+sWT8KOEUt+zwvo/7V3LvSye0rgTBIlDHCN
Aymg4VMk7BPZ7hm/ELNKjD+Jo2FR3qyHB5T0Y3HsLuJvW5iB4YlcNHlsdu87kGJ55tukmi8mxdAQ
4Q7e2RCOFvu396j3x+UCB5iPNgiV5+I3lg02dZ77DnKxHZu8A/lJBdiB3QW0KtZB6awBdpUKD9jf
1b0SHzUvKBds0pjBqAlkd25HN7rOrFleaJ1/ctaJxQZBKT5ZPt0m9STJEadao0xAH0ahmbWnOlFu
hjuefXKnEgV4We0+UXgVCwOPjdAvBbI+e0ocS3MFEvzG6uBQE3xDk3SzynTnjh8BCNAw1FtxNrQH
usEwMFxIt4I7mKZ9YIqioymCzLq9gwQbooMDQaHWBfEbwrbwqHyGO0aoSCqI3Haadr8faqU9GY/r
OPNk3sgrDQoo//fb4hVC1CLQJ13hef4Y53CIrU7m2Ys6xt0nUW7/vGT1M0NPAgMBAAGjQjBAMA4G
A1UdDwEB/wQEAwIBBjAPBgNVHRMBAf8EBTADAQH/MB0GA1UdDgQWBBR5tFnme7bl5AFzgAiIyBpY
9umbbjANBgkqhkiG9w0BAQsFAAOCAgEAVR9YqbyyqFDQDLHYGmkgJykIrGF1XIpu+ILlaS/V9lZL
ubhzEFnTIZd+50xx+7LSYK05qAvqFyFWhfFQDlnrzuBZ6brJFe+GnY+EgPbk6ZGQ3BebYhtF8GaV
0nxvwuo77x/Py9auJ/GpsMiu/X1+mvoiBOv/2X/qkSsisRcOj/KKNFtY2PwByVS5uCbMiogziUwt
hDyC3+6WVwW6LLv3xLfHTjuCvjHIInNzktHCgKQ5ORAzI4JMPJ+GslWYHb4phowim57iaztXOoJw
TdwJx4nLCgdNbOhdjsnvzqvHu7UrTkXWStAmzOVyyghqpZXjFaH3pO3JLF+l+/+sKAIuvtd7u+Nx
e5AW0wdeRlN8NwdCjNPElpzVmbUq4JUagEiuTDkHzsxHpFKVK7q4+63SM1N95R1NbdWhscdCb+ZA
JzVcoyi3B43njTOQ5yOf+1CceWxG1bQVs5ZufpsMljq4Ui0/1lvh+wjChP4kqKOJ2qxq4RgqsahD
YVvTH9w7jXbyLeiNdd8XM2w9U/t7y0Ff/9yi0GE44Za4rF2LN9d11TPAmRGunUHBcnWEvgJBQl9n
JEiU0Zsnvgc/ubhPgXRR4Xq37Z0j4r7g1SgEEzwxA57demyPxgcYxn/eR44/KJ4EBs+lVDR3veyJ
m+kXQ99b21/+jh5Xos1AnX5iItreGCc=
-----END CERTIFICATE-----
)EOF";

// ===================== 3. DEFINICIÓN DE PINES ======================
// Compatibles con ESP32-WROOM-32 de 30 y 38 pines
const int TRIG_PIN   = 5;   // HC-SR04 TRIG (salida 3.3V directa)
const int ECHO_PIN   = 18;  // HC-SR04 ECHO (USAR DIVISOR DE VOLTAJE 1kΩ + 2kΩ)
const int LDR_PIN    = 34;  // HW-077 señal (ADC1_CH6, seguro con WiFi activo)
const int LED_PIN    = 2;   // LED integrado del ESP32 (y/o LED externo)
const int BUZZER_PIN = 4;   // Módulo Buzzer Activo (pin I/O o S)
const int MOTOR_PIN  = 26;  // Base de transistor NPN (vía 1kΩ) para motor vibrador 3.3V

// ===================== 4. CALIBRACIÓN HARDWARE =====================
// A) Módulo Buzzer (MH-FMD de 3 pines):
//    - BUZZER_ES_PASIVO = true  -> genera pitido real por hardware PWM (LEDC) a máximo volumen.
//    - BUZZER_ES_PASIVO = false -> buzzer activo con oscilador interno (ON/OFF directo).
//    - BUZZER_ACTIVO_BAJO = true -> módulo "低电平触发" (apaga en 100% HIGH para cortar corriente en reposo).
const bool BUZZER_ES_PASIVO   = true;
const bool BUZZER_ACTIVO_BAJO = true;
const int  FREQ_OBSTACULO_HZ  = 2700;   // Pico de resonancia (pitido fuerte y agudo para obstáculo)
const int  FREQ_LUZ_HZ        = 1400;   // Pitido más grave para poca luz

// B) Sensor de luz HW-077 (3 pines):
//    - Si el 3er pin dice "DO" (y trae potenciómetro azul): pon true.
//    - Si el 3er pin dice "AO" o "S" (salida analógica):    pon false.
const bool HW077_ES_DIGITAL = true;

//    Solo si HW077_ES_DIGITAL == true:
//    En módulos LM393 (DO), normalmente HIGH = oscuro (poca luz).
//    Si marca peligro con luz y seguro a oscuras, cámbialo a false.
const bool HW077_OSCURO_ES_HIGH = true;

//    Solo si HW077_ES_DIGITAL == false (modo analógico 0..4095):
//    Si al tapar el sensor el valor en Monitor Serie SUBE, pon true.
//    Si al tapar el sensor el valor BAJA (como en Wokwi), pon false.
const bool LDR_ANALOGO_INVERSO = false;
const int  UMBRAL_LUZ_ANALOGO  = 500;   // Ajustar viendo el Monitor Serie

// C) Distancia de alerta (cm)
const int UMBRAL_DISTANCIA_CM = 30;     // Alerta si hay obstáculo a menos de 30 cm

// D) Tiempos (ms)
const unsigned long INTERVALO_TELEMETRIA_MS      = 2000;
const unsigned long INTERVALO_RECONEXION_WIFI_MS = 10000;
const unsigned long INTERVALO_RECONEXION_MQTT_MS = 5000;

// ===================== VARIABLES GLOBALES ==========================
WiFiClient       espClientPlain;
WiFiClientSecure espClientSecure;
PubSubClient     client;

bool relojSincronizado = false;
bool alarmaSilenciada  = false;
bool pulsoAlertaEstado = false;
bool buzzerSonando     = false;
int  ultimaFreqBuzzer  = FREQ_OBSTACULO_HZ;
unsigned long ultimoPulsoMs = 0;
unsigned long ultimoEnvioMs = 0;

// Buffer circular para resiliencia offline (guarda las últimas 30 lecturas)
const int MAX_BUF = 30;
String bufferLecturas[MAX_BUF];
int bufHead  = 0;
int bufCount = 0;

// ===================== CONTROL DE ACTUADORES =======================
void setBuzzer(bool encender, int freqHz) {
  if (BUZZER_ES_PASIVO) {
    if (encender) {
      if (freqHz > 0 && freqHz != ultimaFreqBuzzer) {
        ledcChangeFrequency(BUZZER_PIN, freqHz, 8);
        ultimaFreqBuzzer = freqHz;
      }
      ledcWrite(BUZZER_PIN, 128); // Onda cuadrada 50% -> pitido fuerte y claro
      buzzerSonando = true;
    } else {
      // 256 (8-bit full HIGH = 3.3V constante) apaga el transistor PNP del MH-FMD sin cortar LEDC
      ledcWrite(BUZZER_PIN, BUZZER_ACTIVO_BAJO ? 256 : 0);
      buzzerSonando = false;
    }
  } else {
    digitalWrite(BUZZER_PIN, BUZZER_ACTIVO_BAJO ? (encender ? LOW : HIGH) : (encender ? HIGH : LOW));
    buzzerSonando = encender;
  }
}

void setMotor(bool encender) {
  digitalWrite(MOTOR_PIN, encender ? HIGH : LOW);
}

void apagarAlertas() {
  digitalWrite(LED_PIN, LOW);
  setBuzzer(false, 0);
  setMotor(false);
  pulsoAlertaEstado = false;
}

// ===================== SINCRONIZACIÓN HORARIA NTP ==================
// Necesaria para validar la vigencia de certificados X.509 en TLS/MQTTS
void sincronizarHoraNTP() {
  if (!USAR_TLS || relojSincronizado || WiFi.status() != WL_CONNECTED) return;

  Serial.print("[NTP] Sincronizando reloj UTC para validacion TLS...");
  configTime(0, 0, "pool.ntp.org", "time.nist.gov");

  unsigned long inicio = millis();
  time_t ahora = time(nullptr);
  while (ahora < 1700000000 && (millis() - inicio < 4000)) {
    delay(200);
    Serial.print(".");
    ahora = time(nullptr);
  }

  if (ahora >= 1700000000) {
    relojSincronizado = true;
    Serial.println(" OK (epoch=" + String((unsigned long)ahora) + ")");
  } else {
    Serial.println(" Pendiente (se reintentara automaticamente)");
  }
}

// ===================== LECTURA DE SENSORES =========================
int leerDistanciaUnaVez() {
  digitalWrite(TRIG_PIN, LOW);
  delayMicroseconds(2);
  digitalWrite(TRIG_PIN, HIGH);
  delayMicroseconds(10);
  digitalWrite(TRIG_PIN, LOW);

  unsigned long duracion = pulseIn(ECHO_PIN, HIGH, 25000); // Timeout ~4.2 m
  if (duracion == 0) return 999;

  int cm = (int)(duracion * 0.0343 / 2.0);
  if (cm < 2 || cm > 400) return 999;
  return cm;
}

// Filtro de mediana de 3 muestras para eliminar falsos positivos en hardware real
int leerDistanciaFiltrada() {
  int a = leerDistanciaUnaVez();
  delay(20);
  int b = leerDistanciaUnaVez();
  delay(20);
  int c = leerDistanciaUnaVez();

  if (a > b) { int t = a; a = b; b = t; }
  if (b > c) { int t = b; b = c; c = t; }
  if (a > b) { int t = a; a = b; b = t; }
  return b;
}

void leerSensorLuz(int &valorLuz, bool &peligroLuz) {
  if (HW077_ES_DIGITAL) {
    int estado = digitalRead(LDR_PIN);
    peligroLuz = HW077_OSCURO_ES_HIGH ? (estado == HIGH) : (estado == LOW);
    valorLuz = peligroLuz ? 0 : 1000;
  } else {
    valorLuz = analogRead(LDR_PIN); // 0..4095 en ADC1
    peligroLuz = LDR_ANALOGO_INVERSO ? (valorLuz > UMBRAL_LUZ_ANALOGO)
                                     : (valorLuz < UMBRAL_LUZ_ANALOGO);
  }
}

// ===================== BUFFER CIRCULAR OFFLINE =====================
void agregarABuffer(const String &payload) {
  int idx = (bufHead + bufCount) % MAX_BUF;
  if (bufCount == MAX_BUF) {
    bufferLecturas[bufHead] = payload;
    bufHead = (bufHead + 1) % MAX_BUF;
  } else {
    bufferLecturas[idx] = payload;
    bufCount++;
  }
  Serial.println("[OFFLINE] Guardado en buffer (" + String(bufCount) + "/" + String(MAX_BUF) + ")");
}

void vaciarBufferParcial() {
  int enviados = 0;
  while (bufCount > 0 && client.connected() && enviados < 3) {
    String item = bufferLecturas[bufHead];
    if (client.publish(TOPIC_TELEMETRIA, item.c_str())) {
      bufHead = (bufHead + 1) % MAX_BUF;
      bufCount--;
      enviados++;
      client.loop();
      delay(30);
    } else {
      break;
    }
  }
  if (enviados > 0) {
    Serial.println("[SYNC] Sincronizadas " + String(enviados) + " lecturas (pendientes: " + String(bufCount) + ")");
  }
}

void guardarOEnviar(const String &payload) {
  if (client.connected()) {
    vaciarBufferParcial();
    if (client.publish(TOPIC_TELEMETRIA, payload.c_str())) {
      Serial.println("[MQTTS TX] " + payload);
    } else {
      agregarABuffer(payload);
    }
  } else {
    agregarABuffer(payload);
  }
}

// ===================== CALLBACK Y CONEXIONES =======================
void callback(char* topic, byte* payload, unsigned int length) {
  String mensaje = "";
  mensaje.reserve(length);
  for (unsigned int i = 0; i < length; i++) {
    mensaje += (char)payload[i];
  }
  mensaje.trim();

  Serial.println("[MQTTS RX] [" + String(topic) + "] " + mensaje);

  if (mensaje.equalsIgnoreCase("SILENCIAR")) {
    alarmaSilenciada = true;
    apagarAlertas();
    Serial.println(">>> ALARMA SILENCIADA REMOTAMENTE <<<");
  }
}

void gestionarWiFi() {
  static unsigned long ultimoIntento = 0;
  if (WiFi.status() == WL_CONNECTED) return;
  if (millis() - ultimoIntento < INTERVALO_RECONEXION_WIFI_MS) return;

  ultimoIntento = millis();
  Serial.println("[WiFi] Reintentando conexion a " + String(WIFI_SSID) + "...");
  WiFi.disconnect();
  WiFi.begin(WIFI_SSID, WIFI_PASSWORD);
}

void gestionarMQTT() {
  static unsigned long ultimoIntento = 0;
  if (WiFi.status() != WL_CONNECTED || client.connected()) return;
  if (millis() - ultimoIntento < INTERVALO_RECONEXION_MQTT_MS) return;

  ultimoIntento = millis();

  if (USAR_TLS && !relojSincronizado) {
    sincronizarHoraNTP();
    if (!relojSincronizado) return; // Espera a tener fecha válida para verificar certificado TLS
  }

  String clientId = "baston_esp32_" + String((uint32_t)ESP.getEfuseMac(), HEX);
  Serial.print("[MQTTS] Conectando a " + String(MQTT_SERVER) + ":" + String(MQTT_PORT) +
               " (TLS=" + String(USAR_TLS ? "ON" : "OFF") + ") como " + clientId + "... ");

  if (client.connect(clientId.c_str())) {
    Serial.println("OK!");
    client.subscribe(TOPIC_COMANDOS, 1); // QoS 1 para entrega garantizada de SILENCIAR
    Serial.println("[MQTTS] Suscrito (QoS 1) a: " + String(TOPIC_COMANDOS));
  } else {
    Serial.println("Fallo (rc=" + String(client.state()) + ")");
  }
}

// ===================== SETUP =======================================
void setup() {
  Serial.begin(115200);
  delay(300);
  Serial.println("\n=== INICIANDO BASTON IoT (HARDWARE FISICO + MQTTS TLS) ===");

  pinMode(TRIG_PIN, OUTPUT);
  pinMode(ECHO_PIN, INPUT);
  pinMode(LDR_PIN, INPUT);
  pinMode(LED_PIN, OUTPUT);
  pinMode(MOTOR_PIN, OUTPUT);
  if (BUZZER_ES_PASIVO) {
    ledcAttach(BUZZER_PIN, FREQ_OBSTACULO_HZ, 8);
  } else {
    pinMode(BUZZER_PIN, OUTPUT);
  }

  apagarAlertas();

  // Autotest breve de arranque (verifica LED, buzzer y motor vibrador)
  Serial.println("[TEST] Prueba breve de actuadores...");
  digitalWrite(LED_PIN, HIGH);
  setBuzzer(true, FREQ_OBSTACULO_HZ);
  setMotor(true);
  delay(200);
  apagarAlertas();

  // Configuración del transporte MQTT (cifrado TLS 1.2/1.3 o plano para depuración)
  if (USAR_TLS) {
    espClientSecure.setCACert(ROOT_CA_BUNDLE);
    client.setClient(espClientSecure);
  } else {
    client.setClient(espClientPlain);
  }
  client.setServer(MQTT_SERVER, MQTT_PORT);
  client.setCallback(callback);
  client.setBufferSize(512);
  client.setKeepAlive(30);

  // Conexión WiFi real 2.4 GHz (sin canal fijo de Wokwi)
  WiFi.mode(WIFI_STA);
  WiFi.setAutoReconnect(true);
  WiFi.begin(WIFI_SSID, WIFI_PASSWORD);
  Serial.print("[WiFi] Conectando a ");
  Serial.println(WIFI_SSID);

  int intentos = 0;
  while (WiFi.status() != WL_CONNECTED && intentos < 20) {
    delay(500);
    Serial.print(".");
    intentos++;
  }

  if (WiFi.status() == WL_CONNECTED) {
    Serial.println("\n[WiFi] Conectado! IP: " + WiFi.localIP().toString() +
                   " | RSSI: " + String(WiFi.RSSI()) + " dBm");
    sincronizarHoraNTP();
  } else {
    Serial.println("\n[WiFi] Sin conexion inicial. Iniciando en MODO OFFLINE autonomo...");
  }
}

// ===================== LOOP PRINCIPAL ==============================
void loop() {
  // 1. Mantener conectividad segura sin bloquear la detección de obstáculos
  gestionarWiFi();
  gestionarMQTT();
  if (client.connected()) {
    client.loop();
    if (bufCount > 0) vaciarBufferParcial();
  }

  // 2. Lectura de sensores
  int distancia = leerDistanciaFiltrada();
  int luz = 0;
  bool peligroLuz = false;
  leerSensorLuz(luz, peligroLuz);

  bool peligroDistancia = (distancia < UMBRAL_DISTANCIA_CM);
  bool peligro = peligroDistancia || peligroLuz;

  if (!peligro) {
    alarmaSilenciada = false;
  }

  // 3. Control de actuadores locales (100% independiente de Internet)
  if (peligro && !alarmaSilenciada) {
    digitalWrite(LED_PIN, HIGH);

    // Pulso háptico y sonoro diferenciado:
    // - Obstáculo cercano: pulso rápido (250 ms) + tono agudo (2400 Hz)
    // - Solo poca luz:     pulso moderado (600 ms) + tono grave (1200 Hz)
    unsigned long periodo = peligroDistancia ? 250 : 600;
    int freqTono = peligroDistancia ? FREQ_OBSTACULO_HZ : FREQ_LUZ_HZ;
    if (millis() - ultimoPulsoMs >= periodo) {
      ultimoPulsoMs = millis();
      pulsoAlertaEstado = !pulsoAlertaEstado;
      setBuzzer(pulsoAlertaEstado, freqTono);
      setMotor(pulsoAlertaEstado);
    }
  } else {
    apagarAlertas();
  }

  // 4. Envío de telemetría: INMEDIATO ante cambio de alerta (Report-by-Exception en borde)
  //    o cada 2 segundos en estado estable
  bool enviarPeligro = peligro && !alarmaSilenciada;
  String motivo = "";
  if (enviarPeligro) {
    if (peligroDistancia && peligroLuz) motivo = "Ambos";
    else if (peligroDistancia)          motivo = "Distancia";
    else if (peligroLuz)                motivo = "Luz";
  }

  static bool   ultimoPeligroEnviado = false;
  static String ultimoMotivoEnviado  = "";
  bool cambioCritico = (enviarPeligro != ultimoPeligroEnviado) || (motivo != ultimoMotivoEnviado);

  if ((cambioCritico && (millis() - ultimoEnvioMs >= 250)) ||
      (millis() - ultimoEnvioMs >= INTERVALO_TELEMETRIA_MS)) {
    ultimoEnvioMs = millis();
    ultimoPeligroEnviado = enviarPeligro;
    ultimoMotivoEnviado  = motivo;

    String payload = "{\"distancia\":" + String(distancia) +
                     ",\"luz\":" + String(luz) +
                     ",\"peligro\":" + (enviarPeligro ? "true" : "false") +
                     ",\"motivo\":\"" + motivo + "\"}";

    Serial.println("[SENSORES] Dist=" + String(distancia) + "cm | Luz=" + String(luz) +
                   " | RawLDR=" + String(HW077_ES_DIGITAL ? digitalRead(LDR_PIN) : analogRead(LDR_PIN)) +
                   " | Peligro=" + String(enviarPeligro ? "SI" : "NO") +
                   (motivo.length() > 0 ? " (" + motivo + ")" : ""));

    guardarOEnviar(payload);
  }

  delay(40);
}
