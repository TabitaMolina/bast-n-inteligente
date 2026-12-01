package com.tabita.baston.wear

object Config {
    // Broker EMQX con cifrado TLS/MQTTS (puerto 8883) para prototipo físico ESP32
    const val MQTT_SERVER = "broker.emqx.io"
    const val MQTT_PORT = 8883
    const val MQTT_USE_TLS = true
    const val TOPIC_TELEMETRIA = "tabita_molina/baston/telemetria"
    const val TOPIC_COMANDOS = "tabita_molina/baston/comandos"

    const val GOOGLE_WEB_CLIENT_ID = "513868869677-vp6a9arqoivdr7p1rj43ot4pf7n97oav.apps.googleusercontent.com"
}
