package com.tabita.baston.wear

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.Wearable
import com.google.firebase.firestore.ktx.firestore
import com.google.firebase.ktx.Firebase
import com.hivemq.client.mqtt.MqttClient
import com.hivemq.client.mqtt.datatypes.MqttQos
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

// Cuenta que se muestra en la lista del reloj
data class CuentaItem(val id: String, val etiqueta: String, val esGoogle: Boolean)

class AppViewModel(app: Application) : AndroidViewModel(app) {

    private val prefs: SharedPreferences = crearPrefs(app)
    private var usuarioId: String? = prefs.getString("usuario_id", null)

    // Estado de sesión
    var logueado by mutableStateOf(usuarioId != null)
    var cargando by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var saludo by mutableStateOf("")

    // Lista de cuentas (solo cuentas con RUT)
    var cuentas by mutableStateOf<List<CuentaItem>>(emptyList())
    var cargandoCuentas by mutableStateOf(false)

    // Estado del enlace con el celular (null = revisando)
    var celularConectado by mutableStateOf<Boolean?>(null)

    // Estados IoT
    var distancia by mutableStateOf(0)
    var luz by mutableStateOf(0)
    var peligro by mutableStateOf(false)
    var motivo by mutableStateOf("")
    var mqttConectado by mutableStateOf(false)
    var ultimaActualizacion by mutableStateOf("")

    private var mqttClient: com.hivemq.client.mqtt.mqtt3.Mqtt3AsyncClient? = null
    private val db = Firebase.firestore
    private val dataClient = Wearable.getDataClient(app)
    private val messageClient = Wearable.getMessageClient(app)
    private val nodeClient = Wearable.getNodeClient(app)

    // Escucha la sesión que envía el celular por Data Layer
    private val listenerSesion = DataClient.OnDataChangedListener { eventos ->
        for (evento in eventos) {
            if (evento.type == DataEvent.TYPE_CHANGED && evento.dataItem.uri.path == "/sesion") {
                val id = DataMapItem.fromDataItem(evento.dataItem).dataMap.getString("userId", "") ?: ""
                viewModelScope.launch(Dispatchers.Main) {
                    procesarSesionRecibida(id)
                }
            }
        }
    }

    // Escucha mensajes instantáneos desde el celular (sin deduplicación)
    private val listenerMensajes = MessageClient.OnMessageReceivedListener { evento ->
        if (evento.path == "/sesion") {
            val id = String(evento.data, Charsets.UTF_8)
            Log.d("SESION", "⚡ Mensaje /sesion recibido directo del celular: '$id'")
            viewModelScope.launch(Dispatchers.Main) {
                procesarSesionRecibida(id)
            }
        }
    }

    init {
        usuarioId?.let { id ->
            conectarMqtt()
            verificarUsuarioGuardado(id)
            cargarSaludo(id)
        }
        dataClient.addListener(listenerSesion)
        messageClient.addListener(listenerMensajes)
        reintentarSesion()
    }

    override fun onCleared() {
        dataClient.removeListener(listenerSesion)
        messageClient.removeListener(listenerMensajes)
        mqttClient?.disconnect()
        mqttClient = null
        super.onCleared()
    }

    private fun crearPrefs(ctx: Context): SharedPreferences = try {
        val masterKey = MasterKey.Builder(ctx)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            ctx, "sesion_wear_segura", masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    } catch (e: Exception) {
        ctx.getSharedPreferences("sesion_wear_fallback", Context.MODE_PRIVATE)
    }

    private fun hashPassword(password: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(password.toByteArray())
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun normalizarRut(rut: String): String =
        rut.replace(Regex("[^0-9kK-]"), "").uppercase()

    // Oculta el centro del RUT: 9209826-5 -> 92••••6-5
    private fun enmascarar(rut: String): String =
        if (rut.length <= 5) rut else rut.take(2) + "•".repeat(rut.length - 5) + rut.takeLast(3)

    // --- ENLACE CON EL CELULAR ---
    private fun revisarEnlace() {
        nodeClient.connectedNodes
            .addOnSuccessListener { nodos ->
                Log.d("SESION", "Celulares enlazados: ${nodos.size} ${nodos.map { it.displayName }}")
                celularConectado = nodos.isNotEmpty()
                // Si el reloj aún no está logueado, pide la sesión activa directo al celular
                if (!logueado) {
                    for (nodo in nodos) {
                        messageClient.sendMessage(nodo.id, "/pedir_sesion", ByteArray(0))
                    }
                }
            }
            .addOnFailureListener {
                Log.e("SESION", "Error al buscar el celular: ${it.message}")
                celularConectado = false
            }
    }

    // Vuelve a revisar el enlace y a leer la sesión que dejó el celular
    fun reintentarSesion() {
        celularConectado = null
        revisarEnlace()
        leerSesionPendiente()
    }

    // --- LISTA DE CUENTAS CON RUT (desde Firestore) ---
    fun cargarCuentas() {
        cargandoCuentas = true
        db.collection("usuarios").get()
            .addOnSuccessListener { snap ->
                cuentas = snap.documents
                    .filter { it.getString("metodo_auth") != "Google" }
                    .map { d ->
                        CuentaItem(d.id, enmascarar(d.getString("rut") ?: d.id), false)
                    }
                    .sortedBy { it.etiqueta }
                cargandoCuentas = false
            }
            .addOnFailureListener { e ->
                error = "Error de red: ${e.message}"
                cargandoCuentas = false
            }
    }

    // --- SESIÓN ---
    private fun guardarSesion(id: String, origen: String) {
        prefs.edit().putString("usuario_id", id).putString("origen", origen).apply()
        usuarioId = id
        logueado = true
        conectarMqtt()
        cargarSaludo(id)
    }

    private fun cerrarLocal() {
        mqttClient?.disconnect()
        mqttClient = null
        mqttConectado = false
        peligro = false
        motivo = ""
        ultimaActualizacion = ""
        saludo = ""
        prefs.edit().remove("usuario_id").remove("origen").apply()
        usuarioId = null
        logueado = false
    }

    private fun cargarSaludo(id: String) {
        db.collection("usuarios").document(id).get()
            .addOnSuccessListener { d ->
                val correo = d.getString("correo")
                saludo = when {
                    correo != null -> correo.substringBefore("@")
                    d.getString("metodo_auth") == "Google" -> "usuario de Google"
                    else -> enmascarar(d.getString("rut") ?: id)
                }
            }
    }

    private fun verificarUsuarioGuardado(id: String) {
        db.collection("usuarios").document(id).get()
            .addOnSuccessListener { if (!it.exists()) cerrarLocal() }
    }

    // Lee la sesión que el celular dejó en la Data Layer (aunque la app estuviera cerrada)
    private fun leerSesionPendiente() {
        dataClient.dataItems.addOnSuccessListener { buffer ->
            try {
                for (item in buffer) {
                    if (item.uri.path == "/sesion") {
                        val id = DataMapItem.fromDataItem(item).dataMap.getString("userId", "") ?: ""
                        procesarSesionRecibida(id)
                    }
                }
            } finally {
                buffer.release()
            }
        }.addOnFailureListener {
            Log.w("SESION", "Data Layer no disponible: ${it.message}")
        }
    }

    private fun procesarSesionRecibida(id: String) {
        Log.d("SESION", "Recibido en reloj: '$id'")

        if (id.isBlank()) {
            // El celular cerró sesión: cierra solo si esta sesión vino del celular
            if (logueado && prefs.getString("origen", "") == "celular") cerrarLocal()
            return
        }
        if (logueado && usuarioId == id) return
        verificarEIniciar(id)
    }

    private fun verificarEIniciar(id: String) {
        cargando = true
        db.collection("usuarios").document(id).get()
            .addOnSuccessListener { doc ->
                cargando = false
                if (doc.exists()) {
                    error = null
                    guardarSesion(id, "celular")
                } else {
                    error = "La cuenta del celular no existe."
                }
            }
            .addOnFailureListener { e ->
                cargando = false
                error = "Error de red: ${e.message}"
            }
    }

    fun limpiarMensajes() {
        error = null
    }

    // --- LOGIN CON CUENTA SELECCIONADA (RUT + clave) ---
    fun loginWear(rutIngresado: String, p: String) {
        val rut = normalizarRut(rutIngresado)
        if (rut.isBlank() || p.isBlank()) {
            error = "Ingresa tu clave."
            return
        }
        cargando = true
        error = null

        db.collection("usuarios").document(rut).get()
            .addOnSuccessListener { document ->
                if (document.exists()) {
                    if (document.getString("password") == hashPassword(p)) {
                        guardarSesion(rut, "reloj")
                    } else {
                        error = "Clave incorrecta."
                    }
                } else {
                    error = "Usuario no existe. Créalo en el celular."
                }
                cargando = false
            }
            .addOnFailureListener { e ->
                error = "Error de red: ${e.message}"
                cargando = false
            }
    }

    fun salir() = cerrarLocal()

    // --- MQTT / MQTTS (TLS) CON RECONEXIÓN AUTOMÁTICA ---
    private fun conectarMqtt() {
        if (mqttClient != null) return

        val baseBuilder = MqttClient.builder()
            .useMqttVersion3()
            .identifier("reloj_" + UUID.randomUUID().toString())
            .serverHost(Config.MQTT_SERVER)
            .serverPort(Config.MQTT_PORT)
            .automaticReconnectWithDefaultConfig()
            .addConnectedListener {
                viewModelScope.launch(Dispatchers.Main) {
                    mqttConectado = true
                }
                suscribirseATelemetria()
                Log.d("MQTT_DEBUG", "✅ Reloj MQTTS Conectado/Reconectado (TLS=${Config.MQTT_USE_TLS})")
            }
            .addDisconnectedListener { ctx ->
                viewModelScope.launch(Dispatchers.Main) {
                    mqttConectado = false
                }
                Log.w("MQTT_DEBUG", "⚠️ Reloj MQTTS Desconectado: ${ctx.cause.message}")
            }

        mqttClient = (if (Config.MQTT_USE_TLS) {
            baseBuilder.sslWithDefaultConfig()
        } else {
            baseBuilder
        }).buildAsync()

        mqttClient?.connectWith()
            ?.cleanSession(true)
            ?.keepAlive(30)
            ?.send()
            ?.whenComplete { _, throwable ->
                if (throwable != null) {
                    Log.e("MQTT_DEBUG", "❌ Intento inicial reloj falló (reintento automático activo): ${throwable.message}")
                }
            }
    }

    private fun suscribirseATelemetria() {
        mqttClient?.subscribeWith()?.topicFilter(Config.TOPIC_TELEMETRIA)?.qos(MqttQos.AT_LEAST_ONCE)
            ?.callback { mensaje ->
                try {
                    val json = JSONObject(String(mensaje.payloadAsBytes))
                    val horaCorta = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
                    viewModelScope.launch(Dispatchers.Main) {
                        distancia = json.optInt("distancia", 0)
                        luz = json.optInt("luz", 0)
                        peligro = json.optBoolean("peligro", false)
                        motivo = json.optString("motivo", "")
                        ultimaActualizacion = horaCorta
                    }
                } catch (e: Exception) {
                    Log.e("MQTT_DEBUG", "Mensaje inválido: ${e.message}")
                }
            }?.send()
    }

    fun enviarComandoSilenciar() {
        mqttClient?.publishWith()
            ?.topic(Config.TOPIC_COMANDOS)
            ?.qos(MqttQos.AT_LEAST_ONCE)
            ?.payload("SILENCIAR".toByteArray())
            ?.send()
        peligro = false
    }
}