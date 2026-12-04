# Datos, Persistencia y Sincronización — UPIICSA-Connect

Cubre las preferencias de usuario, la base de datos local y su diagrama Entidad-Relación, el backend remoto, la gestión de multimedia en la nube, la estrategia de resiliencia sin conexión (Offline-First / SSOT) y la cola de sincronización.

> **Contexto que determina estas decisiones:** UPIICSA-Connect es una herramienta de **continuidad en tiempo real punto a punto** entre un teléfono y un ordenador del mismo usuario (cable USB hoy; Wi-Fi/Bluetooth en v0.4.0). No existe un servidor intermedio ni cuentas de usuario: el «otro extremo» de cada dato es el equipo del propio usuario, y los datos (una notificación, un texto copiado, un bloque de audio) solo tienen valor **mientras ambos equipos están enlazados**. Por eso varios temas se documentan como **No aplica**, con su justificación. Esta decisión fue confirmada por el líder del proyecto (2026-12-02): solo se implementa lo que el plan de fases contempla.

---

## 1. Resumen

| Tema | Estado | Dónde |
| :--- | :---: | :--- |
| Preferencias de usuario (escritorio) | **Implementado** | `FileDesktopPreferencesAdapter` → `ajustes.properties` |
| Preferencias de usuario (Android, DataStore/SharedPreferences) | **No aplica** en el plan actual | Estado en el `ViewModel` (§2.2) |
| Base de datos local (Room / SQLite) | **No aplica** | Modelo en memoria; ER conceptual en §3 |
| Backend remoto (API REST relacional o NoSQL) | **No aplica** | Arquitectura P2P (§4) |
| Multimedia en la nube | **No aplica** | Los medios se transmiten en vivo y no se almacenan (§5) |
| Resiliencia sin conexión / SSOT | **Implementado** (SSOT en memoria + detección de caída) | §6 |
| Cola de sincronización (Pendiente / Sincronizado) | **No aplica** | Mensajes efímeros en tiempo real (§7) |

---

## 2. Preferencias de Usuario

### 2.1 Escritorio — archivo `.properties`
`FileDesktopPreferencesAdapter` implementa el puerto `DesktopPreferencesOutboundPort` (Ports & Adapters) y guarda la preferencia del **modo de enlace** (simulado / real por USB):

| Sistema | Ruta |
| :--- | :--- |
| GNU/Linux | `$XDG_CONFIG_HOME/upiicsa-connect/ajustes.properties` o `~/.config/upiicsa-connect/ajustes.properties` |
| Windows | `%APPDATA%\UPIICSA-Connect\ajustes.properties` |

```properties
# Preferencias de UPIICSA-Connect (escritorio)
enlace=real
wifi=si
```

- `wifi` *(IA-015)*: permite escuchar por Wi-Fi en la red local (apagado por omisión).

- Un archivo ausente o dañado equivale a los valores por omisión (simulador); un fallo de escritura se informa en la UI (`setRealLinkPreferred` retorna `false`).
- Precedencia: variable `UPIICSA_ENLACE` / propiedad `-Dupiicsa.enlace` > archivo > valor por omisión (`DesktopLinkMode.resolve`).
- Se eligió `java.util.Properties` (JDK estándar) en lugar de una biblioteca porque hay una sola clave y el escritorio no tiene equivalente de DataStore.

### 2.2 Android — estado en el ViewModel (DataStore no aplica)
Las preferencias de la app Android (tema claro/oscuro/automático, enlace real, dirección, medio preferido, interruptores de servicios) viven en `AndroidConnectionUiState` dentro del `ViewModel`:
- Sobreviven a **rotaciones y cambios de configuración** (el `ViewModel` no se destruye).
- Se reinician al cerrar el proceso. Es intencional en esta etapa: el enlace real siempre requiere una acción explícita del usuario (cable + **Conectar** en ambos equipos) y los interruptores de servicios se restablecen por seguridad al terminar una sesión (`disconnectDesktop` vuelve a `LinkFeatureToggles()`).
- El tema por omisión es **Automático** (sigue al sistema), por lo que no necesita persistirse para la mayoría de los usuarios.

**Diseño previsto si el plan lo incorpora** (no programado en ninguna fase actual): un `UserPreferencesRepository` en `model/` con **Jetpack DataStore (Preferences)**, claves `tema`, `enlace_real`, `direccion`, `medio_preferido`; el ViewModel leería un `Flow<UserPreferences>` en `init` y escribiría con `edit {}` en `Dispatchers.IO`. DataStore se preferiría sobre `SharedPreferences` por ser asíncrono, transaccional y basado en `Flow`.

---

## 3. Base de Datos Local (Room / SQLite) — No aplica

No hay base de datos local en ninguno de los dos extremos:
1. **Notificaciones:** la fuente de verdad es el propio sistema Android (`NotificationListenerService.getActiveNotifications()`); copiarlas a una base de datos duplicaría datos privados de otras apps sin beneficio, porque al reconectar se vuelven a leer las activas.
2. **Portapapeles:** solo se conservan los **últimos 8** textos en memoria para mostrar el historial; persistirlos expondría contraseñas u otros datos copiados.
3. **Bitácora de actividad y telemetría:** informativas, con límite de 40 (Android) / 60 (escritorio) entradas en memoria.
4. **Audio, video y cuadros de pantalla:** flujo continuo; no se graban.

### 3.1 Diagrama Entidad-Relación conceptual (modelo en memoria)

Aunque no se persiste, el modelo de dominio compartido (`shared/.../model/ConnectionModels.kt`, `DesktopSessionState`, `AndroidConnectionUiState`) tiene la siguiente estructura lógica, que sería el esquema base si en el futuro se agregara Room:

```mermaid
erDiagram
    SESION_ENLACE ||--o| DISPOSITIVO_REMOTO : "conectada a"
    SESION_ENLACE ||--|| CONFIG_SERVICIOS : "tiene"
    SESION_ENLACE ||--|| TELEMETRIA_ENLACE : "mide"
    SESION_ENLACE ||--o{ NOTIFICACION : "espeja (máx. 30)"
    SESION_ENLACE ||--o{ ENTRADA_PORTAPAPELES : "historial (máx. 8)"
    SESION_ENLACE ||--o{ ENTRADA_BITACORA : "registra (máx. 40/60)"
    NOTIFICACION ||--o| RESOLUCION : "se resuelve con"
    CONFIG_SERVICIOS ||--|| CONFIG_MUSIC_MODE : "incluye"
    CONFIG_SERVICIOS ||--|| CONFIG_CAMARA_MIC : "incluye"
    CONFIG_SERVICIOS ||--|| CONFIG_MONITOR : "incluye"

    SESION_ENLACE {
        enum status "DISCONNECTED, SEARCHING, PAIRING, CONNECTED, ERROR"
        enum direction "DESKTOP_TO_MOBILE, MOBILE_TO_DESKTOP"
        enum activeTransport "USB_CABLE, WIFI_LAN, BLUETOOTH"
        int pairingPin "6 dígitos"
        string statusMessage
    }
    DISPOSITIVO_REMOTO {
        string deviceId PK
        string deviceName
        string modelName
        int androidSdkVersion "nulo si es PC"
        list availableTransports
        enum preferredTransport
    }
    NOTIFICACION {
        string notificationId PK "clave de StatusBarNotification"
        string appName
        string packageName
        string senderTitle
        string messageBody
        string timestampLabel
        bool supportsInlineReply
        bool isResolved
        string resolutionSummary
    }
    RESOLUCION {
        string notificationId FK
        enum tipo "QuickReply, MarkAsRead, Dismiss"
        string replyText "solo QuickReply"
    }
    ENTRADA_PORTAPAPELES {
        string text
        bool fromMobile "origen"
        long epochMillis
    }
    ENTRADA_BITACORA {
        long epochMillis
        enum category "CONNECTION, NOTIFICATION, CLIPBOARD, MEDIA, DISPLAY, SYSTEM"
        string message
    }
    CONFIG_SERVICIOS {
        bool syncNotifications
        bool syncClipboard
    }
    CONFIG_MUSIC_MODE {
        bool enabled
        int sampleRateHz "48000"
        float gainBoostFactor
    }
    CONFIG_CAMARA_MIC {
        bool cameraEnabled
        bool microphoneEnabled
        bool useBackCamera
        string resolutionLabel
    }
    CONFIG_MONITOR {
        bool enabled
        int widthPx
        int heightPx
        int targetFps
        bool touchInputReturnEnabled
    }
    TELEMETRIA_ENLACE {
        int latencyMs
        int signalQualityPercent
        long framesSent
        long framesReceived
    }
```

---

## 4. Esquema del Backend Remoto — No aplica

No existe backend remoto (ni API REST relacional ni base NoSQL en la nube). Justificación:
- **Privacidad:** notificaciones, portapapeles, audio y cámara son datos personales; enviarlos a un servidor ajeno contradice el objetivo de continuidad local y obligaría a un aviso de privacidad y almacenamiento de terceros.
- **Latencia:** *Music Mode*, la cámara virtual y el monitor secundario requieren decenas de milisegundos; un viaje a la nube los volvería inutilizables. El cable USB es el medio prioritario precisamente por su latencia mínima.
- **Disponibilidad:** el producto debe funcionar sin Internet (por ejemplo, en un laboratorio sin red); solo necesita el cable o la red local.

La «contraparte remota» del teléfono es la **app de escritorio**, y su «esquema» es el **protocolo binario** documentado en [`ARQUITECTURA_Y_CAPAS.md` §5](ARQUITECTURA_Y_CAPAS.md#5-protocolo-binario): tramas `UpiicsaFrame` con CRC32 y mensajes tipados por canal, idénticos en Rust y Kotlin.

## 5. Gestión de Archivos Multimedia en la Nube — No aplica

No se suben ni descargan archivos multimedia. El audio (*Music Mode*, micrófono) y el video (cámara, monitor secundario) se **transmiten en vivo** por el enlace y se consumen al instante en la tarjeta de sonido o en dispositivos virtuales del ordenador; ningún extremo los graba ni los almacena.

---

## 6. Estrategia de Resiliencia sin Conexión (SSOT)

Como no hay servidor, «sin conexión» significa **sin enlace con el otro equipo**. La estrategia es:

| Principio | Implementación |
| :--- | :--- |
| **Fuente única de verdad (SSOT) por pantalla** | Android: `MutableStateFlow<AndroidConnectionUiState>` en el ViewModel. Escritorio: `StateFlow<DesktopSessionState>` del `DesktopConnectionService` (mutaciones serializadas con `Mutex`). La UI nunca lee de los repositorios directamente. |
| **SSOT de cada dato en su origen** | Notificaciones: el sistema Android. Portapapeles: el sistema operativo de cada equipo. Al reconectar se vuelve a leer el origen (notificaciones activas, portapapeles en `onResume`) en lugar de reenviar una copia vieja. |
| **La app funciona sin enlace** | Con el enlace caído todas las pantallas siguen operando: se pueden cambiar preferencias, revisar historial y bitácora, y el modo simulado permite demostrar todos los servicios sin teléfono ni PC. |
| **Detección rápida de caída** | Latidos cada 1 s del ordenador con eco del teléfono; sin tráfico durante **3 s** el enlace se cierra (`LinkSupervisorConfig`). Errores de E/S cierran el socket (`sendQuietly`). |
| **Estado coherente tras la caída** | El cierre emite `DesktopLinkEvent.Closed` / `PhoneEvent.LinkClosed` con un **motivo legible** (p. ej., «Versión de protocolo incompatible…»); el estado pasa a `DISCONNECTED`, se cancelan los flujos y el mensaje se muestra al usuario. |
| **Reconexión** | Manual (**Conectar**) por omisión. *(IA-015)* Si cae el cable y el Wi-Fi está permitido, el escritorio espera al teléfono por la red local y Android reconecta solo con el ordenador descubierto; el emparejamiento y la confirmación del PIN se repiten por seguridad. |
| **Sin pérdida de lo que importa** | Una notificación que llega durante la caída sigue en el teléfono y se espeja al reconectar (`loadActiveNotifications`). Lo copiado en el teléfono se envía al volver la app a primer plano. |

## 7. Cola de Sincronización (Pendiente / Sincronizado) — No aplica

No hay cola persistente con estados *Pendiente / Sincronizado*, porque los mensajes son **efímeros y dependientes del momento**:
- Reenviar al reconectar una respuesta escrita hace minutos o un portapapeles antiguo podría **sobrescribir** datos más nuevos del usuario o responder a una conversación que ya cambió.
- Un bloque de audio o un cuadro de video atrasado no tiene valor; el `PcmJitterBuffer` y la cola acotada de `JavaSoundPcmWriter` **descartan** deliberadamente lo atrasado.

Lo que sí existe es un **estado de resolución por notificación**, que cumple la función de «pendiente/resuelto» visible para el usuario:

```mermaid
stateDiagram-v2
    [*] --> Pendiente: NotificationPosted (teléfono → PC)
    Pendiente --> Resuelta: Responder / Marcar leída / Descartar (PC → teléfono)
    Pendiente --> Retirada: El usuario la descarta en el teléfono (onNotificationRemoved)
    Resuelta --> [*]
    Retirada --> [*]
```

- `PhoneNotificationItem.isResolved` y `resolutionSummary` reflejan el estado; el escritorio muestra «Pendientes» y «Resueltas desde la PC», y la insignia de la pestaña **Avisos** cuenta las pendientes.
- Si el enlace cae antes de entregar una resolución, la notificación sigue **Pendiente** en el teléfono y vuelve a aparecer en la PC al reconectar, donde el usuario decide de nuevo.
