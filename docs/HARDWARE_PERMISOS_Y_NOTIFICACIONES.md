# Hardware, Permisos y Notificaciones — UPIICSA-Connect

Cubre los sensores y componentes de hardware utilizados, el manejo de permisos en tiempo de ejecución (incluido el caso de permiso denegado) y las notificaciones locales/push y mensajes de estado.

---

## 1. Componentes de Hardware Utilizados

| Componente | Uso en UPIICSA-Connect | API Android | Estado |
| :--- | :--- | :--- | :--- |
| **Puerto USB** (depuración ADB) | Medio prioritario del enlace: túnel `adb reverse tcp:47800` hacia el ordenador. | Socket TCP a `127.0.0.1` (el túnel lo crea la PC) | Implementado (sin probar en dispositivo). |
| **Red Wi-Fi** | Medio de respaldo (prioridad 2) con descubrimiento NSD y mTLS. | `NsdManager`, `ConnectivityManager` | Planeado (v0.4.0). Permisos `ACCESS_NETWORK_STATE` / `ACCESS_WIFI_STATE` ya declarados. |
| **Bluetooth** | Respaldo RFCOMM/L2CAP para control y notificaciones sin Wi-Fi. | `BluetoothSocket` | Planeado (v0.4.0). |
| **Cámara** (frontal / trasera) | Webcam virtual del ordenador para videollamadas. | Camera2 / CameraX | Fase 5 (pendiente). Hoy: vista previa simulada. |
| **Micrófono** | Entrada de audio virtual del ordenador. | `AudioRecord` | Fase 5 (pendiente). Hoy: nivel simulado. |
| **Salida de audio interna** | *Music Mode*: captura del audio que reproduce el teléfono para enviarlo a la tarjeta de sonido de la PC. | `MediaProjection` + `AudioPlaybackCaptureConfiguration` (Android 10+) | Fase 5 (pendiente). Hoy: PCM simulado procesado por el DSP real. |
| **Pantalla táctil** (tablet) | Monitor secundario con retorno táctil/lápiz. | `MediaCodec` + eventos táctiles | Fase 6 (pendiente). |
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

### 2.1 Permisos declarados actualmente (`AndroidManifest.xml`)

| Permiso | Tipo | Para qué |
| :--- | :--- | :--- |
| `INTERNET` | Normal (concedido al instalar) | Abrir el socket TCP hacia el ordenador (aunque sea `127.0.0.1`). |
| `ACCESS_NETWORK_STATE` | Normal | Conocer el estado de la red para elegir medio. |
| `ACCESS_WIFI_STATE` | Normal | Preparación del respaldo Wi-Fi. |
| `BIND_NOTIFICATION_LISTENER_SERVICE` | Firma del sistema (protege el servicio) | Solo el sistema puede enlazar `UpiicsaNotificationListenerService`. |

### 2.2 Acceso especial: «Acceso a notificaciones»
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

### 2.3 Restricción del portapapeles (Android 10+)
Android solo permite leer el portapapeles a la app en primer plano. La app lo relee en `onResume` y ofrece el botón **Enviar portapapeles del teléfono**; si la lectura devuelve vacío o falla por restricción, se muestra «El portapapeles del teléfono está vacío o restringido».

---

## 3. Notificaciones y Mensajes de Estado

| Tipo | Dónde | Implementación |
| :--- | :--- | :--- |
| **Push remotas** | — | **No aplica**: no hay servidor (ver [`DATOS_PERSISTENCIA_Y_SINCRONIZACION.md`](DATOS_PERSISTENCIA_Y_SINCRONIZACION.md) §4). |
| **Notificaciones locales en el ordenador** | GNU/Linux | `org.freedesktop.Notifications` por D-Bus con `gdbus`; la notificación se reemplaza si llega de nuevo y se retira al resolverla. Incluye botones **Marcar como leída**, **Descartar** y, en KDE Plasma, **Responder** en línea; `gdbus monitor` recibe la pulsación y el servicio la envía al teléfono. |
| | Windows | Toasts `Windows.UI.Notifications` mediante PowerShell (`-EncodedCommand`); los botones de acción quedan pendientes. |
| **Mensaje de estado en la UI (Android)** | Encabezado | `statusMessage` del ViewModel («Enlazado a … vía Cable USB», errores de conexión, cierre del enlace con motivo); región viva para TalkBack. |
| Insignia | Barra inferior | Número de avisos pendientes en la pestaña Avisos. |
| Estado del enlace | Encabezado | `ConnectionStatusBadge` (Desconectado / Buscando / Emparejando / Conectado / Error). |
| Bitácora de actividad | Pestaña Enlace | Últimos 40 eventos con categoría y hora. |
