# Hardware, Permisos y Notificaciones — UPIICSA-Connect

Cubre los sensores y componentes de hardware utilizados, el manejo de permisos en tiempo de ejecución (incluido el caso de permiso denegado) y las notificaciones locales/push y mensajes de estado.

---

## 1. Componentes de Hardware Utilizados

| Componente | Uso en UPIICSA-Connect | API Android | Estado |
| :--- | :--- | :--- | :--- |
| **Puerto USB** (depuración ADB) | Medio prioritario del enlace: túnel `adb reverse tcp:47800` hacia el ordenador. | Socket TCP a `127.0.0.1` (el túnel lo crea la PC) | Implementado (sin probar en dispositivo). |
| **Red Wi-Fi** | Medio de respaldo (prioridad 2) y reconexión al perder el cable. | `NsdManager` (DNS-SD `_upiicsa._tcp`), IP manual y socket TCP | Implementado (IA-015) y **probado** (IA-016) con IP manual entre subredes; el DNS-SD requiere que el multicast llegue. |
| **Bluetooth** | Respaldo RFCOMM/L2CAP para control y notificaciones sin Wi-Fi. | `BluetoothSocket` | Planeado (v0.4.0). |
| **Cámara** (frontal / trasera) | Webcam virtual del ordenador para videollamadas. | Camera2 → `MediaCodec` H.264 1280×720/30 fps por hardware (IA-015); respaldo `ImageReader` YUV → JPEG 640×480 | Implementado con el enlace real (IA-014); sin probar en dispositivo. Llega a `/dev/videoN` (`v4l2loopback`) en GNU/Linux. |
| **Micrófono** | Entrada de audio virtual del ordenador. | `AudioRecord` (PCM 16 bits, 48 kHz, mono, bloques de 20 ms) | Implementado con el enlace real (IA-014); sin probar en dispositivo. Llega a la fuente «Microfono-UPIICSA-Connect» en GNU/Linux. |
| **Salida de audio interna** | *Music Mode*: captura del audio que reproduce el teléfono para enviarlo a la tarjeta de sonido de la PC. | `MediaProjection` + `AudioPlaybackCaptureConfiguration` (Android 10+; usos media, juego y desconocido) | Implementado con el enlace real (IA-014); sin probar en dispositivo. Las apps que prohíben la captura quedan fuera. En Android 8–9 no es posible y se informa. |
| **Pantalla y pantalla táctil** (tablet) | Monitor secundario por espejo con retorno táctil. | `MediaCodec` H.264 → `SurfaceView` a pantalla completa; `pointerInput` de Compose | Implementado (IA-015); sin probar en dispositivo. |
| Portapapeles del sistema | Sincronización bidireccional de texto. | `ClipboardManager` | Implementado. |
| Centro de notificaciones | Lectura y resolución de notificaciones de otras apps. | `NotificationListenerService` + `RemoteInput` | Implementado. |

### Sensores no utilizados (justificación)
| Sensor | Motivo |
| :--- | :--- |
| GPS / ubicación | La app no necesita la posición del usuario; el enlace es por cable o red local. Además, no solicitar ubicación reduce el riesgo de privacidad (Android exige ubicación para escanear Wi-Fi/Bluetooth en algunas versiones; el diseño de v0.4.0 usa NSD y `BLUETOOTH_CONNECT` sin ubicación en Android 12+). |
| Acelerómetro / giroscopio | La orientación del monitor secundario la gestiona la Activity del sistema; no hay funciones basadas en movimiento. |
| Sensor de proximidad / luz | Sin caso de uso. |

---

## 2. Permisos

### 2.1 Permisos declarados (`AndroidManifest.xml`)

| Permiso | Tipo | Para qué |
| :--- | :--- | :--- |
| `INTERNET` | Normal (concedido al instalar) | Abrir el socket TCP hacia el ordenador (aunque sea `127.0.0.1`). |
| `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE` | Normal | Estado de la red y preparación del respaldo Wi-Fi. |
| `CHANGE_NETWORK_STATE` | Normal | Requisito de Android 14 para el servicio en primer plano `connectedDevice`. |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE` | Normal | Mantener el enlace con la app en segundo plano (`LinkForegroundService`). |
| **`POST_NOTIFICATIONS`** | **Peligroso (Android 13+)** | Mostrar la notificación de estado del enlace. **Opcional.** |
| **`CAMERA`** | **Peligroso** | Webcam remota. |
| **`RECORD_AUDIO`** | **Peligroso** | Micrófono remoto y captura de audio de *Music Mode*. |
| `BIND_NOTIFICATION_LISTENER_SERVICE` | Firma del sistema (protege el servicio) | Solo el sistema puede enlazar `UpiicsaNotificationListenerService`. |

`uses-feature` de cámara y micrófono con `required="false"`: la app se instala en equipos sin ellos (tablets usadas solo como monitor).

### 2.2 Permisos en tiempo de ejecución *(IA-014)*

Los permisos peligrosos se piden **justo cuando el usuario activa la función que los necesita** (nunca al abrir la app):

| Función (`PermissionPurpose`) | Permisos | ¿Obligatorio? | Momento |
| :--- | :--- | :---: | :--- |
| `CAMERA_MIC` | `CAMERA` + `RECORD_AUDIO` | Sí | Interruptor «Transmitir cámara y micrófono». |
| `MUSIC_MODE` | `RECORD_AUDIO` | Sí | Interruptor «Enviar audio a la PC». |
| `STATUS_NOTIFICATION` | `POST_NOTIFICATIONS` (solo Android 13+) | No | Al pulsar **Conectar** con el enlace real. |

```mermaid
sequenceDiagram
    actor U as Usuario
    participant V as View (PermissionRequestEffect)
    participant VM as ViewModel
    participant SO as Diálogo del sistema
    U->>V: Activa «Transmitir cámara y micrófono»
    V->>VM: toggleCameraAndMic(true)
    VM->>VM: PermissionRules.missing(CAMERA_MIC) ≠ ∅
    VM-->>V: pendingPermissionRequest = (CAMERA_MIC, [CAMERA, RECORD_AUDIO])
    V->>SO: RequestMultiplePermissions.launch(...)
    SO-->>V: resultados
    V->>VM: onPermissionsResult(concedidos, shouldShowRationale)
    alt todos concedidos
        VM->>VM: ejecuta la acción pendiente (activa cámara y micrófono)
    else denegado
        VM-->>V: estado DENIED o PERMANENTLY_DENIED + mensaje
    end
```

- **Separación MVVM:** el ViewModel decide *qué* falta (`PermissionChecker`, probado en la JVM) y guarda la acción pendiente; la vista es la única que conoce la `Activity`, por lo que lanza el diálogo con `rememberLauncherForActivityResult` y consulta `shouldShowRequestPermissionRationale`.
- **Estados (`PermissionStatus`):** `GRANTED`, `NOT_REQUESTED`, `DENIED` (negado una vez; Android aún mostraría el diálogo) y `PERMANENTLY_DENIED` (el usuario eligió «No volver a preguntar» o lo negó dos veces; el diálogo ya no aparece). Regla en `PermissionRules.statusAfterResult`.

### 2.2.1 Consentimiento de captura (Music Mode real)
Además de `RECORD_AUDIO`, capturar el audio interno exige el diálogo del sistema **«Iniciar grabación o transmisión»** (`MediaProjectionManager.createScreenCaptureIntent`). La vista lo lanza cuando el ViewModel marca `pendingProjectionRequest`; el resultado se entrega al servicio en primer plano, que **primero** se promueve con el tipo `mediaProjection` y **después** obtiene la `MediaProjection` (orden obligatorio en Android 14). Si el usuario cancela, Music Mode no se activa y se informa «Captura del audio del teléfono cancelada». El servicio también se promueve con los tipos `camera` y `microphone` mientras se transmiten (Android 11+), con `FOREGROUND_SERVICE_CAMERA`, `_MICROPHONE` y `_MEDIA_PROJECTION` declarados.

### 2.3 Caso de permiso denegado

| Situación | Comportamiento |
| :--- | :--- |
| Cámara/micrófono **denegados** | La función no se activa; el mensaje de estado dice «Sin permiso de …: cámara y micrófono remotos no se activó». En la pestaña **Multimedia** aparece la tarjeta **Permiso necesario** con la explicación de uso y los botones **Conceder permiso** (vuelve a abrir el diálogo) y **Ajustes**. |
| Cámara/micrófono **denegados permanentemente** | Al intentar activar la función no se abre el diálogo (Android lo ignoraría): el mensaje indica «bloqueado: concédelo en los ajustes de la app» y la tarjeta ofrece **Abrir ajustes de la app** (`ACTION_APPLICATION_DETAILS_SETTINGS`). |
| El usuario lo concede en Ajustes | Al volver, `onResume → refreshSystemAccess()` relee los permisos y la tarjeta desaparece. |
| Notificaciones **denegadas** | El enlace se abre igual (permiso no obligatorio); el mensaje avisa que no habrá notificación de estado y la pestaña **Enlace** muestra la tarjeta para concederlo. |
| Resto de la app | Portapapeles, avisos y monitor siguen funcionando: ningún permiso bloquea la interfaz completa. |

### 2.4 Acceso especial: «Acceso a notificaciones»
No es un permiso de tiempo de ejecución con diálogo: el usuario debe activarlo en **Ajustes → Aplicaciones → Acceso especial → Acceso a notificaciones**.

```mermaid
flowchart TD
    A["Pestaña Avisos"] --> B{"isAccessGranted()?<br/>(NotificationManagerCompat.getEnabledListenerPackages)"}
    B -- Sí --> C["Tarjeta «Concedido»<br/>se espejan notificaciones reales"]
    B -- No --> D["Tarjeta «Sin acceso» + botón<br/>«Abrir ajustes de acceso»"]
    D --> E["Intent ACTION_NOTIFICATION_LISTENER_SETTINGS<br/>(respaldo: ACTION_SETTINGS si no existe)"]
    E --> F["El usuario concede o niega"]
    F --> G["onResume → refreshSystemAccess()"]
    G --> B
```

**Caso denegado:** la app sigue funcionando: el portapapeles, la conexión y los demás servicios no dependen del acceso; la pestaña Avisos explica por qué no hay notificaciones y ofrece el botón para concederlo. No se insiste ni se bloquea la interfaz.

### 2.5 Restricción del portapapeles (Android 10+)
Android solo permite leer el portapapeles a la app en primer plano. La app lo relee en `onResume` y ofrece el botón **Enviar portapapeles del teléfono**; si la lectura devuelve vacío o falla por restricción, se muestra «El portapapeles del teléfono está vacío o restringido».

---

## 3. Notificaciones y Mensajes de Estado

| Tipo | Dónde | Implementación |
| :--- | :--- | :--- |
| **Notificación de estado (Android)** *(IA-014)* | Panel de notificaciones | `LinkForegroundService`: canal «Estado del enlace» (importancia baja, sin sonido), persistente mientras dure el enlace real, con el nombre del ordenador, el **PIN** y el botón **Desconectar**; tocarla abre la app. Requiere `POST_NOTIFICATIONS` en Android 13+ (si se niega, el servicio funciona sin mostrarla en el panel). |
| **Push remotas** | — | **No aplica**: no hay servidor (ver [`DATOS_PERSISTENCIA_Y_SINCRONIZACION.md`](DATOS_PERSISTENCIA_Y_SINCRONIZACION.md) §4). |
| **Notificaciones locales en el ordenador** | GNU/Linux | `org.freedesktop.Notifications` por D-Bus con `gdbus`; la notificación se reemplaza si llega de nuevo y se retira al resolverla. Incluye botones **Marcar como leída**, **Descartar** y, en KDE Plasma, **Responder** en línea; `gdbus monitor` recibe la pulsación y el servicio la envía al teléfono. |
| | Windows | Toasts `Windows.UI.Notifications` con botones **Responder**, **Marcar como leída** y **Descartar** desde un proceso residente de PowerShell que recibe el evento `Activated` (IA-015). |
| **Mensaje de estado en la UI (Android)** | Encabezado | `statusMessage` del ViewModel («Enlazado a … vía Cable USB», errores de conexión, cierre del enlace con motivo); región viva para TalkBack. |
| Insignia | Barra inferior | Número de avisos pendientes en la pestaña Avisos. |
| Estado del enlace | Encabezado | `ConnectionStatusBadge` (Desconectado / Buscando / Emparejando / Conectado / Error). |
| Bitácora de actividad | Pestaña Enlace | Últimos 40 eventos con categoría y hora. |
