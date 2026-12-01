# Bastón Inteligente IoT — Unidad 4 (TI3042)

Solución tecnológica asistiva integral para personas con discapacidad visual o baja visión, compuesta por un prototipo físico autónomo basado en **ESP32-WROOM-32**, encapsulado ergonómico **Mango Inteligente Todo-en-Uno impreso en 3D**, comunicación cifrada **MQTTS TLS 1.2/1.3 (puerto 8883)**, aplicación móvil accesible **Android (Jetpack Compose)**, complemento nativo **Wear OS** y **Ficha Médica NFC (`NTAG213`)**.

## Estructura del Repositorio

- `firmware/baston_fisico/` — Firmware Arduino/ESP32 (`baston_fisico.ino`) con `WiFiClientSecure` (CA raíz `DigiCert Global Root G2` + `ISRG Root X1`), sincronización horaria NTP, filtro de mediana para `HC-SR04`, lectura digital `HW-072` en `ADC1`, buzzer PWM hardware (`LEDC 2700/1400 Hz`), driver NPN para motor vibrador `3.3 V`, buffer circular offline de 30 lecturas y publicación inmediata ante eventos de peligro.
- `app-android/` — Proyecto Android Studio con módulos `app` (smartphone/tablet + TalkBack + NFC `NTAG213` + notificación prioritaria `SILENCIAR`) y `wear` (reloj inteligente Wear OS con sincronización `/sesion` y vibración háptica).
- `impresion-3d/BastonIoT_Mango_Inteligente_K1C_CFSC/` — Modelos `.3mf` y `.stl` del Mango Inteligente Todo-en-Uno (`nariz 27°`), tramos modulares y puntera.
- `web-nfc/` — Ficha Médica y Emergencia estática optimizada para lectura desde sticker NFC `NTAG213`.
- `docs/` — Informe de factibilidad implementativa, manual de usuario imprimible, diagramas eléctricos/arquitectura y guion del video demostrativo.

## Seguridad y Buenas Prácticas

- Transporte cifrado extremo a extremo **MQTTS TLS (8883)** sin uso de `setInsecure()`.
- `cleartextTrafficPermitted="false"` en Android y Wear OS (`network_security_config.xml`).
- Contraseñas con hash **SHA-256**, **Google OAuth 2.0** y sesión local cifrada mediante `EncryptedSharedPreferences` (**AES-256-GCM**).
- Persistencia eficiente en nube (**Report-by-Exception** en Firebase Firestore y AWS DynamoDB).
- Antes de compilar, configure sus propias credenciales WiFi en `firmware/baston_fisico/baston_fisico.ino` y sus credenciales temporales de AWS STS en `app-android/app/src/main/java/com/tabita/baston/AppViewModel.kt`.
