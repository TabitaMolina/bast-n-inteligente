package com.tabita.baston

import android.content.Intent
import android.net.Uri
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.Ndef
import android.nfc.tech.NdefFormatable
import android.os.Build

data class DatosBastonNfc(
    val uid: String,
    val nombre: String,
    val telefono: String,
    val urlWeb: String,
    val esTagConfigurado: Boolean
)

object NfcBastonHelper {

    fun esIntentNfc(intent: Intent?): Boolean {
        val action = intent?.action ?: return false
        return action == NfcAdapter.ACTION_NDEF_DISCOVERED ||
            action == NfcAdapter.ACTION_TECH_DISCOVERED ||
            action == NfcAdapter.ACTION_TAG_DISCOVERED
    }

    fun extraerTag(intent: Intent?): Tag? {
        if (intent == null) return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(NfcAdapter.EXTRA_TAG, Tag::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(NfcAdapter.EXTRA_TAG)
        }
    }

    fun formatearUid(tag: Tag): String =
        tag.id?.joinToString(":") { "%02X".format(it) } ?: "DESCONOCIDO"

    fun leerDatosDesdeIntent(intent: Intent): DatosBastonNfc? {
        val tag = extraerTag(intent) ?: return null
        val uid = formatearUid(tag)

        val mensajes: List<NdefMessage> = try {
            val raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableArrayExtra(NfcAdapter.EXTRA_NDEF_MESSAGES, NdefMessage::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableArrayExtra(NfcAdapter.EXTRA_NDEF_MESSAGES)
            }
            raw?.mapNotNull { it as? NdefMessage }.orEmpty()
        } catch (_: Exception) {
            emptyList()
        }.ifEmpty {
            try {
                listOfNotNull(Ndef.get(tag)?.cachedNdefMessage)
            } catch (_: Exception) {
                emptyList()
            }
        }

        for (msg in mensajes) {
            for (record in msg.records) {
                val uri = record.toUri() ?: continue
                val esBaston = uri.scheme == "baston" && uri.host == "id"
                val esWebBaston = uri.scheme in listOf("http", "https") &&
                    (uri.host?.contains("baston-iot-tabita.netlify.app", ignoreCase = true) == true ||
                        uri.host?.contains("netlify.app", ignoreCase = true) == true)

                if (esBaston || esWebBaston) {
                    val nombre = uri.getQueryParameter("u")
                        ?: uri.getQueryParameter("n")
                        ?: ""
                    val telefono = uri.getQueryParameter("e").orEmpty()
                    val urlWeb = if (esWebBaston) uri.toString() else Config.WEB_NFC_URL
                    return DatosBastonNfc(
                        uid = uid,
                        nombre = nombre,
                        telefono = telefono,
                        urlWeb = urlWeb,
                        esTagConfigurado = true
                    )
                }
            }
        }

        return DatosBastonNfc(
            uid = uid,
            nombre = "",
            telefono = "",
            urlWeb = Config.WEB_NFC_URL,
            esTagConfigurado = false
        )
    }

    /**
     * Graba en el sticker NTAG213 (137 bytes útiles) la URL pública de Netlify con parámetros
     * compactos (?u=...&e=...) para que cualquier móvil abra la Ficha Médica Web al instante y
     * la App Bastón IoT lo reconozca para silenciar alarmas o llamar SOS.
     */
    fun escribirEnStickerNtag213(tag: Tag, nombre: String, telefono: String): Result<Int> {
        return try {
            val nom = nombre.trim().take(22)
            val tel = telefono.trim().take(16)

            val uriBuilder = Uri.parse(Config.WEB_NFC_URL).buildUpon()
            if (nom.isNotBlank()) uriBuilder.appendQueryParameter("u", nom)
            if (tel.isNotBlank()) uriBuilder.appendQueryParameter("e", tel)

            val recWebCompleta = NdefRecord.createUri(uriBuilder.build().toString())
            val recWebBase = NdefRecord.createUri(Config.WEB_NFC_URL)

            val msgConDatos = NdefMessage(arrayOf(recWebCompleta))
            val msgSoloUrl = NdefMessage(arrayOf(recWebBase))

            val ndef = Ndef.get(tag)
            if (ndef != null) {
                ndef.connect()
                try {
                    if (!ndef.isWritable) {
                        return Result.failure(IllegalStateException("El sticker NFC está bloqueado contra escritura."))
                    }
                    val msgFinal = when {
                        msgConDatos.toByteArray().size <= ndef.maxSize -> msgConDatos
                        msgSoloUrl.toByteArray().size <= ndef.maxSize -> msgSoloUrl
                        else -> return Result.failure(
                            IllegalStateException("El sticker no tiene espacio (${ndef.maxSize} bytes máx.).")
                        )
                    }
                    ndef.writeNdefMessage(msgFinal)
                    Result.success(msgFinal.toByteArray().size)
                } finally {
                    try { ndef.close() } catch (_: Exception) {}
                }
            } else {
                val formattable = NdefFormatable.get(tag)
                    ?: return Result.failure(IllegalStateException("Este tag no soporta formato NDEF."))
                formattable.connect()
                try {
                    val msgFinal = if (msgConDatos.toByteArray().size <= 135) msgConDatos else msgSoloUrl
                    formattable.format(msgFinal)
                    Result.success(msgFinal.toByteArray().size)
                } finally {
                    try { formattable.close() } catch (_: Exception) {}
                }
            }
        } catch (e: Exception) {
            Result.failure(Exception(e.message ?: "No se pudo grabar. Mantén el sticker pegado 1 segundo sin moverlo."))
        }
    }
}
