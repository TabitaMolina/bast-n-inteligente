package com.tabita.baston

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import aws.sdk.kotlin.runtime.auth.credentials.StaticCredentialsProvider
import aws.sdk.kotlin.services.dynamodb.DynamoDbClient
import aws.sdk.kotlin.services.dynamodb.model.AttributeValue
import aws.sdk.kotlin.services.dynamodb.model.PutItemRequest
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.ktx.firestore
import com.google.firebase.ktx.Firebase
import com.hivemq.client.mqtt.MqttClient
import com.hivemq.client.mqtt.datatypes.MqttQos
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class AppViewModel(app: Application) : AndroidViewModel(app) {

    // --- PREFERENCIAS ENCRIPTADAS ---
    private val prefs: SharedPreferences = try {
        val masterKey = MasterKey.Builder(app)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            app, "sesion_app_segura", masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    } catch (e: Exception) {
        app.getSharedPreferences("sesion_app_fallback", Context.MODE_PRIVATE)
    }

    private var usuarioId: String? = prefs.getString("usuario_id", null)

    // --- ESTADOS DE LA UI ---
    var logueado by mutableStateOf(usuarioId != null)
    var cargando by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var info by mutableStateOf<String?>(null)
    var saludo by mutableStateOf("")

    // --- ESTADOS IOT ---
    var distancia by mutableStateOf(0)
    var luz by mutableStateOf(0)
    var peligro by mutableStateOf(false)
    var motivo by mutableStateOf("")
    var mqttConectado by mutableStateOf(false)
    var ultimaActualizacion by mutableStateOf("")

    // --- ESTADOS NFC (NTAG213 EN MANGO 3D) ---
    var nfcMensaje by mutableStateOf<String?>(null)
    var nfcError by mutableStateOf<String?>(null)
    var nfcFicha by mutableStateOf<DatosBastonNfc?>(null)
    var esperandoGrabarNfc by mutableStateOf(false)
    var nfcNombreBorrador by mutableStateOf(prefs.getString("nfc_nombre", "Tabita Molina") ?: "Tabita Molina")
    var nfcTelefonoBorrador by mutableStateOf(prefs.getString("nfc_telefono", "") ?: "")

    // Control de frecuencia de persistencia en la nube (Report-by-Exception)
    private var ultimoGuardadoNubeMs: Long = 0L
    private var ultimoEstadoPeligro: Boolean? = null
    private var ultimoMotivoGuardado: String = ""

    // --- CONEXIONES ---
    private var mqttClient: com.hivemq.client.mqtt.mqtt3.Mqtt3AsyncClient? = null
    private val db = Firebase.firestore
    private val dataClient = Wearable.getDataClient(app)
    private val messageClient = Wearable.getMessageClient(app)
    private val nodeClient = Wearable.getNodeClient(app)

    // Si el reloj pide la sesión actual ("/pedir_sesion"), el celular responde de inmediato
    private val listenerMensajesReloj = MessageClient.OnMessageReceivedListener { evento ->
        if (evento.path == "/pedir_sesion") {
            val idActual = usuarioId.orEmpty()
            android.util.Log.d("SESION", "⌚ Reloj pidió sesión; respondiendo '$idActual'")
            enviarSesionAlReloj(idActual)
        }
    }

    // --- CLIENTE DE DYNAMODB ---
    //
    private val dynamoDbClient by lazy {
        DynamoDbClient {
            region = "us-east-1"
            credentialsProvider = StaticCredentialsProvider {
                accessKeyId = "INGRESE_CREDENCIA"
                secretAccessKey = "secretAccessKey"
                sessionToken = "sessionToken"
            }
        }
    }

    init {
        AlertNotificationHelper.crearCanal(app)
        AlertNotificationHelper.alSilenciar = { enviarComandoSilenciar() }
        messageClient.addListener(listenerMensajesReloj)
        // Sesión recordada: entra directo y verifica en segundo plano
        usuarioId?.let { id ->
            conectarMqtt()
            enviarSesionAlReloj(id)
            verificarUsuarioGuardado(id)
            cargarSaludo(id)
        }
    }

    private fun hashPassword(password: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(password.toByteArray())
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun datosGoogle(idToken: String): Pair<String, String?> = try {
        val payload = idToken.split(".")[1]
        val json = JSONObject(String(Base64.decode(payload, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)))
        Pair("Google_" + json.getString("sub"), json.optString("email").ifBlank { null })
    } catch (e: Exception) {
        Pair("Google_" + idToken.hashCode(), null)
    }

    // --- REGISTRO ---
    fun registrar(rut: String, p: String) = viewModelScope.launch {
        if (rut.length < 7 || p.length < 8) {
            error = "RUT (min 7) o contraseña (min 8) inválidos."
            return@launch
        }
        cargando = true
        error = null
        db.collection("usuarios").document(rut).get()
            .addOnSuccessListener { document ->
                if (document.exists()) {
                    error = "Este RUT ya está registrado."
                    cargando = false
                } else {
                    val fecha = System.currentTimeMillis()
                    val fechaLegible = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())

                    val nuevoUsuario = hashMapOf(
                        "rut" to rut,
                        "password" to hashPassword(p),
                        "metodo_auth" to "RUT",
                        "fecha_registro" to fecha
                    )

                    db.collection("usuarios").document(rut).set(nuevoUsuario)
                        .addOnSuccessListener {
                            info = "Usuario registrado en la nube."
                            viewModelScope.launch {
                                guardarUsuarioEnDynamoDB(rut, "RUT", fechaLegible)
                            }
                            cargando = false
                        }
                }
            }
            .addOnFailureListener { e -> error = "Error: ${e.message}"; cargando = false }
    }

    // --- LOGIN TRADICIONAL ---
    fun login(rut: String, p: String) = viewModelScope.launch {
        if (rut.isBlank() || p.isBlank()) { error = "Ingresa credenciales."; return@launch }
        cargando = true
        error = null
        db.collection("usuarios").document(rut).get()
            .addOnSuccessListener { document ->
                if (document.exists()) {
                    if (document.getString("password") == hashPassword(p)) {
                        iniciarSesion(rut)
                    } else { error = "Contraseña incorrecta." }
                } else { error = "Usuario no existe." }
                cargando = false
            }
            .addOnFailureListener { e -> error = "Error de red: ${e.message}"; cargando = false }
    }

    // --- LOGIN CON GOOGLE ---
    fun loginGoogle(idToken: String) {
        cargando = true
        error = null
        val (googleId, correo) = datosGoogle(idToken)
        val fecha = System.currentTimeMillis()
        val fechaLegible = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())

        val datos = hashMapOf<String, Any>(
            "id_usuario" to googleId,
            "metodo_auth" to "Google",
            "ultimo_acceso" to fecha
        )
        correo?.let { datos["correo"] = it }

        db.collection("usuarios").document(googleId).set(datos, SetOptions.merge())
            .addOnSuccessListener {
                iniciarSesion(googleId)
                viewModelScope.launch {
                    guardarUsuarioEnDynamoDB(googleId, "Google", fechaLegible)
                }
                cargando = false
            }
            .addOnFailureListener { e -> error = "Error Google: ${e.message}"; cargando = false }
    }

    private fun iniciarSesion(id: String) {
        prefs.edit().putString("usuario_id", id).apply()
        usuarioId = id
        logueado = true
        conectarMqtt()
        enviarSesionAlReloj(id)
        cargarSaludo(id)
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

    private fun enmascarar(rut: String): String =
        if (rut.length <= 5) rut else rut.take(2) + "•".repeat(rut.length - 5) + rut.takeLast(3)

    fun salir() {
        mqttClient?.disconnect()
        mqttClient = null
        mqttConectado = false
        peligro = false
        motivo = ""
        ultimaActualizacion = ""
        ultimoGuardadoNubeMs = 0L
        ultimoEstadoPeligro = null
        ultimoMotivoGuardado = ""
        saludo = ""
        AlertNotificationHelper.cancelarAlerta(getApplication())
        prefs.edit().remove("usuario_id").remove("origen").apply()
        usuarioId = null
        logueado = false
        enviarSesionAlReloj("")
        // Limpia el estado de Google Credential Manager para permitir elegir otro correo al volver a entrar
        viewModelScope.launch {
            try {
                CredentialManager.create(getApplication())
                    .clearCredentialState(ClearCredentialStateRequest())
            } catch (_: Exception) { }
        }
    }

    override fun onCleared() {
        AlertNotificationHelper.alSilenciar = null
        messageClient.removeListener(listenerMensajesReloj)
        mqttClient?.disconnect()
        mqttClient = null
        super.onCleared()
    }

    fun limpiarMensajes() { error = null; info = null }

    private fun enviarSesionAlReloj(id: String) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                // 1) Data Layer con timestamp único (evita que Play Services ignore valores repetidos)
                val putDataReq = PutDataMapRequest.create("/sesion").apply {
                    dataMap.putString("userId", id)
                    dataMap.putLong("ts", System.currentTimeMillis())
                }.asPutDataRequest().setUrgent()
                dataClient.putDataItem(putDataReq)
                    .addOnSuccessListener { android.util.Log.d("SESION", "📤 DataItem /sesion enviado: '$id'") }
                    .addOnFailureListener { e -> android.util.Log.e("SESION", "❌ Error DataItem /sesion: ${e.message}") }

                // 2) MessageClient directo (entrega instantánea al reloj conectado)
                nodeClient.connectedNodes.addOnSuccessListener { nodos ->
                    android.util.Log.d("SESION", "⌚ Nodos Wear conectados: ${nodos.size}")
                    for (nodo in nodos) {
                        messageClient.sendMessage(nodo.id, "/sesion", id.toByteArray(Charsets.UTF_8))
                            .addOnSuccessListener {
                                android.util.Log.d("SESION", "⚡ Mensaje /sesion enviado a ${nodo.displayName}")
                            }
                            .addOnFailureListener { e ->
                                android.util.Log.e("SESION", "❌ Error mensaje a ${nodo.displayName}: ${e.message}")
                            }
                    }
                }
            } catch (e: Exception) {
                android.util.Log.e("SESION", "❌ Excepción enviando sesión al reloj: ${e.message}")
            }
        }
    }

    private fun verificarUsuarioGuardado(id: String) {
        db.collection("usuarios").document(id).get()
            .addOnSuccessListener { if (!it.exists()) salir() }
    }

    // --- MQTT / MQTTS (TLS) CON RECONEXIÓN AUTOMÁTICA ---
    private fun conectarMqtt() {
        if (mqttClient != null) return

        val baseBuilder = MqttClient.builder()
            .useMqttVersion3()
            .identifier("app_" + UUID.randomUUID().toString())
            .serverHost(Config.MQTT_SERVER)
            .serverPort(Config.MQTT_PORT)
            .automaticReconnectWithDefaultConfig()
            .addConnectedListener {
                viewModelScope.launch(Dispatchers.Main) {
                    mqttConectado = true
                }
                suscribirseATelemetria()
                android.util.Log.d("MQTT_DEBUG", "✅ MQTTS Conectado/Reconectado (TLS=${Config.MQTT_USE_TLS})")
            }
            .addDisconnectedListener { ctx ->
                viewModelScope.launch(Dispatchers.Main) {
                    mqttConectado = false
                }
                android.util.Log.w("MQTT_DEBUG", "⚠️ MQTTS Desconectado: ${ctx.cause.message}")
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
                    android.util.Log.e("MQTT_DEBUG", "❌ Intento inicial MQTT falló (reintento automático activo): ${throwable.message}")
                }
            }
    }

    @Synchronized
    private fun debeGuardarEnNube(nuevoPeligro: Boolean, nuevoMotivo: String, ahoraMs: Long): Boolean {
        val cambioEstado = (ultimoEstadoPeligro == null) ||
            (nuevoPeligro != ultimoEstadoPeligro) ||
            (nuevoMotivo != ultimoMotivoGuardado)
        val intervaloCumplido = (ahoraMs - ultimoGuardadoNubeMs) >= Config.CLOUD_SAVE_INTERVAL_MS

        return if (cambioEstado || intervaloCumplido) {
            ultimoEstadoPeligro = nuevoPeligro
            ultimoMotivoGuardado = nuevoMotivo
            ultimoGuardadoNubeMs = ahoraMs
            true
        } else {
            false
        }
    }

    private fun suscribirseATelemetria() {
        mqttClient?.subscribeWith()?.topicFilter(Config.TOPIC_TELEMETRIA)?.qos(MqttQos.AT_LEAST_ONCE)
            ?.callback { mensaje ->
                try {
                    val json = JSONObject(String(mensaje.payloadAsBytes))
                    val nuevaDistancia = json.optInt("distancia", 0)
                    val nuevaLuz = json.optInt("luz", 0)
                    val nuevoPeligro = json.optBoolean("peligro", false)
                    val nuevoMotivo = json.optString("motivo", "")
                    val ahoraMs = System.currentTimeMillis()
                    val horaCorta = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(ahoraMs))

                    viewModelScope.launch(Dispatchers.Main) {
                        val previoPeligro = peligro
                        distancia = nuevaDistancia
                        luz = nuevaLuz
                        peligro = nuevoPeligro
                        motivo = nuevoMotivo
                        ultimaActualizacion = horaCorta

                        if (nuevoPeligro) {
                            if (!previoPeligro) {
                                AlertNotificationHelper.mostrarAlerta(getApplication(), nuevoMotivo, nuevaDistancia)
                            }
                        } else if (previoPeligro) {
                            AlertNotificationHelper.cancelarAlerta(getApplication())
                        }
                    }

                    // Control de frecuencia: guarda de inmediato ante cambio de alerta o cada 15 s
                    if (debeGuardarEnNube(nuevoPeligro, nuevoMotivo, ahoraMs)) {
                        val fechaLegible = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(ahoraMs))

                        val datosFirestore = hashMapOf(
                            "distancia" to nuevaDistancia,
                            "luz" to nuevaLuz,
                            "peligro" to nuevoPeligro,
                            "motivo" to nuevoMotivo,
                            "timestamp" to com.google.firebase.Timestamp.now()
                        )
                        db.collection("telemetria_app").add(datosFirestore)

                        viewModelScope.launch {
                            guardarTelemetriaEnDynamoDB(
                                nuevaDistancia,
                                nuevaLuz,
                                nuevoPeligro,
                                nuevoMotivo,
                                fechaLegible
                            )
                        }
                    }
                } catch (e: Exception) {
                    android.util.Log.e("MQTT_DEBUG", "❌ Payload JSON inválido: ${e.message}")
                }
            }?.send()
    }

    // --- FUNCIONES DE DYNAMODB ---
    private suspend fun guardarUsuarioEnDynamoDB(id: String, metodo: String, fecha: String) {
        withContext(Dispatchers.IO) {
            try {
                val item = mapOf(
                    "id" to AttributeValue.S(id),
                    "metodo_auth" to AttributeValue.S(metodo),
                    "fecha_registro" to AttributeValue.S(fecha)
                )
                val request = PutItemRequest {
                    tableName = "UsuariosBaston"
                    this.item = item
                }
                dynamoDbClient.putItem(request)
                android.util.Log.d("MQTT_DEBUG", "✅ Usuario guardado en DynamoDB")
            } catch (e: Exception) {
                android.util.Log.e("MQTT_DEBUG", "❌ Error DynamoDB Usuario: ${e.message}")
            }
        }
    }

    private suspend fun guardarTelemetriaEnDynamoDB(distancia: Int, luz: Int, peligro: Boolean, motivo: String, fecha: String) {
        withContext(Dispatchers.IO) {
            try {
                val idUnico = "reg_" + System.currentTimeMillis()
                val item = mapOf(
                    "id" to AttributeValue.S(idUnico),
                    "fecha_hora" to AttributeValue.S(fecha),
                    "distancia" to AttributeValue.N(distancia.toString()),
                    "luz" to AttributeValue.N(luz.toString()),
                    "peligro" to AttributeValue.Bool(peligro),
                    "motivo" to AttributeValue.S(motivo)
                )
                val request = PutItemRequest {
                    tableName = "TelemetriaBaston"
                    this.item = item
                }
                dynamoDbClient.putItem(request)
                android.util.Log.d("MQTT_DEBUG", "✅ DynamoDB Telemetría OK")
            } catch (e: Exception) {
                android.util.Log.e("MQTT_DEBUG", "❌ Error DynamoDB Telemetría: ${e.message}")
            }
        }
    }

    fun enviarComandoSilenciar() {
        mqttClient?.publishWith()
            ?.topic(Config.TOPIC_COMANDOS)
            ?.qos(MqttQos.AT_LEAST_ONCE)
            ?.payload("SILENCIAR".toByteArray())
            ?.send()
        viewModelScope.launch(Dispatchers.Main) {
            peligro = false
            AlertNotificationHelper.cancelarAlerta(getApplication())
        }
    }

    // --- GESTIÓN NFC (STICKER NTAG213 EN EL MANGO DEL BASTÓN) ---
    fun iniciarGrabacionNfc(nombre: String, telefono: String) {
        nfcNombreBorrador = nombre.trim()
        nfcTelefonoBorrador = telefono.trim()
        prefs.edit()
            .putString("nfc_nombre", nfcNombreBorrador)
            .putString("nfc_telefono", nfcTelefonoBorrador)
            .apply()
        nfcError = null
        nfcMensaje = null
        esperandoGrabarNfc = true
    }

    fun cancelarGrabacionNfc() {
        esperandoGrabarNfc = false
    }

    fun limpiarEstadoNfc() {
        nfcMensaje = null
        nfcError = null
        nfcFicha = null
    }

    fun procesarIntentNfc(intent: Intent) {
        val tag = NfcBastonHelper.extraerTag(intent) ?: return

        if (esperandoGrabarNfc) {
            val nombre = nfcNombreBorrador
            val telefono = nfcTelefonoBorrador
            viewModelScope.launch(Dispatchers.IO) {
                val res = NfcBastonHelper.escribirEnStickerNtag213(tag, nombre, telefono)
                withContext(Dispatchers.Main) {
                    esperandoGrabarNfc = false
                    res.onSuccess { bytes ->
                        nfcError = null
                        nfcMensaje = "Sticker NTAG213 grabado ($bytes B). ¡Listo para usar en tu bastón!"
                    }.onFailure { err ->
                        nfcMensaje = null
                        nfcError = err.message ?: "Error al grabar sticker NFC."
                    }
                }
            }
            return
        }

        val datos = NfcBastonHelper.leerDatosDesdeIntent(intent) ?: return
        nfcError = null

        if (logueado && peligro) {
            // Tap-to-Silence accesible: silencia el bastón sin tener que buscar botones en pantalla
            enviarComandoSilenciar()
            nfcMensaje = "NFC detectado: Alarma silenciada por toque."
            nfcFicha = null
        } else {
            // En reposo (o para terceros): muestra Ficha de Identificación y Emergencia SOS
            nfcFicha = datos
            nfcMensaje = if (datos.esTagConfigurado) {
                "Bastón NFC identificado (${datos.nombre.ifBlank { datos.uid }})"
            } else {
                "Sticker NFC detectado (${datos.uid}). Puedes grabarle tus datos SOS."
            }
        }
    }
}