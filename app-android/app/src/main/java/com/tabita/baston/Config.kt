package com.tabita.baston

object Config {
    const val GOOGLE_WEB_CLIENT_ID = "513868869677-vp6a9arqoivdr7p1rj43ot4pf7n97oav.apps.googleusercontent.com"

    // Broker EMQX con cifrado TLS/MQTTS (puerto 8883)
    const val MQTT_SERVER = "broker.emqx.io"
    const val MQTT_PORT = 8883
    const val MQTT_USE_TLS = true
    const val TOPIC_TELEMETRIA = "tabita_molina/baston/telemetria"
    const val TOPIC_COMANDOS = "tabita_molina/baston/comandos"

    // Intervalo mínimo de escritura a nube en estado estable (Report-by-Exception)
    const val CLOUD_SAVE_INTERVAL_MS = 15_000L

    // Ficha Médica Web NFC pública en Netlify (NTAG213)
    const val WEB_NFC_URL = "https://baston-iot-tabita.netlify.app/"
}
