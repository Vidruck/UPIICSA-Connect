# Ciclo de Vida y Concurrencia — UPIICSA-Connect (Android)

Cubre la gestión del ciclo de vida de la app y de sus Activities/Fragments/servicios, y el manejo de hilos y operaciones asíncronas para no bloquear el hilo principal.

---

## 1. Componentes con Ciclo de Vida

| Componente | Tipo | Quién lo crea | Vive mientras… |
| :--- | :--- | :--- | :--- |
| `MainActivity` | `ComponentActivity` (única Activity) | El lanzador | La pantalla está en la pila de tareas. Se recrea en rotaciones. |
| `AndroidConnectionViewModel` | `ViewModel` de Jetpack | `viewModels { Factory }` en `MainActivity` | La Activity no termine definitivamente (sobrevive a rotaciones, cambios de tema e idioma). |
| `UpiicsaNotificationListenerService` | `NotificationListenerService` | El sistema, al conceder «Acceso a notificaciones» | El permiso siga concedido (lo enlaza y desenlaza el sistema). |
| `NotificationListenerHub` | Objeto de proceso | Primer acceso | El proceso exista; une el servicio anterior con el repositorio. |
| `LinkForegroundService` *(IA-014)* | `Service` en primer plano, tipo `connectedDevice` | `AndroidLinkForegroundRepository.show()` al abrir el enlace real | Exista el enlace real; se detiene al desconectar, al cerrarse el enlace o al destruirse el ViewModel. |

### ¿Por qué una sola Activity y sin Fragments?
La interfaz está escrita por completo en **Jetpack Compose**: cada pestaña es una función `@Composable` (`EnlaceTab`, `AvisosTab`, …) y la pestaña activa es parte del estado del ViewModel. Los Fragments solo aportarían un segundo ciclo de vida que sincronizar con el de la Activity y transacciones de `FragmentManager`, sin beneficio con Compose. Es la arquitectura *single-Activity* recomendada por Google para apps Compose.

---

## 2. Ciclo de Vida de `MainActivity`

```mermaid
stateDiagram-v2
    [*] --> Created: onCreate
    Created --> Started: onStart
    Started --> Resumed: onResume → viewModel.refreshSystemAccess()
    Resumed --> Paused: onPause (otra app al frente / ajustes del sistema)
    Paused --> Resumed: onResume
    Paused --> Stopped: onStop (app en segundo plano)
    Stopped --> Started: onRestart / onStart
    Stopped --> Destroyed: onDestroy
    Destroyed --> Created: rotación (el ViewModel se conserva)
    Destroyed --> [*]: finish() → ViewModel.onCleared()
```

| Callback | Qué hace la app | Archivo |
| :--- | :--- | :--- |
| `onCreate` | Obtiene el ViewModel con `by viewModels { AndroidConnectionViewModel.Factory }` y monta la UI con `setContent { AndroidConnectionPanelScreen(viewModel) }`. En una recreación, `viewModels` devuelve **la misma instancia** del ViewModel: el enlace TCP y el estado no se pierden. | `MainActivity.kt` |
| `onResume` | `viewModel.refreshSystemAccess()`: (1) vuelve a consultar si el usuario concedió el acceso a notificaciones en los ajustes del sistema y, si es nuevo, recarga las notificaciones activas y reinicia los flujos; (2) relee el **portapapeles** del sistema y lo envía al ordenador si cambió (Android 10+ solo permite leerlo con la app en primer plano). | `MainActivity.kt`, `AndroidConnectionViewModel.kt` |
| `onPause` / `onStop` | Sin código propio. La UI deja de recolectar el estado automáticamente gracias a `collectAsStateWithLifecycle` (se detiene por debajo de `STARTED`), lo que ahorra trabajo de dibujo y batería. El ViewModel y el enlace siguen activos. | `AndroidConnectionPanelScreen.kt` |
| `onDestroy` (rotación) | Compose se descarta y se vuelve a crear; el ViewModel continúa. | — |
| «Atrás» con enlace activo *(IA-016, B-01)* | `OnBackPressedCallback` llama a `moveTaskToBack(true)`: la Activity pasa a segundo plano y el enlace sigue en el servicio en primer plano. Sin enlace, «Atrás» termina la app como siempre. | `MainActivity.kt` |
| Giro de pantalla | La Activity declara `configChanges` (orientación y tamaño): no se recrea y Compose se adapta; así el monitor secundario puede forzar horizontal sin reiniciar la superficie. | `AndroidManifest.xml` |
| `onDestroy` (salida definitiva) | Android llama a `ViewModel.onCleared()`: se detiene el servicio en primer plano, se cierra el socket y `viewModelScope` se cancela (lo que también cancela la recolección de `incoming()`). | `AndroidConnectionViewModel.kt`, `FrameSocketChannel.kt` |

### Ciclo de vida del ViewModel y de sus flujos
- `init` → `cargarEstadoInicial()` busca ordenadores y carga las notificaciones activas.
- Cada sesión guarda sus `Job` (`sessionJobs`, `musicJob`, `microphoneJob`, `frameJob`); `stopAllStreams()` los cancela al desconectar, al cerrarse el enlace o al cambiar de modo.
- El reloj de animación (`frameJob`) solo corre mientras alguna vista previa lo necesita (`refreshFrameClock`).

### Servicio en primer plano y segundo plano *(IA-014)*
Al pulsar **Inicio** o cambiar de app, la Activity pasa a `onStop` pero el ViewModel (y con él el socket) sigue vivo. Sin más, Android podría matar el proceso en segundo plano para liberar memoria y el enlace caería. Por eso, al abrir el **enlace real** el ViewModel llama a `LinkForegroundController.show()`, que inicia `LinkForegroundService`:

```mermaid
sequenceDiagram
    participant VM as AndroidConnectionViewModel
    participant R as AndroidLinkForegroundRepository
    participant S as LinkForegroundService
    participant N as Notificación de estado
    VM->>R: show("Enlazado…", "Esperando el PIN…")
    R->>S: startForegroundService(ACTION_SHOW)
    S->>N: startForeground(connectedDevice)
    VM->>R: show("Enlazado con PC", "PIN 123 456 · cable USB")
    R->>S: ACTION_SHOW (actualiza el texto)
    N-->>S: «Desconectar» (PendingIntent inmutable)
    S-->>VM: LinkServiceBridge.requestDisconnect() → disconnectDesktop()
    VM->>R: stop() → stopService
```

- El servicio **no contiene lógica de negocio** ni referencia al ViewModel: solo dibuja la notificación y reenvía «Desconectar» por un `SharedFlow` de proceso (`LinkServiceBridge`), que el ViewModel recolecta desde `init`.
- Tipo `connectedDevice` (Android 14 exige declararlo; se acompaña de `CHANGE_NETWORK_STATE`). Si Android rechaza el primer plano (por ejemplo, al intentar iniciarlo desde segundo plano en Android 12+), la excepción se captura y el enlace sigue sin notificación.
- `START_NOT_STICKY`: si el sistema mata el proceso, el servicio no se recrea vacío; el usuario vuelve a conectar y comparar el PIN.
- La notificación abre la app con un `PendingIntent` explícito e inmutable a `MainActivity` (`launchMode="singleTop"`, para no apilar otra instancia).

### Ciclo de vida del servicio de notificaciones
- Android crea `UpiicsaNotificationListenerService` cuando el usuario concede el acceso y llama a `onListenerConnected` → el servicio registra en el *hub* las notificaciones activas y se ofrece como ejecutor de resoluciones.
- `onNotificationPosted` / `onNotificationRemoved` alimentan el *hub*; `onListenerDisconnected` lo desregistra.
- El servicio vive aunque la Activity no exista; el repositorio lo consulta a través del *hub*, sin referencias directas entre servicio y ViewModel.

---

## 3. Hilos y Operaciones Asíncronas

Regla general: **el hilo principal solo dibuja y actualiza estado**. Toda E/S (sockets, procesos, lectura de recursos) se ejecuta en `Dispatchers.IO` o en hilos dedicados.

| Operación | Mecanismo | Hilo |
| :--- | :--- | :--- |
| Eventos de UI → ViewModel | `viewModelScope.launch { … }` | Principal (`Dispatchers.Main.immediate`); solo coordina. |
| Abrir el socket TCP (`connect`, tiempo límite) | `withContext(Dispatchers.IO)` en `FrameSocketChannel.connect` | Grupo de E/S. |
| Lectura bloqueante del socket | `flow { … }.flowOn(Dispatchers.IO)` en `incoming()` | Grupo de E/S; el ViewModel recolecta en el principal. |
| Escritura de tramas | `withContext(Dispatchers.IO)` + `Mutex` (`writeLock`) | Grupo de E/S; el `Mutex` evita tramas intercaladas cuando varias corrutinas envían a la vez. |
| Cancelación de la lectura | Corrutina vigilante que cierra el socket en `finally` | `java.net` no responde a la cancelación de corrutinas; cerrar el socket desbloquea `read`. |
| Estado de la UI | `MutableStateFlow.update { copy(…) }` | Atómico (CAS), seguro desde cualquier hilo. |
| Notificaciones nuevas | `MutableSharedFlow(extraBufferCapacity = 64)` en `NotificationListenerHub` con `tryEmit` | El servicio emite desde el hilo principal sin suspender; el búfer absorbe ráfagas. |
| Cambios del portapapeles | `callbackFlow` + `awaitClose` (quita el *listener* al cancelar) | Principal (callback del sistema). |
| Micrófono y audio interno *(IA-014)* | `AudioRecord.read` bloqueante en `flow { }.flowOn(Dispatchers.IO)`, bloques de 20 ms; `stop()/release()` en `finally` al cancelar | Grupo de E/S. |
| Cámara *(IA-014)* | Camera2 con `HandlerThread` «upiicsa-camara»; `ImageReader` entrega cuadros, se limita a 15 fps y se comprime a JPEG en ese hilo; `callbackFlow` + `awaitClose` cierra sesión, cámara y hilo | Hilo propio de la cámara. |
| Envío de medios *(IA-014)* | `RealMediaStreamer` (`channelFlow`): cámara y micrófono en corrutinas paralelas que comparten el `Mutex` de escritura del socket | E/S. |
| Codificación H.264 de la cámara *(IA-015)* | `MediaCodec` asíncrono con `setCallback` en el hilo «upiicsa-h264»; Camera2 dibuja en su superficie | Hilo propio. |
| Codificación Opus *(IA-015)* | `MediaCodec` síncrono dentro del flujo de captura de audio | E/S. |
| Decodificación del monitor *(IA-015)* | `AndroidDisplayDecoder` encola cada unidad NAL en el hilo «upiicsa-monitor» (nunca en el principal) | Hilo propio. |
| Descubrimiento Wi-Fi *(IA-015)* | `NsdManager` con `callbackFlow`; se detiene al cancelar | Callbacks del sistema. |
| Simuladores (telemetría, niveles, cuadros) | `flow { while (true) { emit(); delay(…) } }` | Suspensión sin bloquear hilos. |
| Core nativo (DSP, CRC32, tramas) | Llamadas JNI síncronas y cortas | Hilo que llama (E/S para tramas). |

### Escritorio (referencia)
- `DesktopConnectionService` serializa las mutaciones del agregado con un `Mutex` y publica `StateFlow`.
- `JavaSoundPcmWriter` reproduce audio en **un hilo propio** con **cola acotada** que descarta bloques atrasados para no frenar el enlace.
- La cámara y el micrófono virtuales de GNU/Linux escriben en `ffmpeg`/`pacat` mediante `SystemProcessPipeLauncher`: **un hilo escritor por proceso** con cola acotada de 8 bloques que descarta lo atrasado, de modo que un proceso lento nunca bloquea el flujo de eventos del teléfono *(IA-014)*.
- *(IA-015)* El monitor secundario lee la salida de `ffmpeg` con `SystemProcessByteStreamer` en E/S y separa unidades NAL con `AnnexBSplitter`; el bucle `runDisplayStreamLoop` usa `flatMapLatest` para iniciar o cancelar la captura según el estado. Los toasts de Windows usan un `InteractiveProcess` residente cuya salida se lee con `ExistingProcessLines`. JmDNS crea sus propios hilos; al cerrar la ventana el proceso termina con `exitProcess` y un gancho de apagado retira el anuncio.
- *(IA-016)* `ProcessTermination.stop` detiene los procesos de larga duración cerrando primero su salida (EPIPE), luego SIGTERM y, tras 1 s, SIGKILL; evita procesos `ffmpeg` huérfanos (B-15).
- La vigilancia del portapapeles corre cada 1 s en una corrutina; los procesos externos (`adb`, `gdbus`, `wl-copy`, PowerShell) se ejecutan con `ProcessRunner`, sin shell y con tiempo límite.
- `Dispatchers.Main` del escritorio lo provee `kotlinx-coroutines-swing` (hilo de eventos de AWT).

### Verificación
- `AndroidConnectionViewModelRealTest` ejecuta el ViewModel completo con `kotlinx-coroutines-test` contra un servidor TCP real en *loopback*.
- `TcpLinkLoopbackTest` (escritorio) valida latidos, cierre y cancelación sin hilos colgados.
