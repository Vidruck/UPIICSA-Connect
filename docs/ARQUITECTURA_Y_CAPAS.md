# Arquitectura de Capas e Infraestructura — UPIICSA-Connect

Este documento detalla la organización estructural de **UPIICSA-Connect**, justificando la separación de responsabilidades entre el núcleo de alto rendimiento en **Rust**, la capa común en **Kotlin Multiplatform**, la arquitectura **Ports & Adapters (Hexagonal)** en escritorio (**Windows** y **GNU/Linux**) y el patrón **MVVM** en **Android**.

> Actualizado en las intervenciones **IA-014** e **IA-015** (2026-12-02); IA-015 agrega el protocolo de medios, monitor, toque y cifrado (§5) y los nuevos componentes (§2, §10). IA-014: se agregan la estructura de carpetas (§8), la justificación del patrón MVVM + Repository (§9) y el diagrama de componentes de la app Android (§10).

---

## 1. Visión Global de Módulos e Infraestructura

```mermaid
flowchart TB
    subgraph Android["Módulo Android (MVVM - SDK 26..34)"]
        AACT["MainActivity (setContent + viewModel(factory))"]
        AUI["View: AndroidConnectionPanelScreen + 5 pestañas (Compose UPIICSA Light/Dark)"]
        AVM["ViewModel: AndroidConnectionViewModel (StateFlow único)"]
        AMOD["Model: DeviceRepo / PairingRepo / NotificationBridgeRepo / MediaStreamRepo"]
        AJNI["Model/nativecore: JniRustCoreBridge + AndroidNativeCoreLoader"]
        AACT --> AUI --> AVM --> AMOD
        AMOD --> AJNI
    end

    subgraph Desktop["Módulo Escritorio Windows y GNU/Linux (Ports & Adapters)"]
        BOOT["bootstrap/DesktopApplication (raíz de composición, ventana y bandeja)"]
        DUI["Driving Adapter UI: DesktopControlPanelScreen + 7 pantallas"]
        CTRL["DesktopPanelController (presentación)"]
        PIN["Inbound Ports: DesktopUseCases (7 casos de uso)"]
        APP["Application Service: DesktopConnectionService (StateFlow)"]
        DOM["Domain: DesktopSessionAggregate + PhoneEvent"]
        POUT["Outbound Ports Segregados (7 interfaces independientes)"]
        BOOT --> DUI --> CTRL --> PIN --> APP
        APP --> DOM
        APP --> POUT

        subgraph AdaptadoresLinux["Adaptadores GNU/Linux (5 Clases Independientes)"]
            L1["LinuxFreedesktopNotificationAdapter (D-Bus vía gdbus)"]
            L2["LinuxClipboardAdapter (wl-clipboard/xclip/xsel/AWT)"]
            L3["LinuxVirtualDisplayAdapter (espejo x11grab + xdotool)"]
            L4["LinuxV4l2CameraMicAdapter (v4l2loopback)"]
            L5["LinuxPipeWireAudioSinkAdapter (pacat → PipeWire/PulseAudio; Java Sound de respaldo)"]
        end

        subgraph AdaptadoresWindows["Adaptadores Windows (5 Clases Independientes)"]
            W1["WindowsWinRtNotificationAdapter (Toast WinRT con botones, PowerShell residente)"]
            W2["WindowsWin32ClipboardAdapter (user32.dll vía JNA)"]
            W3["WindowsIddCxDisplayAdapter (espejo gdigrab + user32)"]
            W4["WindowsDirectShowCameraMicAdapter (DirectShow/WASAPI)"]
            W5["WindowsWasapiAudioSinkAdapter (Java Sound: DirectSound/WASAPI)"]
        end

        TAD["MultiChannelTransportAdapter"]
        SIM["DummyPhoneEventStreamAdapter (simulador del teléfono)"]
        JNA["JnaRustCoreBridge / NativeCoreLoader"]
        POUT --> AdaptadoresLinux
        POUT --> AdaptadoresWindows
        POUT --> TAD
        POUT --> SIM
        BOOT -.-> JNA
    end

    subgraph Shared["Módulo Compartido KMP (shared/)"]
        SM["Modelos de dominio, bitácora y telemetría"]
        SP["Protocolo: ServiceChannel, ChannelMessageCodec, FrameValidation"]
        SB["RustCoreBridgeContract + DummyRustCoreBridge"]
        ST["UpiicsaTheme (tipografía, formas, colores semánticos Light/Dark)"]
        SC["ui/components (emblema, estado, transporte, tarjetas, medidores, vistas previas)"]
    end

    subgraph RustCore["Core Nativo Rust (core-rust/ 0.3.0)"]
        FFI["ffi_bridge.rs (C-ABI)"]
        JNI["jni_bridge.rs (JNI, solo Android)"]
        JNI --> FFI
        TR["transport.rs (Prioridad USB + UpiicsaFrame + CRC32)"]
        PR["protocol.rs (mensajes tipados)"]
        SD["stream_decoder.rs (reensamblado)"]
        LS["link_supervisor.rs (conmutación por latidos)"]
        JB["audio_jitter.rs (PcmJitterBuffer)"]
        PA["pairing.rs (PIN dummy)"]
        DSP["signal_dsp.rs (Music Mode / video framing)"]
        FFI --> TR
        FFI --> DSP
        FFI --> PA
        SD --> TR
        PR --> TR
    end

    AMOD --> SB
    TAD --> SB
    APP --> SP
    JNA --> FFI
    AJNI --> JNI
    SB -.->|"paridad por vectores de referencia"| FFI
    DUI -.-> SC
    AUI -.-> SC
    SC -.-> ST
    DOM -.-> SM
    AVM -.-> SM
```

---

## 2. Arquitectura Ports & Adapters en Escritorio (`desktopApp`)

### Regla Anti-Clases-Dios (*Anti-God-Class Policy*)
Cada capacidad del sistema operativo define un **Puerto de Salida (`Outbound Port`) propio** y exactamente **un adaptador dedicado por cada sistema operativo**:

| Puerto de Salida (`ports/outbound/OsAndTransportPorts.kt`) | Adaptador GNU/Linux (`adapters/os/linux/`) | Adaptador Windows (`adapters/os/windows/`) | Responsabilidad Única |
| :--- | :--- | :--- | :--- |
| `OsNotificationOutboundPort` | `LinuxFreedesktopNotificationAdapter` (`gdbus` → `org.freedesktop.Notifications`) | `WindowsWinRtNotificationAdapter` (toasts WinRT con botones desde un proceso residente de PowerShell, `WindowsToastHostScript`) | Mostrar notificaciones del teléfono en el escritorio, retirarlas al resolverlas desde la PC y entregar como `Flow` los botones pulsados en ellas (`systemActions`; en GNU/Linux con `gdbus monitor` vía `ProcessLineStreamer`). |
| `OsClipboardOutboundPort` | `LinuxClipboardAdapter` (`wl-clipboard`, `xclip`, `xsel` o AWT) | `WindowsWin32ClipboardAdapter` (`Win32ClipboardApi`: `user32.dll`/`kernel32.dll` vía JNA) | Leer y escribir texto en el portapapeles del sistema operativo anfitrión. |
| `OsVirtualDisplayOutboundPort` | `LinuxVirtualDisplayAdapter` (`ffmpeg -f x11grab` + `xdotool`) | `WindowsIddCxDisplayAdapter` (`ffmpeg -f gdigrab` + `user32.dll`) | Capturar la pantalla en H.264 (`encodedStream`, unidades NAL) para la tablet e inyectar el retorno táctil (`injectPointer`). Espejo; la pantalla extendida real (EVDI/IddCx) queda pendiente. |
| `OsVirtualCameraMicOutboundPort` | `LinuxV4l2CameraMicAdapter` (`ffmpeg` → `v4l2loopback`; `pactl` + `pacat` → micrófono virtual) | `WindowsDirectShowCameraMicAdapter` (simulado) | Inyectar video y audio provenientes de la cámara/micrófono del móvil en dispositivos virtuales. |
| `OsAudioSinkOutboundPort` | `LinuxPipeWireAudioSinkAdapter` (`pacat` hacia PipeWire/PulseAudio; Java Sound/ALSA como respaldo — IA-016, B-02) | `WindowsWasapiAudioSinkAdapter` (dispositivo predeterminado) | Reproducir en la tarjeta de sonido del PC el flujo de audio de *Music Mode*. |
| `DeviceTransportOutboundPort` | `MultiChannelTransportAdapter` (simulado) / `TcpLinkTransportAdapter` (real: USB y Wi-Fi) | `MultiChannelTransportAdapter` (simulado) / `TcpLinkTransportAdapter` (real: USB y Wi-Fi) | Negociar el enlace priorizando **Cable USB (1ª opción)**, ofrecer el teléfono por Wi-Fi como alternativa (`fallbackFor`) y serializar cada carga útil como `UpiicsaFrame`. |
| `PhoneEventStreamOutboundPort` | `DummyPhoneEventStreamAdapter` (simulado) / `SocketPhoneEventStreamAdapter` (real) | `DummyPhoneEventStreamAdapter` (simulado) / `SocketPhoneEventStreamAdapter` (real) | Entregar como `Flow` los eventos del teléfono (notificaciones, portapapeles, PCM, micrófono, cámara, vsync y latidos). |

### Capas Internas del Hexágono de Escritorio
1. **Dominio (`domain/`):** `DesktopSessionAggregate` (invariantes de prioridad, transiciones de estado, bitácora, historial de portapapeles y telemetría) y `PhoneEvent` (eventos entrantes). No depende de UI, adaptadores, puertos ni Compose.
2. **Puertos (`ports/inbound/` y `ports/outbound/`):** Interfaces Kotlin puras. `DesktopUseCases` agrupa los 7 casos de uso consumidos por la interfaz (conexión, notificaciones, portapapeles, monitor, cámara/micrófono, Music Mode y observación de sesión).
3. **Aplicación (`application/DesktopConnectionService.kt`):** Implementa `DesktopUseCases`; publica el estado como `StateFlow`, codifica cada orden con `ChannelMessageCodec` y procesa los `PhoneEvent` respetando los interruptores de servicio. Las mutaciones del agregado se serializan con un `Mutex`.
4. **Adaptadores (`adapters/`):** `os/linux`, `os/windows`, `transport` (simulado y `transport/tcp` real), `process` (`ProcessRunner`: ejecución de programas externos sin shell), `simulation` (simulador del teléfono) y `nativecore` (puente JNA hacia `libupiicsa_core_rs`, con respaldo automático a `DummyRustCoreBridge`).
   - **Preferencias (`adapters/preferences/`, IA-010):** `FileDesktopPreferencesAdapter` implementa `DesktopPreferencesOutboundPort` con un archivo `ajustes.properties` en la carpeta de configuración del usuario. El interruptor de Ajustes guarda ahí el modo de enlace; `DesktopLinkMode.resolve` da prioridad a `UPIICSA_ENLACE` / `-Dupiicsa.enlace` y el cambio se aplica al reiniciar.
   - **Integración real con el S.O. (IA-009):** cada adaptador de portapapeles, notificaciones y audio tiene una fábrica `forHost()` que detecta lo disponible (sesión Wayland/X11, `gdbus` y bus de sesión, `user32.dll`, tarjeta de sonido) y, si falta, conserva los datos en memoria. `OsAdapterFactory.createPortBundle(platform, linkMode)` usa el portapapeles y las notificaciones reales solo con el enlace real, para que el teléfono virtual no sobrescriba el portapapeles del usuario. El código neutral compartido vive fuera de `os/linux` y `os/windows`: `adapters/audio/JavaSoundPcmWriter` (hilo de reproducción con cola acotada que descarta bloques atrasados), `adapters/os/AwtClipboardAccess` y `adapters/process/ExecutableLocator`. El servicio de aplicación vigila el portapapeles cada 1 s (`runClipboardWatchLoop`) y envía al teléfono solo lo copiado durante la sesión.
   - **Enlace real (`transport/tcp/`):** `TcpLinkSession` (servidor TCP en `127.0.0.1:47800`, un teléfono a la vez) es compartido por `TcpLinkTransportAdapter` (descubrimiento con `adb devices -l`, túnel `adb reverse`, envío de tramas) y `SocketPhoneEventStreamAdapter` (mensajes -> `PhoneEvent`, latidos con eco para medir latencia y `PhoneEvent.LinkClosed` al vencer los latidos o cerrarse el socket). `LinkPortsFactory.create` elige el par simulado o real según `DesktopLinkMode`. *(IA-015)* Con el Wi-Fi permitido, `TcpLinkSession` abre además `0.0.0.0:47801`, `LanServiceAdvertiser` anuncia `_upiicsa._tcp` con JmDNS y el adaptador de eventos responde al emparejamiento, activa el cifrado, anuncia los códecs (`CodecSupport`) y decodifica Opus con `libopus` (`JnaOpusDecoderFactory`).
5. **Presentación (`ui/`):** `DesktopPanelController` traduce gestos en llamadas a los puertos de entrada y mantiene estado local de navegación y borradores; las pantallas (`ui/screens/`) solo observan estado.
6. **Raíz de composición (`bootstrap/DesktopApplication.kt`):** Único punto que conoce `OsAdapterFactory`; crea la ventana, el ícono y la bandeja del sistema.

Las reglas anteriores se verifican automáticamente con `ArchitectureRulesTest` (Linux ↛ Windows, Windows ↛ Linux, UI ↛ adaptadores/aplicación/puertos de salida, dominio puro, aplicación ↛ adaptadores/UI y tamaño máximo de adaptadores).

---

## 3. Arquitectura MVVM en Android (`androidApp`)

1. **Model (`model/`):**
   - `AndroidDeviceRepository`: ciclo de vida de conexión (USB AOAv2/ADB prioridad 1, Wi-Fi/Bluetooth prioridad 2), serialización de saludo y portapapeles con el core, y flujos de telemetría y portapapeles entrante.
   - `AndroidPairingRepository`: deriva el PIN de emparejamiento con `RustCoreBridgeContract.derivePairingPin`.
   - `NotificationBridgeSource`: contrato común de notificaciones (activas, resolución desde la PC y flujo de nuevas). Lo implementan `AndroidNotificationBridgeRepository` (simulado, enlace real apagado) y `AndroidSystemNotificationRepository` (real).
   - `notifications/UpiicsaNotificationListenerService` + `NotificationListenerHub`: Android crea el servicio al conceder el acceso a notificaciones; el *hub* compartido del proceso lo une con el repositorio. `NotificationMapper` (puro, probado en la JVM) decide qué notificaciones se espejan, y el servicio ejecuta las resoluciones con `RemoteInput`, la acción semántica de lectura o `cancelNotification`.
   - `AndroidSystemClipboardRepository`: `ClipboardManager` real (escritura del texto de la PC y escucha de copias mientras la app está en primer plano).
   - `AndroidMediaStreamRepository`: Music Mode (cada bloque PCM pasa por el DSP del core), micrófono, cámara y receptor de monitor secundario.
   - `permissions/AppPermissions.kt` *(IA-014)*: `AppPermission`, `PermissionPurpose`, `PermissionRules` (puras, probadas en la JVM) y `AndroidPermissionRepository` (`checkSelfPermission`).
   - `media/` *(IA-014)*: `AndroidAudioCapture` (micrófono y audio interno con `AudioPlaybackCaptureConfiguration`), `AndroidCameraCapture` (Camera2 → JPEG), `YuvConversion` (pura, probada en la JVM), `MediaProjectionHolder` y `RealMediaStreamer`, que envía `AudioPcmChunk`/`VideoFrame` por el enlace y emite niveles para los medidores.
   - `service/LinkForegroundService` *(IA-014)*: servicio en primer plano `connectedDevice` con la notificación de estado; `AndroidLinkForegroundRepository` lo controla y `LinkServiceBridge` reenvía «Desconectar» al ViewModel sin acoplarlos.
   - `AndroidSocketLinkRepository`: enlace real con el ordenador (`127.0.0.1:47800` vía `adb reverse`) sobre `FrameSocketChannel`; devuelve los latidos como eco, traduce mensajes a `DesktopLinkEvent` y espeja notificaciones y portapapeles.
   - `nativecore/JniRustCoreBridge`: implementación de `RustCoreBridgeContract` sobre `libupiicsa_core_rs.so` (métodos `external` enlazados con `core-rust/src/jni_bridge.rs`, que delega en las mismas funciones de `ffi_bridge.rs`). `AndroidNativeCoreLoader.loadOrDummy()` la carga con `System.loadLibrary` y recurre a `DummyRustCoreBridge` si el APK no incluye el binario (compilaciones debug sin NDK). La fábrica del ViewModel inyecta el resultado en los repositorios, por lo que ViewModel y vistas siguen dependiendo solo del contrato.
2. **ViewModel (`viewmodel/AndroidConnectionViewModel.kt`):**
   - Expone un único `StateFlow<AndroidConnectionUiState>` (incluye pestaña activa, PIN, telemetría, niveles y bitácora).
   - Administra los `Job` de flujos de sesión y multimedia; se obtiene con `viewModels { AndroidConnectionViewModel.Factory }` (la fábrica recibe la `Application` para los repositorios del sistema) y sobrevive a cambios de configuración.
   - Con el enlace real usa las notificaciones y el portapapeles del sistema; `MainActivity.onResume` llama a `refreshSystemAccess()` para reflejar el acceso concedido en los ajustes.
3. **View (`ui/` y `MainActivity`):**
   - `AndroidConnectionPanelScreen` (encabezado, `Scaffold` y barra de pestañas) y `AndroidTabScreens` (Enlace, Avisos, Portapapeles, Multimedia, Pantalla) construidas con los componentes compartidos; no contienen lógica de negocio.

---

## 4. Core de Procesamiento en Rust (`core-rust`) y Prioridad de Transporte

```mermaid
sequenceDiagram
    participant PC as Escritorio (DesktopConnectionService)
    participant TR as Rust Transport + LinkSupervisor
    participant DSP as Rust Signal DSP + PcmJitterBuffer
    participant Phone as Android (Repositories)

    PC->>TR: select_best_medium(usb_ok=true, wifi_ok=true, bt_ok=true)
    TR-->>PC: TransportMedium::UsbCable (Prioridad 1)
    PC->>Phone: HandshakeHello(dirección, nombre, PIN, versión de protocolo) por SessionControl
    Note over Phone,PC: Si el USB deja de enviar latidos, LinkSupervisor conmuta a Wi-Fi / Bluetooth y regresa al USB tras 2 s estables

    Phone->>DSP: Bloques PCM 48 kHz (Music Mode) con secuencia
    DSP->>DSP: Reordenar (jitter), normalizar ganancia y limitar
    DSP->>PC: Entregar a OsAudioSinkOutboundPort (PipeWire / WASAPI)

    Phone->>PC: PhoneNotificationItem (ej. WhatsApp / Correo)
    PC->>Phone: ChannelMessage.NotificationReply (canal 1)
    Phone->>Phone: Ejecutar RemoteInput sin desbloquear el móvil
```

---

## 5. Protocolo Binario

### 5.1 Trama `UpiicsaFrame` (cabecera fija de 16 bytes, big-endian)

| Bytes | Campo | Descripción |
| :---: | :--- | :--- |
| 0–1 | Firma | `"UC"` |
| 2 | Medio | 1 USB · 2 Wi-Fi · 3 Bluetooth |
| 3 | Canal | 1 Notificaciones · 2 Portapapeles · 3 Monitor · 4 Cámara/Mic · 5 Music Mode · 6 Control de sesión |
| 4–7 | Secuencia | `u32` incremental por sesión |
| 8–11 | Longitud | `u32`, máximo 4 MiB |
| 12–15 | CRC32 | IEEE 802.3 sobre (canal, secuencia, carga útil) |

### 5.2 Mensajes de aplicación (`protocol.rs` / `ChannelMessageCodec.kt`)
Primer byte = etiqueta; textos UTF-8 con prefijo `u16`; booleanos estrictos 0/1; sin bytes sobrantes.

| Etiqueta | Mensaje | Canal |
| :---: | :--- | :---: |
| `0x10` / `0x11` / `0x12` | Respuesta, Marcar leída, Descartar notificación | 1 |
| `0x13` | Notificación publicada en el teléfono (id, app, paquete, remitente, cuerpo, admite respuesta) | 1 |
| `0x20` | Texto de portapapeles + origen | 2 |
| `0x30` | Cámara / micrófono / cámara trasera (orden en ambos sentidos) | 4 |
| `0x31` | Cuadro de cámara: secuencia `u32`, ancho y alto `u16`, JPEG con prefijo `u32` *(v2)* | 4 |
| `0x40` | Music Mode + ganancia en milésimas (orden en ambos sentidos) | 5 |
| `0x32` | Cuadro H.264 de la cámara: secuencia `u32`, clave, giro `u16` (0/90/180/270), ancho, alto, datos *(v2)* | 4 |
| `0x33` | Unidad NAL H.264 de la pantalla del ordenador: secuencia, ancho, alto, datos *(v2)* | 3 |
| `0x34` | Orden de monitor secundario en ambos sentidos: activo, ancho, alto, fps, retorno táctil *(v2)* | 3 |
| `0x41` | Bloque PCM 16 bits LE: flujo (1 Music Mode → canal 5, 2 micrófono → canal 4), secuencia `u32`, frecuencia `u32`, canales `u8` (1–2), muestras con prefijo `u32` (máx. 4 MiB) *(v2)* | 5 / 4 |
| `0x50` | Saludo de enlace (dirección, nombre, PIN, versión de protocolo `u16`; actual: **3**) | 6 |
| `0x51` | Compromiso de emparejamiento del teléfono: SHA-256 (32 bytes, prefijo `u32`) de su clave pública y su nonce *(v2)* | 6 |
| `0x42` | Paquete Opus: flujo, secuencia, frecuencia, canales, datos *(v2)* | 5 / 4 |
| `0x52` | Clave pública ECDH P-256 (X.509) y nonce de 16 bytes, ambos con prefijo `u32` *(v2)* | 6 |
| `0x53` | Confirmación del PIN por el usuario *(v2, viaja cifrada)* | 6 |
| `0x54` | Códecs que acepta el ordenador (H.264, Opus) *(v2)* | 6 |
| `0x55` | Prueba de identidad persistente EC P-256 (`deviceId`, `deviceName`, clave X.509 y firma ECDSA sobre la transcripción; viaja cifrada) *(v3)* | 6 |
| `0x60` | Latido con marca de tiempo | 6 |
| `0x70` | Toque en la tablet: acción (0/1/2) y coordenadas normalizadas en diezmilésimas *(v2)* | 3 |
| `0x7F` | Mensaje sellado AES-256-GCM (el resto de la carga es el cifrado del mensaje interior) *(v2)* | canal del mensaje interior |

### 5.3 Enlace TCP (`shared/src/jvmCommonMain/.../link/FrameSocketChannel.kt`)

Código compartido por escritorio y Android (conjunto intermedio `jvmCommonMain`). Cada mensaje se serializa con el core (`encodeFrame`) y las lecturas parciales se reensamblan con `FrameReassembler` (paridad Kotlin de `stream_decoder.rs`, validación CRC32 delegada al core). El ordenador envía `Heartbeat` cada 1 s, el teléfono lo devuelve y la latencia es la mitad del viaje redondo; sin tráfico durante 3 s el enlace se cierra. Cancelar la recolección de `incoming()` cierra el socket para liberar el hilo lector. Tras el emparejamiento ambos extremos activan `enableEncryption` y todo mensaje salvo saludo, emparejamiento y latidos viaja sellado con AES-256-GCM (ver [`SEGURIDAD.md`](SEGURIDAD.md) §5). El servidor USB escucha en loopback; el de Wi-Fi solo si el usuario lo permite. Si el saludo del otro extremo trae una versión de protocolo distinta de `PROTOCOL_VERSION`, el enlace se cierra con el motivo «Versión de protocolo incompatible».

La compatibilidad Kotlin ↔ Rust se garantiza con vectores de referencia idénticos en `core-rust/src/lib.rs`, `core-rust/src/protocol.rs` y `shared/src/commonTest/`.

---

## 6. Esquema Cromático Institucional (UPIICSA - IPN)

Definido de forma centralizada en `shared/src/commonMain/kotlin/mx/ipn/upiicsa/connect/shared/ui/theme/UpiicsaTheme.kt`:

- **Modo Claro (`Light`):**
  - Primario (Verde UPIICSA): `#006341`
  - Secundario (Oro / Amarillo UPIICSA): `#F2A900`
  - Terciario (Guinda IPN): `#6C1D45`
  - Fondo y Superficie: `#F5F8F6` / `#FFFFFF`
- **Modo Oscuro (`Dark`):**
  - Primario (Verde UPIICSA brillante para alto contraste): `#4CD99B`
  - Secundario (Oro UPIICSA cálido): `#FFD166`
  - Terciario (Guinda IPN aclarado): `#E07A9F`
  - Fondo y Superficie: `#0D1512` / `#14201B`
- **Tokens extendidos (`UpiicsaThemeTokens.extendedColors`):** éxito, advertencia, información, color por medio de enlace (USB / Wi-Fi / Bluetooth), escala del medidor de audio (verde -> oro -> guinda) y lienzo de vistas previas, en variantes clara y oscura.
- **Tipografía y formas:** `UpiicsaTypography`, `UpiicsaMonoStyle` (PIN y métricas) y `UpiicsaShapes` (esquinas de 6 a 28 dp).

---

## 7. Verificación Automatizada

| Comando | Alcance |
| :--- | :--- |
| `cargo test --manifest-path core-rust/Cargo.toml` | 24 pruebas del core (transporte, protocolo, reensamblado, supervisor, jitter, PIN y FFI). |
| `./gradlew :shared:desktopTest` | Códec y paridad de `DummyRustCoreBridge` con los vectores de Rust. |
| `./gradlew :desktopApp:buildRustCore :desktopApp:desktopTest` | Servicio de aplicación, puente JNA contra el binario real, enlace TCP en bucle local, adaptadores del S.O. con procesos y salidas de audio falsos, reglas de arquitectura y capturas PNG en `desktopApp/build/screenshots/`. Con `UPIICSA_PRUEBAS_SO_REAL=1` también prueba el portapapeles, las notificaciones y el audio reales del anfitrión (el trabajo de Windows del CI lo activa). |
| `./gradlew :androidApp:assembleDebug` | Compilación completa del APK debug (sin emulador). Con `-Pupiicsa.buildRustCore=true` compila el core con `cargo ndk` para 4 ABI e incluye `libupiicsa_core_rs.so`. |
| `bash scripts/verificar-simbolos-jni.sh <lib.so>` | Comprueba que cada `external fun` de `JniRustCoreBridge` tenga su símbolo `Java_…` exportado. |

### 7.1 Integración Continua y Liberación

| Flujo | Disparador | Trabajos |
| :--- | :--- | :--- |
| `.github/workflows/ci.yml` | Pull Request hacia `dev`/`master`, push a `dev` | Core Rust (fmt, clippy anfitrión y Android, pruebas, símbolos JNI); pruebas Kotlin en **GNU/Linux** y **Windows** contra el binario nativo; APK debug y lint. |
| `.github/workflows/release.yml` | Etiqueta `v*` (publica) o manual (solo compila) | `.deb`, `.AppImage`, `.tar.gz` (Ubuntu 22.04); `.msi`, `.zip` (Windows); APK firmado (secretos `UPIICSA_ANDROID_KEYSTORE_B64`, `UPIICSA_KEYSTORE_PASSWORD`, `UPIICSA_KEY_ALIAS`, `UPIICSA_KEY_PASSWORD`); `SHA256SUMS.txt` y liberación con notas de `CHANGELOG.md`. |

Los instaladores de escritorio empaquetan el core mediante `appResources` (tarea `stageRustCore`); en tiempo de ejecución `NativeCoreLoader` busca, en orden: `-Dupiicsa.core.lib.path` / `UPIICSA_CORE_LIB`, la carpeta `compose.application.resources.dir` y la ruta de bibliotecas del sistema.

---

## 8. Estructura de Carpetas y Capas Arquitectónicas

```text
UPIICSA-Connect/
├── androidApp/                         App Android (MVVM + Repository)
│   ├── build.gradle.kts                minSdk 26 / targetSdk 34, Compose, tarea buildRustAndroidCore
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml     Permisos, MainActivity, servicios
│       │   ├── kotlin/mx/ipn/upiicsa/connect/android/
│       │   │   ├── MainActivity.kt     View: única Activity (punto de entrada y ciclo de vida)
│       │   │   ├── ui/                 View: pantallas Compose sin lógica de negocio
│       │   │   ├── viewmodel/          ViewModel: estado único StateFlow + eventos de UI
│       │   │   └── model/              Model: repositorios y fuentes de datos
│       │   │       ├── notifications/  NotificationListenerService + hub del proceso
│       │   │       ├── media/          Captura (H.264, Opus, JPEG/PCM), envío y decodificación del monitor (IA-014/015)
│       │   │       ├── permissions/    Permisos en tiempo de ejecución: reglas y verificación (IA-014)
│       │   │       ├── service/        Servicio en primer plano y notificación de estado (IA-014)
│       │   │       └── nativecore/     Puente JNI hacia el core Rust
│       │   └── res/                    Recursos (strings, colores, temas día/noche, íconos adaptables)
│       └── test/                       Pruebas JVM (repositorios y ViewModel sin emulador)
├── shared/                             Kotlin Multiplatform (desktop + android)
│   └── src/
│       ├── commonMain/.../shared/
│       │   ├── model/                  Modelos de dominio transversales (ConnectionModels.kt)
│       │   ├── protocol/               Códec binario, canales, reensamblador, contrato del core
│       │   ├── ui/theme/               Tema UPIICSA-IPN claro/oscuro
│       │   ├── ui/components/          Componentes Compose reutilizables
│       │   └── util/                   Formateadores de presentación
│       ├── jvmCommonMain/.../link/     FrameSocketChannel (TCP compartido escritorio/Android)
│       ├── commonTest/                 Pruebas del códec y paridad con Rust
│       └── desktopTest/                Pruebas del canal TCP
├── desktopApp/                         Escritorio Windows / GNU/Linux (Ports & Adapters)
│   └── src/desktopMain/kotlin/.../desktop/
│       ├── domain/                     Agregado de sesión y eventos del teléfono
│       ├── ports/inbound|outbound/     Casos de uso e interfaces hacia el S.O.
│       ├── application/                Servicio de aplicación (StateFlow)
│       ├── adapters/                   os/linux, os/windows, transport (tcp, lan), audio (Java Sound, Opus), process, preferences, nativecore, simulation
│       ├── ui/                         Controlador de presentación y 7 pantallas
│       └── bootstrap/                  Raíz de composición (ventana, bandeja)
├── core-rust/src/                      Core nativo: transport, protocol, stream_decoder, link_supervisor,
│                                       audio_jitter, pairing, signal_dsp, ffi_bridge (C-ABI), jni_bridge (Android)
├── docs/                               Documentación técnica (ver docs/README.md)
├── packaging/                          Íconos e instalador AppImage
├── scripts/                            Entorno, símbolos JNI, historial de commits
└── .github/workflows/                  CI (ci.yml) y liberación (release.yml)
```

### Capas de la app Android

| Capa | Paquete | Responsabilidad | Depende de |
| :--- | :--- | :--- | :--- |
| **View** | `MainActivity`, `ui/` | Dibujar el estado y reenviar gestos como llamadas a funciones del ViewModel. | `viewmodel/`, `shared/ui` |
| **ViewModel** | `viewmodel/` | Mantener `AndroidConnectionUiState` (fuente única de verdad de la pantalla), orquestar corrutinas y decidir qué repositorio usar (simulado o real). | `model/`, `shared/model` |
| **Model / Repository** | `model/` | Encapsular cada fuente de datos: enlace TCP, notificaciones del sistema, portapapeles, medios, emparejamiento y core nativo. | `shared/protocol`, `shared/link`, APIs de Android |
| **Core nativo** | `model/nativecore/` + `core-rust` | Tramas CRC32, DSP y PIN mediante JNI, con respaldo `DummyRustCoreBridge`. | `RustCoreBridgeContract` |

---

## 9. Patrón Arquitectónico: MVVM + Repository (Android) y su Justificación

La app Android implementa **MVVM (Model–View–ViewModel) con el patrón Repository**:

```mermaid
flowchart LR
    V["View<br/>MainActivity + Compose"] -- "eventos (onConnect, onToggle…)" --> VM["ViewModel<br/>AndroidConnectionViewModel"]
    VM -- "StateFlow&lt;UiState&gt;" --> V
    VM -- "suspend / Flow" --> R["Repositories<br/>Socket, Notificaciones, Portapapeles, Medios, Emparejamiento"]
    R --> DS["Fuentes de datos<br/>Socket TCP · NotificationListenerService · ClipboardManager · core Rust (JNI)"]
```

**Por qué MVVM + Repository y no MVC o MVP:**

| Criterio | MVC | MVP | **MVVM + Repository (elegido)** |
| :--- | :--- | :--- | :--- |
| Encaje con Compose | La Activity actúa como controlador y vista a la vez; con Compose se mezcla lógica en la UI. | El Presenter llama a la vista por interfaz (`view.showX()`), modelo imperativo opuesto a Compose. | Compose es declarativo: la vista solo **observa un estado** (`collectAsStateWithLifecycle`), exactamente lo que expone el ViewModel. |
| Ciclo de vida | El controlador muere con la Activity (rotación = pérdida de estado y de sockets). | El Presenter debe separarse/reconectarse manualmente a la vista. | `ViewModel` de Jetpack **sobrevive a cambios de configuración**; `viewModelScope` cancela las corrutinas al destruirse. El enlace TCP no se reabre al rotar. |
| Pruebas | Lógica atada a la Activity: requiere instrumentación. | Presenter probable, pero con *mocks* de la vista. | ViewModel y repositorios se prueban en la **JVM sin emulador** (`AndroidConnectionViewModelRealTest`, `AndroidSocketLinkRepositoryTest`, `NotificationListenerHubTest`). |
| Sustitución de fuentes | — | — | Cada repositorio oculta su fuente: el ViewModel alterna entre el **teléfono/PC simulados** y el **enlace real** (`notificationSource()`), y entre el core nativo y `DummyRustCoreBridge`, sin cambiar la vista. |
| Coherencia con el escritorio | — | — | El escritorio usa Ports & Adapters con un servicio que también expone `StateFlow`; ambos lados comparten modelos, protocolo y componentes desde `shared`. |

Reglas que se cumplen y verifican en revisión:
1. La vista **no** importa repositorios ni APIs de red; solo recibe `uiState` y lambdas (`viewModel::connectToDesktop`).
2. El ViewModel **no** referencia `Activity`, `Composable` ni recursos; recibe un `Context` de aplicación solo en la fábrica para construir repositorios del sistema.
3. Los repositorios exponen funciones `suspend` y `Flow`; no conocen el estado de la UI.
4. El estado es **inmutable** (`data class` + `copy`) y se actualiza atómicamente con `MutableStateFlow.update`.

---

## 10. Diagrama de Componentes de la Aplicación

```mermaid
flowchart TB
    subgraph Telefono["Teléfono Android (androidApp)"]
        direction TB
        MA["«Activity» MainActivity"]
        UI["«Compose» AndroidConnectionPanelScreen<br/>+ 5 pestañas"]
        VM["«ViewModel» AndroidConnectionViewModel"]
        subgraph Repos["«Repository»"]
            RS["AndroidSocketLinkRepository"]
            RN["AndroidSystemNotificationRepository<br/>/ AndroidNotificationBridgeRepository (simulado)"]
            RC["AndroidSystemClipboardRepository"]
            RM["AndroidMediaStreamRepository"]
            RP["AndroidPairingRepository"]
            RD["AndroidDeviceRepository (simulado)"]
        end
        NLS["«Service» UpiicsaNotificationListenerService"]
        FGS["«Service» LinkForegroundService<br/>(notificación de estado)"]
        NSD["AndroidLanDiscoveryRepository (NsdManager)"]
        DEC["AndroidDisplayDecoder (MediaCodec → SurfaceView)"]
        MED["RealMediaStreamer (H.264, Opus, PCM)"]
        VM --> NSD
        VM --> DEC
        VM --> MED
        RF["AndroidLinkForegroundRepository"]
        RPm["AndroidPermissionRepository"]
        VM --> RF --> FGS
        VM --> RPm
        HUB["NotificationListenerHub"]
        JNI["JniRustCoreBridge → libupiicsa_core_rs.so"]
        MA --> UI --> VM --> Repos
        RN --> HUB
        NLS --> HUB
        RS --> FSC
        RS --> JNI
        RM --> JNI
        RP --> JNI
    end

    subgraph Compartido["shared (KMP)"]
        FSC["FrameSocketChannel"]
        CODEC["ChannelMessageCodec + FrameReassembler"]
        THEME["UpiicsaTheme + ui/components"]
        FSC --> CODEC
    end

    subgraph PC["Ordenador (desktopApp)"]
        TCP["TcpLinkSession :47800 (loopback)"]
        ADB["AdbDeviceBridge (adb reverse)"]
        SVC["DesktopConnectionService"]
        OS["Adaptadores del S.O.<br/>(notificaciones, portapapeles, audio, cámara)"]
        TCP --> SVC --> OS
        ADB -.-> TCP
    end

    UI -.-> THEME
    FSC <== "cable USB · túnel adb reverse · tramas UpiicsaFrame" ==> TCP
    SO["Android OS<br/>(NotificationManager, ClipboardManager)"]
    NLS --- SO
    RC --- SO
```

Interfaces entre componentes:
- **View ↔ ViewModel:** `StateFlow<AndroidConnectionUiState>` (salida) y funciones públicas del ViewModel (entrada).
- **ViewModel ↔ Repositorios:** funciones `suspend` y `Flow` (`events()`, `incomingNotifications()`, `changes()`).
- **Repositorios ↔ core:** `RustCoreBridgeContract` (JNI o simulado).
- **Teléfono ↔ Ordenador:** protocolo binario de §5 sobre TCP; en el cable USB, `adb reverse tcp:47800 tcp:47800`.
