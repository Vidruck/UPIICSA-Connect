# Registro de Bugs — UPIICSA-Connect

Bugs encontrados en la primera prueba con un teléfono físico (2026-12-03, intervención IA-016; detalles del entorno y de cada caso en [`PRUEBAS_DISPOSITIVO.md`](PRUEBAS_DISPOSITIVO.md)). Cada bug indica cómo reproducirlo, la causa, la corrección y la prueba automatizada que evita que regrese.

**Severidad:** Alta = una función principal no sirve o se pierde la sesión · Media = la función sirve con un defecto visible o un caso que falla · Baja = texto, etiqueta o dato informativo incorrecto.

**Estado:** Corregido y verificado en el teléfono · Corregido (prueba JVM) · Abierto.

---

## Resumen

| ID | Severidad | Componente | Título | Estado |
| :--- | :---: | :--- | :--- | :--- |
| B-01 | Alta | Android | «Atrás» en la pantalla principal cierra el enlace | Corregido y verificado |
| B-02 | Alta | Escritorio GNU/Linux | *Music Mode* no suena con PipeWire | Corregido y verificado |
| B-03 | Media | Escritorio | Eco del portapapeles: lo enviado desde el teléfono regresa | Corregido y verificado |
| B-04 | Media | Escritorio | Dos intentos de conexión superpuestos borran el túnel `adb reverse` | Corregido y verificado |
| B-05 | Media | Android | Monitor secundario deformado, en vertical y con toques desalineados | Corregido y verificado |
| B-06 | Media | Android | No hay forma de conectar por Wi-Fi si el ordenador está en otra subred | Corregido y verificado |
| B-07 | Baja | Android | Título y mensaje de estado del encabezado cortados sin puntos suspensivos | Corregido y verificado |
| B-08 | Baja | Android | Texto obsoleto en el interruptor «Enlace real» | Corregido y verificado |
| B-09 | Baja | Escritorio | El teléfono por ADB aparece con «Android SDK N/D» | Corregido y verificado |
| B-10 | Baja | Escritorio | «Cuadros enviados al dispositivo» queda en 0 con la captura real | Corregido y verificado |
| B-11 | Baja | Android | La latencia del teléfono muestra «0 ms» con el enlace real | Corregido y verificado |
| B-12 | Baja | Ambos | Etiquetas de resolución de la cámara fijas | Corregido |
| B-13 | Media | Escritorio | Conexiones Wi-Fi viejas encoladas podían aceptarse en lugar del teléfono | Corregido |
| B-14 | Alta | Android | El monitor secundario solo dibuja una franja de la pantalla | Corregido y verificado |
| B-15 | Media | Escritorio | `ffmpeg` queda huérfano al detener el monitor secundario | Corregido y verificado |
| B-16 | Media | Android | Por Wi-Fi se pierden las notificaciones publicadas antes de confirmar el PIN | Corregido y verificado |
| B-17 | Baja | Android | La notificación de estado dice «cable USB» en una conexión Wi-Fi | Corregido y verificado |
| B-18 | Baja | Ambos | Cada equipo muestra su propia «Dirección de la conexión» y pueden no coincidir | Corregido (prueba JVM) |
| B-19 | Baja | Escritorio | La vista previa de la cámara en el escritorio es simulada aunque lleguen cuadros reales | Corregido (prueba JVM) |
| B-20 | Alta | Android | La app se cierra al conceder el «Acceso a notificaciones» con el enlace real activo | Corregido y verificado |

---

## Detalle

### B-01 — «Atrás» en la pantalla principal cierra el enlace *(Alta, Android)*
- **Pasos:** conectar con el enlace real → pulsar «Atrás» en la app.
- **Esperado:** la app pasa a segundo plano y el enlace sigue activo (para eso existe el servicio en primer plano).
- **Obtenido:** la Activity terminaba, el `ViewModel` se destruía (`onCleared`) y el escritorio registraba «El teléfono cerró la conexión».
- **Causa:** el comportamiento por omisión de «Atrás» termina la Activity raíz.
- **Corrección:** `MainActivity` registra un `OnBackPressedCallback`: con un ordenador enlazado llama a `moveTaskToBack(true)`; sin enlace conserva el comportamiento normal.
- **Verificación:** en el teléfono, «Atrás» con el enlace activo → el escritorio sigue «Conectado».

### B-02 — *Music Mode* no suena con PipeWire *(Alta, escritorio GNU/Linux)*
- **Pasos:** activar *Music Mode* real y reproducir audio en el teléfono.
- **Esperado:** el audio suena en la PC.
- **Obtenido:** el nivel llegaba (87%) pero no había ninguna entrada de audio en PipeWire (`pactl list sink-inputs` vacío).
- **Causa:** con PipeWire el dispositivo ALSA de hardware queda ocupado; Java Sound solo veía «Port Intel [hw:0]», sin ninguna salida PCM.
- **Corrección:** `LinuxPipeWireAudioSinkAdapter` reproduce con `pacat` (PipeWire/PulseAudio) mediante una tubería con cola acotada; Java Sound queda como respaldo.
- **Prueba de regresión:** `JavaSoundPcmWriterTest.linuxReproduceConPacat`.
- **Verificación:** aparece el flujo «UPIICSA-Connect / Music Mode» y la grabación del monitor del sumidero tiene señal (pico 32 112).

### B-03 — Eco del portapapeles *(Media, escritorio)*
- **Pasos:** enviar un texto desde el teléfono.
- **Obtenido:** el escritorio lo escribía en su portapapeles y, acto seguido, la vigilancia lo reenviaba al teléfono como «Desde el ordenador».
- **Causa:** carrera: la vigilancia leía el estado de la sesión *antes* de que el texto del teléfono se registrara y el portapapeles *después*.
- **Corrección:** la vigilancia compara con el estado leído después del portapapeles y recuerda el último texto recibido del teléfono.
- **Prueba de regresión:** `DesktopConnectionServiceTest.textoDelTelefonoNoRegresaComoEco`.

### B-04 — Intentos de conexión superpuestos borran el túnel *(Media, escritorio)*
- **Pasos:** con el cable desconectado y el Wi-Fi permitido, el escritorio espera 30 s la reconexión por Wi-Fi; durante esa espera pulsar «Conectar» por USB.
- **Obtenido:** el intento viejo vencía y eliminaba el túnel `adb reverse` creado por el nuevo; el teléfono mostraba «No se pudo abrir 127.0.0.1:47800».
- **Corrección:** cada intento lleva un número; un intento nuevo cierra la escucha para cancelar el pendiente, y un intento reemplazado ya no toca el túnel ni marca error. La sesión conserva el puerto efectivo al reabrir.
- **Verificación:** «Conectar» durante la espera de Wi-Fi conecta por USB y el túnel sigue presente.

### B-05 — Monitor secundario deformado *(Media, Android)*
- **Obtenido:** la imagen 16:9 se estiraba a la pantalla vertical del teléfono y los toques no coincidían con lo dibujado ([antes](capturas/android/monitor-deformado-antes.png)).
- **Corrección:** el monitor fuerza la orientación horizontal mientras está abierto, la superficie conserva la relación de aspecto del video (bandas negras) y la Activity declara `configChanges` para no recrearse al girar.
- **Verificación:** [después](capturas/android/monitor-secundario.png); el toque calculado cae sobre lo dibujado (la diferencia observada se debe al recorte de la cámara del A30).

### B-06 — Sin conexión Wi-Fi entre subredes *(Media, Android)*
- **Obtenido:** el teléfono (172.16.0.x) no encontraba el ordenador (25.12.11.x): el anuncio DNS-SD es multicast y no cruza el firewall, aunque TCP 47801 sí llegaba.
- **Corrección:** tarjeta «Conectar por Wi-Fi con la IP» en la pestaña Enlace (`LanDesktop.parseManual`, puerto 47801 por omisión).
- **Prueba de regresión:** `LanDesktopTest`.
- **Verificación:** conexión por Wi-Fi a `25.12.11.8` a través del NAT, PIN verificado y confirmado.

### B-07 — Encabezado cortado *(Baja, Android)*
- **Obtenido:** «UPIICSA-Conn / ect» partido en dos líneas y el mensaje de estado cortado a media palabra.
- **Corrección:** título en una línea con puntos suspensivos; mensaje de estado en dos líneas con puntos suspensivos.

### B-08 — Texto obsoleto del interruptor *(Baja, Android)*
- **Obtenido:** decía «escritorio iniciado con -Dupiicsa.enlace=real», cuando ya existe el interruptor en Ajustes del escritorio.
- **Corrección:** «Requiere depuración USB y activar «Enlace real» en Ajustes del escritorio (adb reverse); también habilita el Wi-Fi».

### B-09 — «Android SDK N/D» *(Baja, escritorio)*
- **Corrección:** `AdbDeviceBridge` consulta `getprop ro.build.version.sdk` de cada teléfono. Prueba: `AdbDeviceBridgeTest.consultaNivelDeApi`. Ahora muestra «Android SDK 30».

### B-10 — Contador de cuadros del monitor en 0 *(Baja, escritorio)*
- **Corrección:** `runDisplayStreamLoop` cuenta los cuadros (NAL 1 y 5) y publica el contador por lotes de 15. Verificado: 2,9 mil cuadros.

### B-11 — Latencia «0 ms» en el teléfono *(Baja, Android)*
- **Causa:** la latencia se mide en el escritorio (eco de latidos); el teléfono no tiene ese dato.
- **Corrección:** con el enlace real muestra «—» con la etiqueta «Latencia (PC)».

### B-12 — Etiquetas de resolución fijas *(Baja)*
- **Obtenido:** el escritorio mostraba «1080p @ 30fps» y el teléfono «640×480 JPEG» aunque se negociara otro formato.
- **Corrección:** el teléfono muestra el formato negociado (H.264 1280×720 o JPEG 640×480); el escritorio, con el enlace real, «Cámara del teléfono (H.264 1280×720 o JPEG 640×480)».

### B-13 — Conexiones Wi-Fi viejas encoladas *(Media, escritorio)*
- **Obtenido:** sondeos o intentos previos quedaban en la cola de la escucha Wi-Fi (`CLOSE-WAIT`) y un `accept` posterior podía tomar uno de ellos en lugar del teléfono.
- **Corrección:** al empezar a esperar un teléfono por Wi-Fi se reabre la escucha, lo que vacía la cola (la de USB no se toca para no descartar a un teléfono que se conecta un instante antes).

### B-14 — El monitor solo dibuja una franja *(Alta, Android)*
- **Obtenido:** solo se veía la parte superior de la pantalla del ordenador.
- **Causa:** `x264 -tune zerolatency` divide cada cuadro en varias rebanadas; cada rebanada se entregaba al decodificador como si fuera un cuadro completo.
- **Corrección:** `AccessUnitAssembler` agrupa las unidades NAL de un mismo cuadro (nuevo cuadro con SPS/PPS/AUD o `first_mb_in_slice = 0`) y el decodificador recibe cuadros completos.
- **Prueba de regresión:** `AccessUnitAssemblerTest`.

### B-15 — `ffmpeg` huérfano *(Media, escritorio)*
- **Obtenido:** tras salir del monitor, `ffmpeg -f x11grab` seguía vivo.
- **Causa:** al cancelar se enviaba SIGTERM, pero `ffmpeg` estaba bloqueado escribiendo en una tubería que ya nadie leía.
- **Corrección:** `ProcessTermination.stop` cierra primero la tubería (el proceso recibe EPIPE), envía SIGTERM y, si no termina en 1 s, SIGKILL. Aplica a `gdbus monitor`, `ffmpeg` y demás procesos de larga duración.

### B-16 — Notificaciones perdidas antes de confirmar el PIN *(Media, Android)*
- **Obtenido:** por Wi-Fi, una notificación publicada mientras se esperaba la confirmación del PIN nunca llegaba al escritorio.
- **Causa:** el flujo de notificaciones nuevas no se recolectaba durante la espera y al confirmar solo se reenviaba la lista anterior.
- **Corrección:** al confirmar se releen las notificaciones activas del sistema y se publican todas.

### B-17 — Notificación de estado con medio incorrecto *(Baja, Android)*
- **Corrección:** el texto usa el medio activo («PIN verificado 094 951 · Wi-Fi»).

### B-18 — Dirección de la conexión distinta en cada equipo *(Baja, corregido)*
- **Observado:** el escritorio mostraba «Ordenador → Móvil» y el teléfono «Móvil → Ordenador» en la misma sesión.
- **Causa:** ambos equipos enviaban su preferencia en `HandshakeHello`, pero Android ignoraba el campo recibido del ordenador.
- **Corrección:** `AndroidSocketLinkRepository` expone `direction` en `DesktopLinkEvent.Hello` y `AndroidConnectionViewModel` alinea `uiState.direction` al recibir el saludo del ordenador.
- **Prueba de regresión:** `AndroidConnectionViewModelRealTest`.

### B-19 — Vista previa de la cámara simulada en el escritorio *(Baja, corregido)*
- **Observado:** el escritorio recibía los cuadros reales (contador en aumento) pero su vista previa seguía siendo la ilustración.
- **Causa:** `DesktopConnectionService` enviaba las tramas al adaptador virtual del S.O. sin exponer el último JPEG a la interfaz.
- **Corrección:** `SessionObservationUseCase` expone `cameraPreviewJpeg: StateFlow<ByteArray?>` (actualizado a ~12 fps para cuadros JPEG válidos) y `MediaScreen` lo decodifica con Skia sobre Compose Desktop manteniendo el respaldo simulado cuando corresponde. *(Nota: cuando se negocia cámara H.264 hacia `v4l2loopback`, el video alimenta la cámara virtual del sistema y el panel muestra el marcador de posición.)*
- **Prueba de regresión:** `DesktopConnectionServiceTest`.

### B-20 — Cierre de la app al conceder el «Acceso a notificaciones» con el enlace activo *(Alta, Android)*
- **Pasos:** con el APK de liberación `v1.0.0` firmado (Samsung Galaxy A30, Android 11), enlazar con el ordenador → pestaña Avisos → «Abrir ajustes de acceso» → conceder el acceso → regresar a la app.
- **Esperado:** el enlace sigue activo y empiezan a espejarse las notificaciones.
- **Obtenido:** la app se cerraba (2 de 2 intentos) con `java.net.SocketException: Socket is closed` en `MainActivity.onResume`; el escritorio registraba «El teléfono cerró la conexión».
- **Causa:** `refreshSystemAccess()` llamaba a `startRealSessionStreams()`, que cancelaba el recolector de `events()`; cancelar `FrameSocketChannel.incoming()` cierra el socket, y el recolector nuevo volvía a leer ese socket ya cerrado en el hilo principal sin capturar la excepción.
- **Corrección:** al conceder el acceso solo se reinicia el espejo de notificaciones (`restartNotificationMirroring()`, trabajo propio `notificationMirrorJob`); la lectura del socket se recolecta una sola vez por conexión. Además, `FrameSocketChannel.incoming()` termina el flujo sin excepción si el socket ya está cerrado.
- **Prueba de regresión:** `AndroidConnectionViewModelRealTest.concederAccesoANotificacionesConEnlaceActivoNoCierraElSocket` (falla sin la corrección) y `FrameSocketChannelTest.recolectarTrasElCierreTerminaSinExcepcion`; verificado de nuevo en el teléfono con la compilación de la rama.

---

## Observaciones que no son bugs

| Observación | Explicación |
| :--- | :--- |
| Tras salir del monitor el teléfono sigue en horizontal | El propio lanzador del sistema seguía en horizontal: el teléfono estaba físicamente así; la app libera la orientación al salir. |
| «Marcar leída» en una notificación sin acción de lectura la retira | Comportamiento de respaldo documentado: si la app de origen no ofrece acción semántica, se descarta. |
| Aviso `Cannot create Linux GL context` al abrir el escritorio | La VM de prueba no tiene aceleración gráfica; Compose usa el respaldo por software sin efectos visibles. |
| El enlace «USB» se probó sobre ADB inalámbrico | `adb reverse` funciona igual por ADB inalámbrico; el camino del cable físico es idéntico desde la app. |
