package com.tabita.baston

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.nfc.NfcAdapter
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

// --- Paleta de alto contraste ---
private val Negro = Color(0xFF000000)
private val Blanco = Color(0xFFFFFFFF)
private val Amarillo = Color(0xFFFFD600)
private val RojoPeligro = Color(0xFF9B0000)
private val RojoClaro = Color(0xFFFF8A80)
private val VerdeSeguro = Color(0xFF1B5E20)
private val GrisTarjeta = Color(0xFF1C1C1C)
private val RojoError = Color(0xFFFF8A80)
private val VerdeExito = Color(0xFF69F0AE)

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()
    private var nfcAdapter: NfcAdapter? = null
    private var nfcPendingIntent: PendingIntent? = null

    private val pedirPermisoNotif = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            pedirPermisoNotif.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        nfcAdapter = NfcAdapter.getDefaultAdapter(this)
        val nfcIntent = Intent(this, javaClass).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        nfcPendingIntent = PendingIntent.getActivity(this, 0, nfcIntent, flags)

        if (NfcBastonHelper.esIntentNfc(intent)) {
            vm.procesarIntentNfc(intent)
            vibrarConfirmacionNfc()
        }

        val tieneNfc = nfcAdapter != null

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Amarillo,
                    onPrimary = Negro,
                    background = Negro,
                    surface = Negro,
                    onSurface = Blanco,
                    error = RojoError
                )
            ) {
                Surface(Modifier.fillMaxSize(), color = Negro) {
                    if (vm.logueado) {
                        DashboardMonitoreo(vm, tieneNfc)
                    } else {
                        PantallaAuth(vm)
                    }

                    // Ficha SOS NFC visible incluso desde pantalla de login si un tercero acerca su teléfono
                    vm.nfcFicha?.let { ficha ->
                        DialogoFichaSosNfc(
                            datos = ficha,
                            onLlamar = { tel ->
                                val dial = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$tel"))
                                startActivity(dial)
                            },
                            onAbrirWeb = { url ->
                                val web = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                startActivity(web)
                            },
                            onDismiss = { vm.nfcFicha = null }
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        try {
            val adapter = nfcAdapter
            val pi = nfcPendingIntent
            if (adapter != null && adapter.isEnabled && pi != null) {
                adapter.enableForegroundDispatch(this, pi, null, null)
            }
        } catch (_: Exception) {
        }
    }

    override fun onPause() {
        super.onPause()
        try {
            nfcAdapter?.disableForegroundDispatch(this)
        } catch (_: Exception) {
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (NfcBastonHelper.esIntentNfc(intent)) {
            vm.procesarIntentNfc(intent)
            vibrarConfirmacionNfc()
        }
    }

    private fun vibrarConfirmacionNfc() {
        try {
            val vibrador = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            vibrador?.vibrate(VibrationEffect.createOneShot(120, VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (_: Exception) {
        }
    }
}

@Composable
private fun coloresCampo() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = Blanco,
    unfocusedTextColor = Blanco,
    focusedBorderColor = Amarillo,
    unfocusedBorderColor = Blanco,
    focusedLabelColor = Amarillo,
    unfocusedLabelColor = Blanco,
    cursorColor = Amarillo
)

@Composable
fun PantallaAuth(vm: AppViewModel) {
    var rut by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmar by remember { mutableStateOf("") }
    var mostrarClave by remember { mutableStateOf(false) }
    var modo by remember { mutableStateOf("login") } // "login" o "registro"

    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val esLogin = modo == "login"

    // Limpia los campos cuando el registro es exitoso
    LaunchedEffect(vm.info) {
        if (vm.info?.contains("registrado") == true) {
            rut = ""
            password = ""
            confirmar = ""
            modo = "login"
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            "Bastón IoT",
            fontSize = 38.sp,
            fontWeight = FontWeight.ExtraBold,
            color = Amarillo,
            modifier = Modifier.semantics { heading() }
        )
        Spacer(Modifier.height(4.dp))
        Text(
            if (esLogin) "Iniciar sesión" else "Crear cuenta",
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
            color = Blanco
        )
        Spacer(Modifier.height(28.dp))

        OutlinedTextField(
            value = rut,
            onValueChange = { rut = it },
            label = { Text("RUT (ej: 12345678-9)", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            textStyle = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold),
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            colors = coloresCampo(),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(12.dp))

        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("Contraseña", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            textStyle = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold),
            singleLine = true,
            visualTransformation = if (mostrarClave) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                imeAction = if (esLogin) ImeAction.Done else ImeAction.Next
            ),
            colors = coloresCampo(),
            modifier = Modifier.fillMaxWidth()
        )

        if (!esLogin) {
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = confirmar,
                onValueChange = { confirmar = it },
                label = { Text("Repetir contraseña", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
                textStyle = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold),
                singleLine = true,
                visualTransformation = if (mostrarClave) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done
                ),
                colors = coloresCampo(),
                modifier = Modifier.fillMaxWidth()
            )
        }

        TextButton(
            onClick = { mostrarClave = !mostrarClave },
            modifier = Modifier.align(Alignment.End)
        ) {
            Text(
                if (mostrarClave) "Ocultar contraseña" else "Mostrar contraseña",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = Amarillo
            )
        }

        // Mensajes de error o éxito
        vm.error?.let {
            Spacer(Modifier.height(4.dp))
            Card(
                colors = CardDefaults.cardColors(containerColor = GrisTarjeta),
                border = BorderStroke(2.dp, RojoError),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { liveRegion = LiveRegionMode.Assertive }
            ) {
                Text(
                    "⚠ $it",
                    color = RojoError,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }
        vm.info?.let {
            Spacer(Modifier.height(4.dp))
            Card(
                colors = CardDefaults.cardColors(containerColor = GrisTarjeta),
                border = BorderStroke(2.dp, VerdeExito),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { liveRegion = LiveRegionMode.Polite }
            ) {
                Text(
                    "✔ $it",
                    color = VerdeExito,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        if (vm.cargando) {
            CircularProgressIndicator(
                color = Amarillo,
                strokeWidth = 5.dp,
                modifier = Modifier.size(48.dp)
            )
            Spacer(Modifier.height(16.dp))
        } else {
            Button(
                onClick = {
                    vm.limpiarMensajes()
                    if (esLogin) {
                        vm.login(rut.trim(), password)
                    } else if (password != confirmar) {
                        vm.error = "Las contraseñas no coinciden."
                    } else {
                        vm.registrar(rut.trim(), password)
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = Amarillo, contentColor = Negro),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().height(64.dp)
            ) {
                Text(
                    if (esLogin) "INICIAR SESIÓN" else "CREAR CUENTA",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        OutlinedButton(
            onClick = {
                vm.limpiarMensajes()
                scope.launch {
                    try {
                        val mgr = GoogleAuthManager(ctx)
                        val idToken = mgr.obtenerIdToken()
                        vm.loginGoogle(idToken)
                    } catch (e: Exception) {
                        vm.error = e.message ?: "Error al iniciar con Google"
                    }
                }
            },
            border = BorderStroke(2.dp, Blanco),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = Blanco),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().height(64.dp)
        ) {
            Text("INICIAR CON GOOGLE", fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }

        Spacer(Modifier.height(8.dp))

        TextButton(
            onClick = {
                modo = if (esLogin) "registro" else "login"
                confirmar = ""
                vm.limpiarMensajes()
            },
            modifier = Modifier.heightIn(min = 56.dp)
        ) {
            Text(
                if (esLogin) "¿No tienes cuenta? Regístrate" else "Ya tengo cuenta",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = Amarillo,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
fun DashboardMonitoreo(vm: AppViewModel, tieneNfc: Boolean) {
    var mostrarDialogoNfc by remember { mutableStateOf(false) }
    val scrollState = rememberScrollState()

    LaunchedEffect(vm.peligro) {
        if (vm.peligro) {
            scrollState.scrollTo(0)
        }
    }

    val colorFondoAlerta = if (vm.peligro) RojoPeligro else VerdeSeguro
    val textoAlerta = if (vm.peligro) "⚠ ¡PELIGRO DETECTADO!" else "✔ SISTEMA SEGURO"

    // Qué causó la alerta (el bastón envía "Distancia", "Luz" o "Ambos")
    val esAmbos = vm.motivo.contains("ambos", ignoreCase = true)
    val porLuz = vm.peligro && (esAmbos || vm.motivo.contains("luz", ignoreCase = true))
    val porDistancia = vm.peligro && (esAmbos || vm.motivo.contains("distancia", ignoreCase = true))
    val textoMotivo = when {
        esAmbos -> "Distancia y poca luz"
        porLuz -> "Poca luz"
        porDistancia -> "Distancia"
        else -> vm.motivo
    }

    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 16.dp)
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(scrollState),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = if (vm.mqttConectado) {
                    if (Config.MQTT_USE_TLS) "🟢 Conectado al Bastón (TLS)" else "🟢 Conectado al Bastón"
                } else {
                    "🔴 Modo Offline (Reconectando…)"
                },
                color = Blanco,
                fontSize = 20.sp,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center
            )

            if (vm.ultimaActualizacion.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Última lectura: ${vm.ultimaActualizacion}",
                    color = Amarillo,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
            }

            if (vm.saludo.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "¡Hola, ${vm.saludo}!",
                    color = Blanco,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center
                )
            }

            Spacer(Modifier.height(12.dp))
            Text(
                "Panel de Monitoreo",
                fontSize = 30.sp,
                fontWeight = FontWeight.ExtraBold,
                color = Amarillo,
                modifier = Modifier.semantics { heading() }
            )
            Spacer(Modifier.height(16.dp))

            // Tarjeta de alerta (TalkBack la anuncia automáticamente al cambiar)
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { liveRegion = LiveRegionMode.Assertive },
                colors = CardDefaults.cardColors(containerColor = colorFondoAlerta),
                border = BorderStroke(3.dp, Blanco),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 110.dp)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        textoAlerta,
                        color = Blanco,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.ExtraBold,
                        textAlign = TextAlign.Center
                    )
                    if (vm.peligro && textoMotivo.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Motivo: $textoMotivo",
                            color = Blanco,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                    }
                    if (vm.peligro) {
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = { vm.enviarComandoSilenciar() },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Amarillo,
                                contentColor = Negro
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(64.dp)
                        ) {
                            Text(
                                "🔇 SILENCIAR ALARMA",
                                fontSize = 21.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            // ---------- DISTANCIA (roja si la causa es la distancia) ----------
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics(mergeDescendants = true) {
                        contentDescription = "Distancia ${vm.distancia} centímetros" +
                                if (porDistancia) ", alerta por distancia" else ""
                    },
                colors = CardDefaults.cardColors(
                    containerColor = if (porDistancia) RojoClaro else Amarillo
                ),
                border = BorderStroke(4.dp, Blanco),
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 16.dp, horizontal = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        (if (porDistancia) "⚠ " else "") + "DISTANCIA",
                        fontSize = 24.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Negro
                    )
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            "${vm.distancia}",
                            fontSize = 80.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = Negro
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "cm",
                            fontSize = 32.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = Negro,
                            modifier = Modifier.padding(bottom = 14.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // ---------- LUMINOSIDAD (roja si la causa es la luz) ----------
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics(mergeDescendants = true) {
                        contentDescription = "Luminosidad ${vm.luz}" +
                                if (porLuz) ", alerta por poca luz" else ""
                    },
                colors = CardDefaults.cardColors(
                    containerColor = if (porLuz) RojoClaro else Blanco
                ),
                border = BorderStroke(3.dp, if (porLuz) Blanco else Amarillo),
                shape = RoundedCornerShape(16.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        (if (porLuz) "⚠ " else "") + "LUMINOSIDAD",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Negro
                    )
                    Text(
                        "${vm.luz}",
                        fontSize = 44.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Negro
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            // ---------- BANNER DE CONFIRMACIÓN / ERROR NFC ----------
            vm.nfcMensaje?.let { msg ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = GrisTarjeta),
                    border = BorderStroke(2.dp, VerdeExito),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { liveRegion = LiveRegionMode.Assertive }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "✔ $msg",
                            color = VerdeExito,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { vm.nfcMensaje = null }) {
                            Text("OK", color = Amarillo, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }

            vm.nfcError?.let { err ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = GrisTarjeta),
                    border = BorderStroke(2.dp, RojoError),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { liveRegion = LiveRegionMode.Assertive }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "⚠ $err",
                            color = RojoError,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { vm.nfcError = null }) {
                            Text("OK", color = Amarillo, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }

            // ---------- BOTÓN CONFIGURAR STICKER NFC NTAG213 ----------
            OutlinedButton(
                onClick = { mostrarDialogoNfc = true },
                border = BorderStroke(2.dp, Amarillo),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Amarillo),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(58.dp)
            ) {
                Text(
                    "📡 STICKER NFC DEL BASTÓN",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }

            Spacer(Modifier.height(12.dp))
        }

        if (mostrarDialogoNfc) {
            DialogoConfigurarNfc(
                vm = vm,
                tieneNfc = tieneNfc,
                onDismiss = {
                    vm.cancelarGrabacionNfc()
                    mostrarDialogoNfc = false
                }
            )
        }

        // ---------- BOTONES FIJOS ABAJO ----------
        Button(
            onClick = { vm.enviarComandoSilenciar() },
            enabled = vm.peligro,
            colors = ButtonDefaults.buttonColors(
                containerColor = Amarillo,
                contentColor = Negro,
                disabledContainerColor = Color(0xFF333333),
                disabledContentColor = Color(0xFFBDBDBD)
            ),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().height(84.dp)
        ) {
            Text("SILENCIAR ALARMA", fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
        }

        Spacer(Modifier.height(10.dp))

        OutlinedButton(
            onClick = { vm.salir() },
            border = BorderStroke(2.dp, Blanco),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = Blanco),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().height(60.dp)
        ) {
            Text("CERRAR SESIÓN", fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun DialogoConfigurarNfc(
    vm: AppViewModel,
    tieneNfc: Boolean,
    onDismiss: () -> Unit
) {
    var nombre by remember { mutableStateOf(vm.nfcNombreBorrador) }
    var telefono by remember { mutableStateOf(vm.nfcTelefonoBorrador) }

    LaunchedEffect(vm.nfcMensaje) {
        if (vm.nfcMensaje?.contains("grabado") == true) {
            onDismiss()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = GrisTarjeta,
        titleContentColor = Amarillo,
        textContentColor = Blanco,
        title = {
            Text(
                "📡 Sticker NFC (NTAG213)",
                fontSize = 22.sp,
                fontWeight = FontWeight.ExtraBold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Acerca tu celular al sticker del mango para silenciar una alarma al instante o mostrar tu ficha de emergencia SOS.",
                    fontSize = 15.sp,
                    color = Blanco
                )

                if (!tieneNfc) {
                    Text(
                        "⚠ Este dispositivo no tiene chip NFC.",
                        color = RojoError,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                } else if (vm.esperandoGrabarNfc) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Negro),
                        border = BorderStroke(2.dp, Amarillo),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { liveRegion = LiveRegionMode.Assertive }
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            CircularProgressIndicator(color = Amarillo, strokeWidth = 4.dp)
                            Spacer(Modifier.height(12.dp))
                            Text(
                                "Acerca tu sticker NTAG213 a la parte trasera del celular y sostenlo 1 segundo…",
                                color = Amarillo,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.ExtraBold,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = nombre,
                        onValueChange = { if (it.length <= 22) nombre = it },
                        label = { Text("Nombre usuario (máx. 22)") },
                        singleLine = true,
                        colors = coloresCampo(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = telefono,
                        onValueChange = { if (it.length <= 18) telefono = it },
                        label = { Text("Teléfono emergencia (ej: +56912345678)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        colors = coloresCampo(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            if (tieneNfc && !vm.esperandoGrabarNfc) {
                Button(
                    onClick = { vm.iniciarGrabacionNfc(nombre, telefono) },
                    colors = ButtonDefaults.buttonColors(containerColor = Amarillo, contentColor = Negro)
                ) {
                    Text("GRABAR STICKER", fontWeight = FontWeight.ExtraBold)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    if (vm.esperandoGrabarNfc) "CANCELAR" else "CERRAR",
                    color = Blanco,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    )
}

@Composable
fun DialogoFichaSosNfc(
    datos: DatosBastonNfc,
    onLlamar: (String) -> Unit,
    onAbrirWeb: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = GrisTarjeta,
        titleContentColor = Amarillo,
        textContentColor = Blanco,
        title = {
            Text(
                "🆔 Ficha NFC del Bastón",
                fontSize = 22.sp,
                fontWeight = FontWeight.ExtraBold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (datos.esTagConfigurado) {
                    Text(
                        "Usuario: ${datos.nombre.ifBlank { "Bastón Inteligente IoT" }}",
                        fontSize = 19.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Blanco
                    )
                    if (datos.telefono.isNotBlank()) {
                        Text(
                            "Contacto SOS: ${datos.telefono}",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = VerdeExito
                        )
                    }
                    OutlinedButton(
                        onClick = { onAbrirWeb(datos.urlWeb) },
                        border = BorderStroke(2.dp, Amarillo),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Amarillo),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("🌐 ABRIR FICHA MÉDICA WEB", fontWeight = FontWeight.ExtraBold)
                    }
                } else {
                    Text(
                        "Sticker NFC nuevo detectado. Usa el botón 'STICKER NFC DEL BASTÓN' para grabarle la URL web y tus datos de emergencia.",
                        fontSize = 16.sp,
                        color = Blanco
                    )
                }
                Text(
                    "UID Tag: ${datos.uid}",
                    fontSize = 14.sp,
                    color = Color(0xFFBDBDBD)
                )
            }
        },
        confirmButton = {
            if (datos.telefono.isNotBlank()) {
                Button(
                    onClick = { onLlamar(datos.telefono) },
                    colors = ButtonDefaults.buttonColors(containerColor = Amarillo, contentColor = Negro)
                ) {
                    Text("📞 LLAMAR SOS", fontWeight = FontWeight.ExtraBold)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("CERRAR", color = Blanco, fontWeight = FontWeight.Bold)
            }
        }
    )
}