package com.tabita.baston

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

class SilenciarReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == AlertNotificationHelper.ACTION_SILENCIAR) {
            AlertNotificationHelper.alSilenciar?.invoke()
            AlertNotificationHelper.cancelarAlerta(context)
        }
    }
}

object AlertNotificationHelper {
    const val CHANNEL_ID = "baston_alertas_criticas"
    const val ACTION_SILENCIAR = "com.tabita.baston.ACTION_SILENCIAR"
    private const val NOTIF_ID = 4001

    @Volatile
    var alSilenciar: (() -> Unit)? = null

    fun crearCanal(ctx: Context) {
        val manager = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val canal = NotificationChannel(
            CHANNEL_ID,
            "Alertas de Peligro Bastón IoT",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Notificaciones prioritarias ante obstáculos o poca luz con botón Silenciar."
            enableVibration(true)
            lockscreenVisibility = NotificationCompat.VISIBILITY_PUBLIC
        }
        manager.createNotificationChannel(canal)
    }

    fun mostrarAlerta(ctx: Context, motivo: String, distancia: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        crearCanal(ctx)

        val abrirIntent = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val abrirPi = PendingIntent.getActivity(
            ctx,
            0,
            abrirIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val silenciarIntent = Intent(ctx, SilenciarReceiver::class.java).apply {
            action = ACTION_SILENCIAR
        }
        val silenciarPi = PendingIntent.getBroadcast(
            ctx,
            1,
            silenciarIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val textoMotivo = when {
            motivo.contains("ambos", ignoreCase = true) -> "Obstáculo ($distancia cm) y poca luz"
            motivo.contains("luz", ignoreCase = true) -> "Poca luz detectada"
            else -> "Obstáculo a $distancia cm"
        }

        val notif = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(R.drawable.icono_baston)
            .setContentTitle("⚠ ¡PELIGRO DETECTADO!")
            .setContentText(textoMotivo)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(abrirPi)
            .addAction(0, "🔇 SILENCIAR ALARMA", silenciarPi)
            .build()

        NotificationManagerCompat.from(ctx).notify(NOTIF_ID, notif)
    }

    fun cancelarAlerta(ctx: Context) {
        NotificationManagerCompat.from(ctx).cancel(NOTIF_ID)
    }
}
