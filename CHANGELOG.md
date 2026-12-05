# Registro de Cambios — UPIICSA-Connect

Todas las versiones se publican en la sección *Releases* del repositorio. Las versiones con sufijo (`-alpha`, `-beta`) se marcan como *pre-release*.

---

## [1.0.1] — 2026-12-04

Versión de mantenimiento de **UPIICSA-Connect** sobre la `1.0.0`: corrige un cierre de la app Android hallado al probar el APK firmado en un teléfono físico y reúne el endurecimiento de recursos y las optimizaciones posteriores a la `1.0.0`. Mismos artefactos que la `1.0.0` (`.apk`, `.deb`, `.AppImage`, `.tar.gz`, `.msi`, `.zip` y `SHA256SUMS.txt`) con el sufijo `1.0.1`.

### Corregido
- **B-20:** la app Android se cerraba al conceder el «Acceso a notificaciones» con el enlace real activo (`SocketException` en `onResume`). Ahora solo se reinicia el espejo de notificaciones y el canal termina sin excepción sobre un socket cerrado.
- **P0 (IA-018):** cierre seguro e idempotente de los decodificadores `libopus`, `MediaCodec`, `CameraDevice` y procesos `pactl`/`pacat`/`adb reverse`; cola acotada de unidades NAL y guardia contra `BufferOverflowException` en el monitor secundario.
- **P2 (IA-020):** tope de notificaciones retenidas en memoria en Android (50 en el servicio y 30 en la interfaz).

### Cambiado
- **Rendimiento (IA-019):** codificación y validación de tramas sin copias intermedias en el core Rust, reutilización de `Cipher` AES-256-GCM, segmentación H.264 lineal y búferes de cámara reutilizables.

---

## [1.0.0] — 2026-12-03

Primera liberación estable de **UPIICSA-Connect** para **GNU/Linux**, **Windows** y **Android**, verificada en pruebas automatizadas y campaña con teléfono físico.

### Artefactos

| Plataforma | Archivo | Notas |
| :--- | :--- | :--- |
| GNU/Linux (Debian/Ubuntu) | `UPIICSA-Connect-1.0.0-linux-amd64.deb` | `sudo apt install ./UPIICSA-Connect-1.0.0-linux-amd64.deb`; se instala en `/opt/upiicsa-connect`. |
| GNU/Linux (cualquier distribución) | `UPIICSA-Connect-1.0.0-x86_64.AppImage` (+ `.zsync`) | `chmod +x` y ejecutar; incluye información de actualización delta `gh-releases-zsync`. |
| GNU/Linux (portable) | `UPIICSA-Connect-1.0.0-linux-x64.tar.gz` | Extraer y ejecutar `UPIICSA-Connect/bin/UPIICSA-Connect`. |
| Windows 10/11 | `UPIICSA-Connect-1.0.0-windows-x64.msi` | Instalación por usuario (no requiere administrador). Sin firma de código: Windows SmartScreen puede pedir confirmación. |
| Windows (portable) | `UPIICSA-Connect-1.0.0-windows-x64.zip` | Extraer y ejecutar `UPIICSA-Connect.exe`. |
| Android 8.0+ (API 26) | `UPIICSA-Connect-1.0.0.apk` | APK firmado y optimizado con R8 (~3 MB). |
| Todas | `SHA256SUMS.txt` | Verificar con `sha256sum -c SHA256SUMS.txt`. |

### Agregado
- **Identidad persistente por instalación y equipos de confianza:** claves EC P-256 en `AndroidKeyStore` (Android) y `identidad.properties` con permisos `0600` (escritorio), prueba `IdentityProof` (`0x55`, protocolo v3) firmada sobre la transcripción del emparejamiento, reconexión automática de equipos ya confirmados sin volver a pedir el PIN y gestión de confianza («Olvidar») en ambos equipos.
- **Enlace real activo por omisión con vista guía sin teléfono:** ambas apps inician listas para enlazar por USB/Wi-Fi e incluyen tarjetas guía con pasos de conexión y acceso al modo demostración (simulado) para no quedar estancadas sin PC o sin teléfono.
- Enlace real por cable USB (`adb reverse`) entre escritorio y Android sobre TCP en loopback, seleccionable con `UPIICSA_ENLACE=real|simulado` o desde Ajustes/Enlace.
- Mensaje de protocolo `NotificationPosted` (`0x13`) para espejar notificaciones del teléfono por el enlace real.
- `FrameReassembler` (Kotlin) y `FrameSocketChannel` compartidos por escritorio y Android; prueba extremo a extremo en bucle local.
- Portapapeles real del escritorio: `wl-clipboard`, `xclip`, `xsel` o AWT en GNU/Linux y `user32.dll` en Windows. Lo que se copia en la PC durante la sesión se envía al teléfono automáticamente.
- Notificaciones del teléfono en el escritorio: D-Bus (`org.freedesktop.Notifications`) en GNU/Linux y toasts en Windows; se retiran al responderlas, marcarlas o descartarlas desde la PC.
- *Music Mode* suena en la tarjeta de sonido de la PC (`pacat` en GNU/Linux con PipeWire y Java Sound sobre DirectSound/WASAPI).
- El saludo de enlace incluye la versión de protocolo (`v3`); versiones distintas se desconectan con un aviso para actualizar ambas apps.
- Android (con el enlace real): espejo de las notificaciones reales del teléfono con respuesta en línea, «marcar como leída» y descarte desde la PC (requiere conceder el acceso a notificaciones), y portapapeles real del sistema.
- GNU/Linux: las notificaciones del teléfono en el escritorio incluyen botones **Marcar como leída** y **Descartar** (y **Responder** en línea en KDE Plasma); la acción se aplica en el teléfono.
- Android: notificación de estado persistente mientras el enlace real está abierto (nombre del ordenador, PIN y botón **Desconectar**); el enlace sigue activo con la app en segundo plano.
- Android: la cámara, el micrófono y Music Mode piden permiso al activarse; si se niega se explica para qué se usa y se ofrece reintentar o abrir los ajustes de la app. El permiso de notificaciones (Android 13+) es opcional.
- Protocolo v2/v3: audio PCM/Opus, cuadros JPEG/H.264 de cámara, pantalla compartida y prueba de identidad viajan por el enlace (**ambas apps deben estar en la misma versión**).
- Android (enlace real): Music Mode captura el audio de las apps del teléfono (Android 10+, tras aceptar «Iniciar grabación»), y la cámara frontal/trasera y el micrófono se transmiten a la PC.
- GNU/Linux: la cámara del teléfono aparece como webcam en `v4l2loopback` (requiere `ffmpeg` y `sudo modprobe v4l2loopback`) y su micrófono como «Microfono-UPIICSA-Connect» (requiere `pactl` y `pacat`).
- Emparejamiento criptográfico con el enlace real: ECDH P-256 con compromiso previo y PIN de 6 dígitos derivado (SAS); ambos equipos marcan el PIN como **verificado**. Una clave que no coincide con su compromiso cierra el enlace.
- Windows: botones **Responder**, **Marcar como leída** y **Descartar** en los toasts del teléfono.
- Canal cifrado AES-256-GCM tras el emparejamiento y botón **El PIN coincide** en ambos equipos.
- Conexión por **Wi-Fi** opcional (Ajustes del escritorio): el teléfono encuentra el ordenador solo (DNS-SD) o por IP manual, y si se desconecta el cable la sesión se reconecta por la red.
- Cámara en **H.264** por hardware con la imagen derecha y audio **Opus** por Wi-Fi (con `libopus` en el escritorio).
- **Monitor secundario por espejo**: la pantalla del ordenador en la tablet a pantalla completa con retorno táctil (X11 y Windows con `ffmpeg`).
- APK de liberación optimizado con R8 (de 18,5 MB a ~3 MB) y `.AppImage` con actualización delta.
- Revisión de seguridad (`docs/REVISION_SEGURIDAD.md`) y script guiado de prueba con teléfono (`scripts/prueba-e2e-dispositivo.sh`).
- Informe de pruebas con teléfono físico (`docs/PRUEBAS_DISPOSITIVO.md`) y registro de bugs (`docs/BUGS.md`).
- Documentación técnica por tema en `docs/` con índice (`docs/README.md`), capturas comentadas, diagramas de navegación, componentes y ER, y auditoría del código generado con IA.
- Accesibilidad: los interruptores se anuncian con su título y descripción y toda la fila es táctil; el PIN se lee dígito por dígito; los medidores informan su porcentaje; el mensaje de estado de Android se anuncia al cambiar.

### Cambiado
- El enlace real pasa a ser el modo por omisión en escritorio y Android; con el modo simulado (demostración), el portapapeles y las notificaciones del escritorio quedan en memoria para no sobrescribir el entorno del usuario.

### Corregido
- **B-18:** El teléfono adopta la «Dirección de la conexión» enviada por el ordenador en `HandshakeHello` para que ambos equipos coincidan.
- **B-19:** La sección Multimedia del escritorio renderiza en vivo los cuadros JPEG reales de la cámara del teléfono en lugar de la ilustración simulada.
- *(Pruebas con teléfono físico, ver `docs/BUGS.md`)* «Atrás» ya no cierra el enlace; *Music Mode* suena en GNU/Linux con PipeWire (`pacat`); sin eco del portapapeles; un nuevo «Conectar» cancela la espera anterior sin borrar el túnel USB; el monitor secundario se ve completo, en horizontal y sin deformarse, y `ffmpeg` se detiene al salir; las notificaciones publicadas antes de confirmar el PIN llegan al confirmar; el escritorio muestra la versión de Android del teléfono y el contador de cuadros del monitor; textos y etiquetas corregidos.
- La pantalla de portapapeles del escritorio ya no afirma que el texto viaja cifrado antes de tiempo.

### Alcance pendiente para `v1.1.0+` (dependiente de hardware/controladores/certificados)
- Respaldo Bluetooth RFCOMM/L2CAP, USB Accessory (AOAv2), pantalla extendida con driver EVDI/IddCx, captura Wayland (`ScreenCast`), driver virtual de cámara/micrófono en Windows y firma de código del `.msi`.

---

## [0.1.0-alpha] — 2026-11-24

Primera liberación preliminar para revisión del equipo. **No apta para uso diario:** la interfaz, el protocolo y el core nativo son reales, pero los servicios del sistema operativo y la conexión con el teléfono todavía funcionan con **simuladores** (ver [`docs/CONTRATOS_DUMMY.md`](https://github.com/Vidruck/UPIICSA-Connect/blob/dev/docs/CONTRATOS_DUMMY.md)).

### Artefactos

| Plataforma | Archivo | Notas |
| :--- | :--- | :--- |
| GNU/Linux (Debian/Ubuntu) | `UPIICSA-Connect-0.1.0-linux-amd64.deb` | `sudo apt install ./UPIICSA-Connect-0.1.0-linux-amd64.deb`; se instala en `/opt/upiicsa-connect`. |
| GNU/Linux (cualquier distribución) | `UPIICSA-Connect-0.1.0-x86_64.AppImage` | `chmod +x` y ejecutar. |
| GNU/Linux (portable) | `UPIICSA-Connect-0.1.0-linux-x64.tar.gz` | Extraer y ejecutar `UPIICSA-Connect/bin/UPIICSA-Connect`. |
| Windows 10/11 | `UPIICSA-Connect-0.1.0-windows-x64.msi` | Instalación por usuario (no requiere administrador). Sin firma de código: Windows SmartScreen puede pedir confirmación. |
| Windows (portable) | `UPIICSA-Connect-0.1.0-windows-x64.zip` | Extraer y ejecutar `UPIICSA-Connect.exe`. |
| Android 8.0+ (API 26) | `UPIICSA-Connect-0.1.0-alpha.apk` | APK firmado; instalar permitiendo "orígenes desconocidos". |
| Todas | `SHA256SUMS.txt` | Verificar con `sha256sum -c SHA256SUMS.txt`. |

Los instaladores de escritorio incluyen su propio entorno Java y el core nativo Rust (`libupiicsa_core_rs.so` / `upiicsa_core_rs.dll`). El APK incluye el core para `arm64-v8a`, `armeabi-v7a`, `x86` y `x86_64`.

### Funciona con componentes reales

- Core nativo Rust 0.3.0: prioridad de transporte USB -> Wi-Fi -> Bluetooth, tramas `UpiicsaFrame` con CRC32, protocolo de mensajes, reensamblado de flujo, supervisor de enlace, *jitter buffer* y DSP de *Music Mode*.
- Escritorio: carga del core vía **JNA**; Android: carga del core vía **JNI** (con respaldo automático a la simulación Kotlin si el binario no está disponible). Ajustes (escritorio) y la pestaña Enlace (Android) indican si el core es "Nativo" o "Simulado".
- Interfaz completa con tema institucional UPIICSA-IPN claro/oscuro: 7 secciones en escritorio y 5 pestañas en Android.

### Todavía simulado

- Descubrimiento y conexión con el teléfono (USB/ADB, Wi-Fi, Bluetooth) y PIN de emparejamiento (no criptográfico).
- Notificaciones, portapapeles, *Music Mode*, cámara/micrófono virtual y monitor secundario: los datos provienen de simuladores y no llegan al sistema operativo.

### Verificación de esta versión

- 24 pruebas del core Rust, 21 pruebas Kotlin (incluye reglas de arquitectura y capturas de pantalla), en GNU/Linux y Windows mediante CI.
- La app Android **no se probó en emulador ni en dispositivo físico**; solo se verificó su compilación, lint, firma y el contenido del APK.

### Próximas versiones

Consulte la *Hoja de Ruta de Pendientes por Versión* en [`docs/PLAN_DE_FASES.md`](https://github.com/Vidruck/UPIICSA-Connect/blob/dev/docs/PLAN_DE_FASES.md). La siguiente meta (v0.2.0) es el enlace real por TCP con túnel USB `adb reverse`.
