package com.tabita.baston.wear

import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

// --- Paleta de alto contraste ---
private val Negro = Color(0xFF000000)
private val Blanco = Color(0xFFFFFFFF)
private val Amarillo = Color(0xFFFFD600)
private val RojoPeligro = Color(0xFF9B0000)
private val VerdeSeguro = Color(0xFF1B5E20)
private val GrisTarjeta = Color(0xFF1C1C1C)
private val RojoError = Color(0xFFFF8A80)
private val VerdeExito = Color(0xFF69F0AE)

class WearMainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
                    if (vm.logueado) DashboardWear(vm) else LoginWear(vm)
                }
            }
        }
    }
}

// --- Vibración del reloj ---
private fun vibrarAlerta(context: Context) {
    val vibrator: Vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
    }
    if (!vibrator.hasVibrator()) return
    val patron = longArrayOf(0, 600, 200, 600, 200, 900)
    vibrator.vibrate(VibrationEffect.createWaveform(patron, -1))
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
fun LoginWear(vm: AppViewModel) {
    var seleccionada by remember { mutableStateOf<CuentaItem?>(null) }
    var pass by remember { mutableStateOf("") }

    // Carga la lista de cuentas con RUT al abrir
    LaunchedEffect(Unit) { vm.cargarCuentas() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Negro)
            .padding(horizontal = 20.dp, vertical = 28.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Bastón IoT  v4",
            fontSize = 22.sp,
            color = Amarillo,
            fontWeight = FontWeight.ExtraBold
        )
        Spacer(Modifier.height(6.dp))

        val sel = seleccionada

        if (sel == null) {
            // ---------- PANTALLA 1: ESTADO + LISTA DE CUENTAS CON RUT ----------

            val (textoEnlace, colorEnlace) = when (vm.celularConectado) {
                true -> "📱 Celular enlazado ✔" to VerdeExito
                false -> "📱 Celular no enlazado ✖" to RojoError
                null -> "📱 Buscando celular…" to Blanco
            }
            Text(
                text = textoEnlace,
                color = colorEnlace,
                fontSize = 14.sp,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Si usas Google, inicia sesión en el celular y entrará solo.",
                color = Blanco,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(6.dp))
            OutlinedButton(
                onClick = { vm.reintentarSesion() },
                modifier = Modifier.fillMaxWidth().height(44.dp),
                border = BorderStroke(2.dp, Amarillo),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Amarillo)
            ) {
                Text("REINTENTAR", fontSize = 14.sp, fontWeight = FontWeight.ExtraBold)
            }

            Spacer(Modifier.height(12.dp))
            Text(
                text = "Cuentas con RUT",
                color = Blanco,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(8.dp))

            when {
                vm.cargandoCuentas || vm.cargando -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(36.dp),
                        color = Amarillo,
                        strokeWidth = 4.dp
                    )
                }
                vm.cuentas.isEmpty() -> {
                    Text(
                        text = "No hay cuentas con RUT.",
                        color = Blanco,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                }
                else -> {
                    vm.cuentas.forEach { cuenta ->
                        Button(
                            onClick = {
                                vm.limpiarMensajes()
                                pass = ""
                                seleccionada = cuenta
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = GrisTarjeta,
                                contentColor = Blanco
                            ),
                            border = BorderStroke(2.dp, Blanco),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                        ) {
                            Text(
                                text = "👤  " + cuenta.etiqueta,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
            }

            vm.error?.let {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = it,
                    color = RojoError,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
            }
        } else {
            // ---------- PANTALLA 2: CLAVE DE LA CUENTA ELEGIDA ----------
            Text(
                text = sel.etiqueta,
                color = Blanco,
                fontSize = 20.sp,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(10.dp))

            OutlinedTextField(
                value = pass,
                onValueChange = { pass = it },
                label = { Text("Clave", fontSize = 14.sp, fontWeight = FontWeight.Bold) },
                textStyle = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold),
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done
                ),
                colors = coloresCampo(),
                modifier = Modifier.fillMaxWidth()
            )

            vm.error?.let {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = it,
                    color = RojoError,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
            }

            Spacer(Modifier.height(12.dp))

            if (vm.cargando) {
                CircularProgressIndicator(
                    modifier = Modifier.size(36.dp),
                    color = Amarillo,
                    strokeWidth = 4.dp
                )
            } else {
                Button(
                    onClick = { vm.loginWear(sel.id, pass) },
                    colors = ButtonDefaults.buttonColors(containerColor = Amarillo, contentColor = Negro),
                    modifier = Modifier.fillMaxWidth().height(52.dp)
                ) {
                    Text("INGRESAR", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        pass = ""
                        seleccionada = null
                        vm.limpiarMensajes()
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Blanco)
                ) {
                    Text("VOLVER", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun DashboardWear(vm: AppViewModel) {
    val context = LocalContext.current
    val scrollState = rememberScrollState()
    val colorFondo = if (vm.peligro) RojoPeligro else VerdeSeguro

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

    // Sube al inicio apenas salta una alerta para que SILENCIAR quede visible de inmediato
    LaunchedEffect(vm.peligro) {
        if (vm.peligro) {
            scrollState.scrollTo(0)
        }
        while (vm.peligro) {
            vibrarAlerta(context)
            delay(4000)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colorFondo)
            .padding(horizontal = 18.dp, vertical = 20.dp)
            .verticalScroll(scrollState)
            .semantics { liveRegion = LiveRegionMode.Assertive },
        verticalArrangement = if (vm.peligro) Arrangement.Top else Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (vm.peligro) {
            // ---------- MODO ALERTA: TODO LO CRÍTICO CABE EN LA PANTALLA PRINCIPAL SIN SCROLL ----------
            Spacer(Modifier.height(6.dp))
            Text(
                text = "⚠ ¡PELIGRO!",
                fontSize = 24.sp,
                color = Blanco,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = buildString {
                    if (textoMotivo.isNotBlank()) append(textoMotivo)
                    if (porDistancia || textoMotivo.isBlank()) {
                        if (isNotEmpty()) append(" • ")
                        append("${vm.distancia} cm")
                    }
                },
                fontSize = 16.sp,
                color = Amarillo,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = { vm.enviarComandoSilenciar() },
                colors = ButtonDefaults.buttonColors(containerColor = Amarillo, contentColor = Negro),
                modifier = Modifier.fillMaxWidth().height(54.dp)
            ) {
                Text("🔇 SILENCIAR", fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
            }
            Spacer(Modifier.height(14.dp))
            Text(
                text = (if (porLuz) "⚠ " else "") + "Luz: ${vm.luz}",
                fontSize = 16.sp,
                color = if (porLuz) Amarillo else Blanco,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = if (vm.mqttConectado) {
                    if (Config.MQTT_USE_TLS) "🟢 CONECTADO (TLS)" else "🟢 CONECTADO"
                } else {
                    "🔴 OFFLINE (Reconectando…)"
                },
                color = Blanco,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
        } else {
            // ---------- MODO SEGURO ----------
            Text(
                text = if (vm.mqttConectado) {
                    if (Config.MQTT_USE_TLS) "🟢 CONECTADO (TLS)" else "🟢 CONECTADO"
                } else {
                    "🔴 OFFLINE (Reconectando…)"
                },
                color = Blanco,
                fontSize = 14.sp,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center
            )
            if (vm.ultimaActualizacion.isNotBlank()) {
                Text(
                    text = "Act: ${vm.ultimaActualizacion}",
                    color = Amarillo,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(Modifier.height(6.dp))

            if (vm.saludo.isNotBlank()) {
                Text(
                    text = "¡Hola, ${vm.saludo}!",
                    color = Blanco,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(4.dp))
            }

            Text(
                text = "✔ SEGURO",
                fontSize = 30.sp,
                color = Blanco,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center
            )

            Spacer(Modifier.height(8.dp))

            Text(
                text = "Distancia: ${vm.distancia} cm",
                fontSize = 20.sp,
                color = Blanco,
                fontWeight = FontWeight.ExtraBold
            )
            Text(
                text = "Luz: ${vm.luz}",
                fontSize = 20.sp,
                color = Blanco,
                fontWeight = FontWeight.ExtraBold
            )
        }

        Spacer(Modifier.height(14.dp))

        OutlinedButton(
            onClick = { vm.salir() },
            modifier = Modifier.fillMaxWidth().height(48.dp),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = Blanco)
        ) {
            Text("Cerrar sesión", fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }

        Spacer(Modifier.height(8.dp))
    }
}