# Interfaz, Navegación, Flujo de Interacción y Accesibilidad — UPIICSA-Connect

Cubre el mapa de navegación entre vistas, el flujo de interacción del usuario y el manejo de eventos, el diseño responsivo y el apego a Material Design, la accesibilidad y las capturas de pantalla comentadas de cada vista (Android y escritorio).

---

## 1. Mapa de Navegación

### 1.1 Android (una sola `Activity`, navegación por pestañas)

La app usa **una única Activity** (`MainActivity`) y navegación por **barra inferior Material 3** (`NavigationBar`). La pestaña activa forma parte del estado del ViewModel (`AndroidConnectionUiState.selectedTab`), por lo que sobrevive a rotaciones y no requiere pila de retroceso: las 5 vistas son destinos de primer nivel del mismo peso.

```mermaid
flowchart LR
    L(["Ícono del lanzador"]) --> MA["MainActivity<br/>AndroidConnectionPanelScreen<br/>(encabezado + barra inferior)"]
    MA --> E["Enlace<br/>(pestaña inicial)"]
    MA --> A["Avisos<br/>(insignia con pendientes)"]
    MA --> P["Portapapeles"]
    MA --> M["Multimedia"]
    MA --> D["Pantalla"]
    E <--> A <--> P <--> M <--> D
    A -- "Abrir ajustes de acceso" --> S1["Ajustes del sistema:<br/>Acceso a notificaciones"]
    S1 -- "Volver (onResume → refreshSystemAccess)" --> A
    MA -- "Ícono de tema" --> T["Ciclo de tema<br/>Automático → Claro → Oscuro"]
    M -- "Activar cámara/mic o Music Mode" --> PD["Diálogo de permisos del sistema"]
    M -- "Music Mode con enlace real" --> PJ["Diálogo «Iniciar grabación o transmisión»"]
    PJ -- "Aceptar / Cancelar" --> M
    PD -- "Denegado permanentemente → Abrir ajustes" --> S2["Ajustes de la app"]
    S2 -- "Volver (onResume)" --> M
    N(["Notificación de estado"]) -- "Tocar" --> MA
    D -- "Usar como pantalla extendida (enlace real)" --> FS["Pantalla del ordenador a pantalla completa"]
    FS -- "Atrás / botón Cerrar" --> D
    N -- "Desconectar" --> E
```

| Destino | Composable | Contenido principal |
| :--- | :--- | :--- |
| **Enlace** | `EnlaceTab` | Estado del enlace y PIN, dirección (Móvil→Ordenador / Ordenador→Móvil), medio preferido (USB 1º, Wi-Fi/BT 2º), interruptor *Enlace real por cable USB*, lista de ordenadores con **Conectar/Desconectar**, actividad reciente. |
| **Avisos** | `AvisosTab` | Tarjeta de **acceso a notificaciones** (con botón a los ajustes), interruptor *Espejar en el ordenador*, notificaciones activas y resueltas. |
| **Portapapeles** | `PortapapelesTab` | Interruptor de sincronización, campo *Texto para el ordenador*, **Enviar al ordenador**, **Enviar portapapeles del teléfono**, historial por origen. |
| **Multimedia** | `MultimediaTab` | *Music Mode* con medidor de nivel, cámara y micrófono (frontal/trasera) con vista previa y medidor. |
| **Pantalla** | `PantallaTab` | Modo monitor secundario con vista previa, resolución, tasa y retorno táctil. Con el enlace real abre `SecondaryDisplayFullscreen` (modo inmersivo, `SurfaceView`, toques). |

### 1.2 Escritorio (riel de navegación lateral)

```mermaid
flowchart LR
    W["Ventana + bandeja del sistema"] --> I["Inicio"]
    I <--> DV["Dispositivos"] <--> AV["Avisos"] <--> PP["Portapapeles"] <--> MM["Multimedia"] <--> MO["Monitor"] <--> AJ["Ajustes"]
```

`DesktopSection` define las 7 secciones; `DesktopPanelController` guarda la sección activa en su estado local de presentación.

---

## 2. Flujo de Interacción del Usuario y Manejo de Eventos

Todos los eventos siguen un **flujo unidireccional de datos (UDF)**: la vista emite eventos hacia el ViewModel y solo redibuja a partir del nuevo estado.

```mermaid
sequenceDiagram
    actor U as Usuario
    participant V as View (Compose)
    participant VM as AndroidConnectionViewModel
    participant R as Repositorio
    participant PC as Ordenador

    U->>V: Pulsa «Conectar»
    V->>VM: connectToDesktop(desktop)
    VM->>VM: status = PAIRING («Conectando…»)
    VM->>R: socketLinkRepository.connect(direction)  [Dispatchers.IO]
    R->>PC: TCP 127.0.0.1:47800 + HandshakeHello
    PC-->>R: HandshakeHello(PIN, versión)
    R-->>VM: DesktopLinkEvent.Hello(pin)
    VM->>VM: status = CONNECTED, pairingPin = pin
    VM-->>V: nuevo AndroidConnectionUiState (StateFlow)
    V-->>U: Muestra PIN y «Conectado»
```

| Evento de UI | Función del ViewModel | Efecto |
| :--- | :--- | :--- |
| Tocar una pestaña | `selectTab(tab)` | Cambia `selectedTab`. |
| Tocar el ícono de tema | `setThemePreference(next)` | Recalcula el `ColorScheme` UPIICSA. |
| Interruptor *Enlace real* | `setRealLinkEnabled(enabled)` | Desconecta si había sesión y cambia la fuente de datos (simulada ↔ real). |
| **Conectar** / **Desconectar** | `connectToDesktop` / `disconnectDesktop` | Abre/cierra el socket y los flujos de sesión. |
| Interruptor *Espejar en el ordenador* | `toggleNotificationBridge` | Filtra el reenvío de notificaciones. |
| **Enviar al ordenador** | `syncClipboard(text)` | Envía `ClipboardText(MOBILE)`. |
| **Enviar portapapeles del teléfono** | `sendSystemClipboardToDesktop()` | Lee `ClipboardManager` y lo envía sin eco. |
| Interruptores de *Music Mode*, cámara/mic, monitor | `toggleMusicMode`, `toggleCameraAndMic`, `toggleSecondaryDisplay` | Configuran el repositorio de medios y los flujos de nivel. |
| Volver a la app (`onResume`) | `refreshSystemAccess()` | Revisa permisos y acceso a notificaciones y relee el portapapeles. |
| Responder «Iniciar grabación o transmisión» | `onProjectionResult(aceptado, código, datos)` | Inicia o cancela la captura real del audio interno. |
| Responder el diálogo de permisos | `onPermissionsResult(...)` | Actualiza el estado del permiso y, si se concedió, reanuda la acción pendiente. |
| **Conceder permiso** (tarjeta) | `retryPermissions(purpose)` | Vuelve a abrir el diálogo tras una negación simple. |
| **El PIN coincide** *(IA-015)* | `confirmPairing()` | Envía la confirmación cifrada; por Wi-Fi los datos fluyen cuando ambos confirman. |
| Tocar la pantalla compartida *(IA-015)* | `sendTouch(acción, x, y)` | Mueve o pulsa el puntero del ordenador. |
| **Desconectar** en la notificación de estado | `disconnectDesktop()` (vía `LinkServiceBridge`) | Cierra el enlace aunque la app esté en segundo plano. |

Eventos **externos** (no originados por la UI) entran por `Flow` y también terminan en `_uiState.update`:
- `DesktopLinkEvent` del socket (saludo, portapapeles de la PC, resolución de notificación, latido, cierre).
- Notificaciones nuevas del `NotificationListenerService` vía `NotificationListenerHub.posted`.
- Cambios del portapapeles del sistema (`AndroidSystemClipboardRepository.changes()`).

Las mutaciones usan `MutableStateFlow.update { it.copy(...) }`, atómicas aunque lleguen eventos desde varias corrutinas a la vez.

---

## 3. Diseño Responsivo y Apego a Material Design

| Aspecto | Implementación |
| :--- | :--- |
| Sistema de diseño | **Material 3** (`androidx.compose.material3`): `Scaffold`, `NavigationBar`, `Card`, `Switch`, `Button`/`OutlinedButton`, `OutlinedTextField`, `Badge`. |
| Tema | `UpiicsaConnectTheme` con `ColorScheme` claro y oscuro institucional (Verde `#006341`, Oro `#F2A900`, Guinda `#6C1D45`), tipografía `UpiicsaTypography` y formas `UpiicsaShapes`. Modo **Automático** sigue `isSystemInDarkTheme()`; `values-night/themes.xml` evita el destello blanco al abrir en modo oscuro. |
| Contenedores | `Scaffold` reparte encabezado, contenido y barra inferior; cada pestaña es una columna con `verticalScroll`, de modo que ningún contenido se corta en pantallas pequeñas ni en horizontal. |
| Anchos flexibles | Filas con `Modifier.weight(1f)` y `fillMaxWidth()`; sin anchos fijos en píxeles; unidades `dp`/`sp`. |
| Teclado | `android:windowSoftInputMode="adjustResize"`: el campo de texto del portapapeles queda visible al abrir el teclado. |
| Rotación y tablets | El ViewModel conserva el estado; las tarjetas se estiran al ancho disponible. El modo *Monitor secundario* está pensado para tablets en horizontal. |
| Escritorio | Riel lateral (patrón *Navigation Rail* de Material) y cuadrícula de tarjetas que se adapta al tamaño de la ventana. |
| Componentes compartidos | `SectionCard`, `ServiceToggleRow`, `MetricTile`, `ConnectionStatusBadge`, `PairingPinDisplay`, `AudioLevelMeter`, etc. (`shared/.../ui/components/`) garantizan la misma apariencia en Android y escritorio. |

---

## 4. Accesibilidad

| Criterio | Estado | Detalle |
| :--- | :---: | :--- |
| Descripciones de íconos | Cumple | Íconos con acción propia tienen `contentDescription` («Cambiar tema: …», «Buscar de nuevo», «Enviar respuesta», nombre de cada pestaña). Los íconos decorativos que acompañan un texto usan `contentDescription = null` para no duplicar la lectura. |
| Interruptores etiquetados *(IA-014)* | Cumple | `ServiceToggleRow` aplica `Modifier.toggleable(role = Role.Switch)` a **toda la fila**: TalkBack anuncia «título, descripción, interruptor, activado» como un solo elemento y el área táctil es la fila completa. |
| PIN legible *(IA-014)* | Cumple | `PairingPinDisplay` expone «PIN de emparejamiento: 7 8 5 2 5 1» como un único nodo semántico. |
| Medidores *(IA-014)* | Cumple | `AudioLevelMeter` publica `progressBarRangeInfo` y «Nivel de audio N %». |
| Mensajes de estado *(IA-014)* | Cumple | El mensaje del encabezado es `liveRegion = Polite`: TalkBack anuncia «Enlazado…», «Desconectado…», errores, etc. |
| Tamaño táctil | Cumple | Botones, `IconButton`, `Switch` y `NavigationBarItem` de Material 3 garantizan ≥ 48 dp. |
| Contraste | Cumple | Paleta oscura aclarada (`#4CD99B`, `#FFD166`, `#E07A9F`) para contraste AA sobre `#0D1512`; texto secundario con `onSurfaceVariant`. |
| Texto escalable | Cumple | Tipografía en `sp` (respeta el tamaño de fuente del sistema); listas con desplazamiento vertical. |
| Insignias | Cumple | La cantidad de avisos pendientes aparece como `Badge` con texto, no solo color. |
| Pendiente | — | Validación manual con TalkBack y *Accessibility Scanner* en el teléfono (lista de verificación en `PLAN_DE_FASES.md`). |

---

## 5. Capturas de Pantalla Comentadas

### 5.1 Escritorio (generadas por `DesktopScreenshotTest`)

Las capturas se generan de forma automática fuera de pantalla con `./gradlew :desktopApp:desktopTest` (datos del simulador documentado en [`CONTRATOS_DUMMY.md`](CONTRATOS_DUMMY.md)) y se copian a `docs/capturas/escritorio/`.

| Vista | Captura | Comentario |
| :--- | :--- | :--- |
| **Inicio** (claro) | ![Inicio](capturas/escritorio/inicio-light.png) | Tarjeta principal verde UPIICSA con el teléfono enlazado, dirección y medio (USB prioridad 1); **PIN de 6 dígitos** que debe coincidir con el del teléfono; métricas de latencia, calidad, tramas y avisos pendientes; interruptores de los 5 servicios de continuidad; bitácora de actividad por categoría con su color. |
| Inicio (sin teléfono) | ![Inicio sin teléfono](capturas/escritorio/inicio-sin-telefono-light.png) | Vista guía cuando aún no hay teléfono conectado en modo real por omisión: pasos rápidos para enlazar por cable USB o Wi-Fi y acceso directo a **Dispositivos** o al modo demostración (simulado). |
| Inicio (oscuro) | ![Inicio oscuro](capturas/escritorio/inicio-dark.png) | Mismo contenido con la paleta oscura de alto contraste. |
| **Dispositivos** | ![Dispositivos](capturas/escritorio/dispositivos-light.png) | Dirección de la conexión (Ordenador→Móvil / Móvil→Ordenador), medio preferido con rango de prioridad (USB 1º, Wi-Fi/Bluetooth 2º) y lista de teléfonos detectados con sus medios disponibles; solo uno puede estar conectado. |
| **Avisos** | ![Avisos](capturas/escritorio/notificaciones-light.png) | Contadores de pendientes y resueltas, interruptor del espejo y tarjetas por notificación con **respuesta en línea** (solo si la app admite `RemoteInput`), **Marcar leída** y **Descartar**. |
| **Portapapeles** | ![Portapapeles](capturas/escritorio/portapapeles-light.png) | Texto compartido actual, envío manual al teléfono e historial con el origen de cada entrada. |
| **Multimedia** (oscuro) | ![Multimedia](capturas/escritorio/multimedia-dark.png) | *Music Mode* con medidor de barras (verde→oro→guinda) y ganancia del DSP; vista previa de la cámara del teléfono con medidor de micrófono; cadena de procesamiento explicada al pie. |
| **Monitor** | ![Monitor](capturas/escritorio/monitor-light.png) | Vista previa del escritorio extendido, selector de resolución (1280×800 / 1920×1080 / 2560×1600), tasa (30/60/90 fps) y retorno táctil. |
| **Ajustes** | ![Ajustes](capturas/escritorio/ajustes-light.png) | Tema, información del core nativo (versión, JNA o simulado), interruptores persistentes *Enlace real por cable USB* y *Permitir conexión por Wi-Fi (red local)* (IA-015; solo habilitado con el enlace real) y acerca de. |

### 5.2 Android (Samsung A30, Android 11 — IA-016)

Capturas tomadas en el teléfono durante la campaña de pruebas (ver [`PRUEBAS_DISPOSITIVO.md`](PRUEBAS_DISPOSITIVO.md)). Para repetirlas: `bash scripts/prueba-e2e-dispositivo.sh`.

| Vista | Captura | Comentario |
| :--- | :--- | :--- |
| **Enlace** (conectado por Wi-Fi) | <img src="capturas/android/enlace-conectado-wifi.png" width="220"> | Ordenador agregado por IP, medio Wi-Fi (prioridad 2), núcleo nativo por JNI, **PIN verificado con ECDH** idéntico al del escritorio y «Confirmado en ambos equipos». La latencia aparece como «—» porque la mide la PC. |
| **Avisos** (sin acceso) | <img src="capturas/android/avisos-sin-acceso.png" width="220"> | Caso denegado del acceso especial: explicación y botón **Abrir ajustes de acceso**. |
| **Avisos** (con acceso) | <img src="capturas/android/avisos-light.png" width="220"> | Notificaciones reales capturadas, con **Marcar leída** y **Descartar** también desde el teléfono; insignia con el número pendiente. |
| **Portapapeles** | <img src="capturas/android/portapapeles-light.png" width="220"> | Envío manual, botón «Enviar portapapeles del teléfono» e historial por origen. |
| **Multimedia** | <img src="capturas/android/multimedia-light.png" width="220"> | *Music Mode* con medidor y cámara/micrófono con el formato negociado. |
| **Permiso denegado** | <img src="capturas/android/permiso-denegado.png" width="220"> | Cámara y micrófono **denegados permanentemente**: uso de cada permiso y **Abrir ajustes de la app**. |
| **Pantalla** | <img src="capturas/android/pantalla-light.png" width="220"> | Interruptor del monitor secundario. |
| **Monitor secundario** | <img src="capturas/android/monitor-secundario.png" width="420"> | Pantalla del ordenador a pantalla completa en horizontal, relación de aspecto respetada y botón de cierre (tras corregir B-05 y B-14; [antes](capturas/android/monitor-deformado-antes.png)). |
| **Notificación de estado** | <img src="capturas/android/notificacion-estado.png" width="220"> | Servicio en primer plano: ordenador, PIN verificado y medio; al expandirla ofrece **Desconectar**. |

Capturas del escritorio con el enlace real: [`capturas/escritorio-real/`](capturas/escritorio-real/).
