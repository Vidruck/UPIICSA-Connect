# Pruebas con Dispositivo Físico — UPIICSA-Connect

Informe de la primera campaña de pruebas extremo a extremo con un teléfono real (2026-12-03, intervención IA-016). Los bugs encontrados están en [`BUGS.md`](BUGS.md); este documento describe el entorno, los casos ejecutados, los resultados, las métricas y lo que no pudo probarse. Servirá de base para la documentación de pruebas de la versión final.

---

## 1. Entorno

| Elemento | Detalle |
| :--- | :--- |
| Teléfono | Samsung Galaxy A30 (SM-A305G), **Android 11 (API 30)**, 1080×2340, con recorte de cámara (*notch*) |
| Conexión del teléfono | ADB **inalámbrico** (`adb connect`); el «enlace USB» usa `adb reverse tcp:47800`, que funciona igual que con cable |
| Escritorio | VM GNU/Linux con **KDE Plasma 6.3 (X11)**, pantalla 1600×900, PipeWire 1.4 (sumidero nulo, sin tarjeta de sonido física), sin `sudo` |
| Herramientas del escritorio | `adb`, `gdbus`, `ffmpeg`, `xdotool`, `pactl`, `pacat`, `libopus0`; **sin** `v4l2loopback`, `xclip` ni `wl-clipboard` |
| Red | Teléfono en `172.16.0.0/x`, escritorio en `25.12.11.0/24`; firewall con NAT (el escritorio ve al teléfono como `25.12.11.1`); TCP permitido, multicast no |
| Compilación | APK debug con el core Rust nativo en 4 ABI (`-Pupiicsa.buildRustCore=true`); escritorio con `createDistributable` instalado en `~/.local/opt/UPIICSA-Connect` |
| Automatización | `adb shell input`/`uiautomator dump`/`screencap` en el teléfono; `xdotool` y `ffmpeg -f x11grab` en el escritorio; `parec` para medir audio |

## 2. Resultados por Caso

Leyenda: ✅ pasa · ✅* pasa tras corregir el bug indicado · ⚠️ pasa con observación · ⛔ no ejecutable en este entorno.

| # | Caso | Resultado | Evidencia / notas |
| ---: | :--- | :---: | :--- |
| 1 | Instalación del APK y arranque con el core nativo (JNI) | ✅ | La pestaña Enlace muestra «Core Nativo (JNI) · v0.3.0». |
| 2 | Escritorio detecta el teléfono por ADB | ✅* (B-09) | «SM A305G (USB ADB) · Android SDK 30». |
| 3 | Enlace real por `adb reverse`, saludo y PIN verificado ECDH | ✅ | Mismo PIN en ambos equipos ([escritorio](capturas/escritorio-real/enlace-usb-pin.png)); latencia 49–88 ms. |
| 4 | Confirmación del PIN en ambos equipos | ✅ | «Confirmado en ambos equipos». |
| 5 | «Atrás» con el enlace activo | ✅* (B-01) | El enlace sobrevive con la app en segundo plano. |
| 6 | Ir a Ajustes del sistema y volver | ✅ | El enlace sobrevivió; `onResume` actualizó permisos. |
| 7 | Acceso a notificaciones denegado | ✅ | Tarjeta «Sin acceso» y botón que abre *Notification access* ([captura](capturas/android/avisos-sin-acceso.png)). |
| 8 | Espejo de notificaciones reales | ✅ | Aparecen en el panel y en una notificación de KDE ([captura](capturas/escritorio-real/avisos-reales.png)). |
| 9 | Descartar desde el panel del escritorio | ✅ | La notificación desaparece del teléfono. |
| 10 | Marcar leída sin acción semántica | ⚠️ | Se retira en el teléfono (respaldo documentado). |
| 11 | Botones en la notificación de KDE Plasma | ✅ | «Marcar como leída» y «Descartar» visibles; «Descartar» la retiró del teléfono ([captura](capturas/escritorio-real/notificacion-kde-botones.png)). |
| 12 | Respuesta en línea (`RemoteInput`) | ⛔ | El teléfono de prueba no tenía apps de mensajería con respuesta en línea. |
| 13 | Portapapeles teléfono → PC | ✅* (B-03) | Leído en la PC con Tk; sin eco tras la corrección ([antes](capturas/escritorio-real/portapapeles-eco-antes.png) / [después](capturas/escritorio-real/portapapeles-sin-eco.png)). |
| 14 | Portapapeles PC → teléfono (vigilancia cada 1 s) | ✅ | El historial del teléfono muestra el texto «Recibido». |
| 15 | Permiso de cámara/micrófono denegado y denegado permanentemente | ✅ | Diálogo del sistema, tarjeta «Denegado», luego «Denegado permanentemente» con «Abrir ajustes de la app» ([captura](capturas/android/permiso-denegado.png)). |
| 16 | Conceder desde Ajustes de la app y volver | ✅ | La tarjeta desaparece en `onResume`. |
| 17 | Cámara frontal y trasera reales | ✅ | Camera2 activa la cámara 1 (frontal) y luego la 0 (trasera); el escritorio contó 127→499 cuadros (JPEG, porque sin `v4l2loopback` no se anuncia H.264). |
| 18 | Micrófono real → micrófono virtual de PipeWire | ✅ | Se crean `upiicsa_mic` y «Microfono-UPIICSA-Connect»; `parec` registra audio del teléfono ([captura](capturas/escritorio-real/camara-microfono.png)). Al apagar se descargan los módulos. |
| 19 | *Music Mode* real (consentimiento «Start now») | ✅* (B-02) | Nivel 87% en el escritorio; con `pacat` suena en PipeWire (pico 32 112). |
| 20 | Servicio en primer plano y notificación de estado | ✅* (B-17) | Notificación persistente con PIN y medio ([captura](capturas/android/notificacion-estado.png)). |
| 21 | «Desconectar» desde la notificación de estado | ✅ | El escritorio pasa a «Sesión finalizada» y la notificación se retira. |
| 22 | Monitor secundario por espejo (x11grab → H.264 → `MediaCodec`) | ✅* (B-05, B-14, B-15, B-10) | Imagen completa en horizontal con bandas negras ([después](capturas/android/monitor-secundario.png)); 2,9 mil cuadros; `ffmpeg` se detiene al salir. |
| 23 | Retorno táctil al escritorio | ✅ | El puntero de la PC se mueve y hace clic donde se toca (comprobado con `xdotool getmouselocation`). |
| 24 | Descubrimiento Wi-Fi por DNS-SD | ⚠️ | No funciona entre subredes (multicast bloqueado), como se esperaba en esta red. |
| 25 | Wi-Fi con IP manual a través del NAT | ✅* (B-06) | Conecta a `25.12.11.8:47801`; latencia 30 ms ([captura](capturas/android/enlace-conectado-wifi.png)). |
| 26 | Por Wi-Fi no circulan datos antes de confirmar el PIN | ✅ | 0 avisos antes de confirmar ([captura](capturas/escritorio-real/wifi-sin-confirmar.png)). |
| 27 | Notificaciones tras confirmar el PIN por Wi-Fi | ✅* (B-16) | Llegan también las publicadas durante la espera ([captura](capturas/escritorio-real/wifi-avisos-tras-confirmar.png)). |
| 28 | Portapapeles por Wi-Fi (canal cifrado) | ✅ | Texto recibido íntegro en la PC. |
| 29 | Audio **Opus** por Wi-Fi | ✅ | Caudal recibido ~10 KB/s con *Music Mode* (PCM serían ~96 KB/s) y audio audible en la PC. |
| 30 | Reconexión por USB mientras el escritorio espera Wi-Fi | ✅* (B-04) | Conecta y el túnel queda intacto. |
| 31 | Cámara en H.264 hacia `v4l2loopback` | ⛔ | Sin `sudo` no se pudo cargar `v4l2loopback`; el escritorio anunció solo JPEG. |
| 32 | APK de liberación con R8 en el teléfono | ⛔ | Requiere el almacén de firma del equipo; el mapeo R8 conserva el puente JNI. |
| 33 | Windows (toasts con botones, gdigrab, `user32`) | ⛔ | No hay equipo Windows en este entorno. |
| 34 | TalkBack | ⛔ | No se activó el lector de pantalla en esta campaña (solo se verificaron las descripciones con `uiautomator`, p. ej. «PIN de emparejamiento: 1 1 7 3 1 5»). |

## 3. Métricas Observadas

| Métrica | Valor |
| :--- | :--- |
| Latencia del enlace por ADB inalámbrico | 49–88 ms |
| Latencia por Wi-Fi a través del firewall | 30 ms |
| Audio Opus por Wi-Fi | ~10 KB/s (*Music Mode*, mono 48 kHz) |
| Monitor secundario | 1920×1080 a 60 fps solicitados; 2 500–2 900 cuadros enviados por sesión de prueba |
| Cámara JPEG | ~15 fps (127 cuadros en ~8 s) |
| Tamaño del APK | Debug con core nativo 19 MB; liberación con R8 3 MB |

## 4. Cómo Repetir las Pruebas

1. Compilar e instalar: `./gradlew :androidApp:assembleDebug -Pupiicsa.buildRustCore=true :desktopApp:createDistributable` y `adb install -r androidApp/build/outputs/apk/debug/androidApp-debug.apk`.
2. En el escritorio, `~/.config/upiicsa-connect/ajustes.properties` con `enlace=real` y `wifi=si` (o los interruptores de Ajustes) y abrir `UPIICSA-Connect`.
3. Seguir `scripts/prueba-e2e-dispositivo.sh` o los casos de la tabla anterior.
4. Para Wi-Fi entre subredes: en la pestaña Enlace del teléfono, «Conectar por Wi-Fi con la IP» → IP del ordenador; en el escritorio, «Conectar» sobre «Teléfono por Wi-Fi».
5. Herramientas útiles: `pactl list short sink-inputs` (audio de *Music Mode*), `parec -d upiicsa_mic_fuente` (micrófono virtual), `xdotool getmouselocation` (retorno táctil), `ss -tin '( sport = :47801 )'` (caudal por Wi-Fi).

## 5. Pendiente para la Siguiente Campaña

- Cámara en H.264 con `v4l2loopback` cargado (`sudo modprobe v4l2loopback exclusive_caps=1`).
- Respuesta en línea con una app de mensajería real (WhatsApp, Telegram, Mensajes).
- APK de liberación firmado (R8) en el teléfono.
- Windows 10/11: toasts con botones, monitor por `gdigrab` y retorno táctil.
- TalkBack y *Accessibility Scanner* en las 5 pestañas.
- Cable USB físico (además del ADB inalámbrico) y una tablet para el monitor secundario.
