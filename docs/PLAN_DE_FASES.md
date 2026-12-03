# Plan de Ejecución por Fases y Estado de Cumplimiento — UPIICSA-Connect

Este documento controla el avance real del proyecto **UPIICSA-Connect**, detalla los entregables de cada fase y establece el porcentaje verificado de cumplimiento. Toda modificación al código fuente o a los contratos debe reflejarse aquí conforme a [`CONTRIBUTING.md`](../CONTRIBUTING.md).

> **Última actualización:** 2026-12-03 — intervención **IA-016** (primera campaña con teléfono físico: 34 casos, 17 bugs corregidos; ver [`PRUEBAS_DISPOSITIVO.md`](PRUEBAS_DISPOSITIVO.md) y [`BUGS.md`](BUGS.md)). Antes: IA-014 e **IA-015** (documentación por tema; código completo de todo lo viable sin hardware: Wi-Fi cifrado, códecs, monitor por espejo y empaquetado; ver [`docs/README.md`](README.md) y [`BITACORA_IA.md`](BITACORA_IA.md)). Primera liberación: **`v0.1.0-alpha`** (ver [`CHANGELOG.md`](../CHANGELOG.md)).

---

## Resumen Ejecutivo del Estado Actual

| Fase | Nombre de la Fase | Estado | Cumplimiento |
| :--- | :--- | :--- | :---: |
| **Fase 1** | Cimientos, Gobernanza, Arquitectura Base, Tema UPIICSA y Contratos | **Completada** | **100%** |
| **Fase 2** | Core Nativo Rust (Transporte Priorizado, Framing CRC32, Protocolo y DSP *Music Mode*) | **Completada (Core 0.3.0 con JNA/JNI; protocolo v2 completo; H.264 por hardware en Android y Opus con `MediaCodec`/`libopus`)** | **100%** |
| **Fase 3** | Conectividad Real USB (AOAv2/ADB) y Fallback Inalámbrico (Wi-Fi/Bluetooth) | **En Progreso (USB con `adb reverse` y Wi-Fi LAN con DNS-SD o IP manual, canal cifrado AES-256-GCM tras ECDH + SAS, confirmación del PIN y reconexión automática; **probado con teléfono físico**; pendientes por hardware: Bluetooth, AOAv2 e identidad en Keystore)** | **94%** |
| **Fase 4** | Resolución de Notificaciones y Portapapeles Bidireccional | **Código completo (portapapeles y notificaciones reales en GNU/Linux, Windows y Android; botones de resolución en D-Bus y en los toasts de Windows; validación en dispositivo pendiente en la lista de verificación)** | **100%** |
| **Fase 5** | Music Mode y Cámara/Micrófono Virtual para Videollamadas | **En Progreso (captura real en Android con H.264, Opus y corrección de giro; cámara y micrófono virtuales en GNU/Linux; pendiente por controladores: dispositivos virtuales en Windows)** | **90%** |
| **Fase 6** | Monitor Secundario (Tablet/Android), Pruebas Integrales E2E y Empaquetado | **En Progreso (monitor por espejo con H.264 y retorno táctil en X11 y Windows; APK con R8; AppImage con actualización delta; revisión de seguridad y script E2E; pendientes por controladores/certificados/hardware: pantalla extendida EVDI/IddCx, Wayland, firma del `.msi` y E2E ejecutadas)** | **80%** |

**Avance Global (promedio simple de las 6 fases):** **94%** (antes 93%; IA-016 cerró la prueba con teléfono físico de la Fase 3). El 7% restante corresponde solo a entregables que requieren hardware, controladores o certificados (ver «Pendiente por hardware, controladores o certificados»).

---

## Desglose Detallado por Fase

### Fase 1: Cimientos, Gobernanza, Arquitectura Base, Tema UPIICSA y Contratos — **100% Completada**
- [x] Creación de `LICENSE` sin licencia pública (todos los derechos reservados al equipo desarrollador).
- [x] Creación de `CONTRIBUTING.md` con reglas obligatorias para IAs, prohibición de autoría no autorizada, idioma español obligatorio en commits y reglas estrictas de comentarios.
- [x] Estructura modular Kotlin Multiplatform (`settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `shared`, `desktopApp`, `androidApp`).
- [x] Esquema de colores institucional **UPIICSA - IPN** (`UpiicsaTheme.kt`) con adaptabilidad Light / Dark según preferencia del sistema o selección manual.
- [x] Definición de arquitectura **Ports & Adapters** sin Clases Dios en `desktopApp` (separación de 5 adaptadores independientes para GNU/Linux y 5 para Windows).
- [x] Definición de arquitectura **MVVM** estricta en `androidApp` (`model/`, `viewmodel/`, `ui/`).
- [x] Documentación de capas e infraestructura (`docs/ARQUITECTURA_Y_CAPAS.md`) y catálogo de contratos dummy (`docs/CONTRATOS_DUMMY.md`).
- [x] Creación de bitácora obligatoria de auditoría para intervenciones de IA (`docs/BITACORA_IA.md`).
- [x] *(IA-006)* Gradle Wrapper 8.10.2 versionado (`gradlew`, `gradlew.bat`) y script de entorno GNU/Linux (`scripts/setup-cloud-env.sh`).
- [x] *(IA-006)* Sistema visual ampliado: tipografía, formas, colores semánticos y biblioteca de componentes Compose compartidos (`shared/.../ui/components/`).
- [x] *(IA-014)* Documentación técnica por tema en `docs/` (índice en `docs/README.md`), historial de commits generado por script y auditoría del código generado con IA; accesibilidad de los componentes compartidos (interruptores, PIN, medidores y región viva de estado).

### Fase 2: Core Nativo Rust (Señales y Conectividad) — **100% Completada**
- [x] Crate `core-rust` sin dependencias externas (`std`) para compilación determinista y segura.
- [x] Multiplexor de transporte (`transport.rs`) con regla de prioridad: **Cable USB (Opción 1)** sobre **Wi-Fi / Bluetooth (Opción 2)**.
- [x] Empaquetado binario `UpiicsaFrame` con verificación de integridad CRC32 para los canales de servicio.
- [x] Procesador DSP (`signal_dsp.rs`) para normalización de ganancia y empaquetado de buffers PCM en *Music Mode* y encabezados de baja latencia para cámara/micrófono y pantalla.
- [x] Interfaz C-ABI (`ffi_bridge.rs`) probada con `cargo test`.
- [x] *(IA-006)* Canal `SessionControl`, errores tipados `WireFrameError` con códigos FFI estables y límite de 4 MiB por carga útil (protección contra reservas abusivas).
- [x] *(IA-006)* Protocolo de mensajes tipados (`protocol.rs`) compatible byte a byte con `ChannelMessageCodec` de Kotlin (vectores compartidos).
- [x] *(IA-006)* Nuevas funciones FFI: `upiicsa_core_version`, `upiicsa_encode_frame`, `upiicsa_validate_wire_frame`, `upiicsa_derive_pairing_pin` (crate 0.2.0).
- [x] *(IA-006)* Artefacto `.so` / `.dll` cargado en tiempo de ejecución desde JVM Desktop vía **JNA** (`JnaRustCoreBridge`), con prueba de paridad contra la simulación Kotlin.
- [x] *(IA-006)* Pruebas: 24 pruebas unitarias en Rust, `clippy -D warnings` y `rustfmt` sin observaciones.
- [x] *(IA-007)* Binding **JNI** en Android: `core-rust/src/jni_bridge.rs` (solo `target_os = "android"`, crate `jni` 0.21) + `JniRustCoreBridge` / `AndroidNativeCoreLoader`; `cargo ndk` (arm64-v8a, armeabi-v7a, x86, x86_64) integrado en Gradle con `-Pupiicsa.buildRustCore=true` y verificación automática de símbolos (`scripts/verificar-simbolos-jni.sh`). Crate 0.3.0.
- [x] *(IA-007)* El binario del core se empaqueta en los instaladores de escritorio (`appResources`) y `NativeCoreLoader` lo localiza en `compose.application.resources.dir`.
- [x] *(IA-015)* Compresión H.264 por hardware (`MediaCodec` AVC desde Camera2, SPS/PPS en cada cuadro clave) y Opus (`MediaCodec` en Android 10+, `libopus` vía JNA en escritorio) negociados con `CodecSupport`; PCM y JPEG como respaldo. *(Redefinido: el códec vive en las plataformas, no embebido en el core, para conservar el core sin dependencias.)*

### Fase 3: Conectividad Real USB y Wi-Fi / Bluetooth — **94% Completada**
- [x] Contrato `DeviceTransportOutboundPort` y adaptador `MultiChannelTransportAdapter` con fallback automático.
- [x] Contrato de emparejamiento bidireccional (`DESKTOP_TO_MOBILE` y `MOBILE_TO_DESKTOP`) en modelos compartidos y UIs de control.
- [x] *(IA-006)* `FrameStreamDecoder` (Rust): reensamblado de tramas desde lecturas parciales con resincronización ante basura o corrupción.
- [x] *(IA-006)* `LinkSupervisor` (Rust): conmutación USB -> Wi-Fi -> Bluetooth por latidos vencidos y regreso al medio prioritario con histéresis.
- [x] *(IA-006)* Mensaje `HandshakeHello` y PIN de emparejamiento de 6 dígitos mostrado en escritorio y Android (**derivación dummy no criptográfica**).
- [x] *(IA-006)* El transporte de escritorio serializa cada carga útil como `UpiicsaFrame` real mediante el core (validación en bucle local).
- [x] *(IA-008)* Enlace real por cable USB con `adb reverse tcp:47800`: servidor TCP de escritorio **solo en loopback** (`TcpLinkSession`, `TcpLinkTransportAdapter`, `AdbDeviceBridge`) y cliente Android (`AndroidSocketLinkRepository`), seleccionable con `-Dupiicsa.enlace=real` / `UPIICSA_ENLACE=real` y el interruptor "Enlace real por cable USB" en Android.
- [x] *(IA-008)* Canal compartido `FrameSocketChannel` (conjunto `jvmCommonMain`, mismo código en escritorio y Android) y `FrameReassembler` (paridad Kotlin de `FrameStreamDecoder` con los mismos casos de prueba).
- [x] *(IA-008)* Prueba E2E en bucle local JVM (`TcpLinkLoopbackTest`): saludo + PIN, latidos con latencia, notificación entrante, respuesta, portapapeles en ambos sentidos y cierre; pruebas JVM del repositorio Android sin emulador.
- [x] *(IA-010)* Interruptor «Enlace real por cable USB» en Ajustes del escritorio, guardado en la configuración del usuario (la variable `UPIICSA_ENLACE` sigue teniendo prioridad).
- [x] *(IA-016)* Prueba manual con teléfono físico (Samsung A30, Android 11) por `adb reverse` sobre ADB inalámbrico y por Wi-Fi con IP manual entre subredes; conexión manual por IP agregada porque el multicast no cruza firewalls (B-06).
- [ ] `USB Accessory (AOAv2)` en Android como alternativa a ADB.
- [x] *(IA-014)* Emparejamiento criptográfico por comparación numérica: claves ECDH P-256 efímeras por sesión, **compromiso** SHA-256 del teléfono antes de conocer la clave del ordenador y código SAS de 6 dígitos con HMAC-SHA256 del secreto y la transcripción (`PairingHandshake`, mensajes `0x51`/`0x52` en Rust y Kotlin). El PIN CRC32 queda como provisional y se reemplaza al verificar; una clave que no coincide con su compromiso cierra el enlace. Pruebas: intercambio honesto, intermediario con claves propias (códigos distintos), clave cambiada (rechazo) y E2E en bucle local.
- [x] *(IA-015)* Wi-Fi LAN: escucha opcional del escritorio en `0.0.0.0:47801` (interruptor en Ajustes, apagado por omisión), anuncio DNS-SD `_upiicsa._tcp` con JmDNS y descubrimiento en Android con `NsdManager`.
- [x] *(IA-015)* Canal cifrado AES-256-GCM con claves por sentido derivadas por HKDF del secreto ECDH verificado (mensaje `Sealed`, contador como nonce, canal como dato asociado); confirmación del PIN en ambos equipos (`PairingConfirm`) obligatoria por Wi-Fi antes de cualquier dato del usuario. *(Redefinido: sustituye a mTLS; misma propiedad de autenticidad y confidencialidad sin gestionar certificados.)*
- [ ] Identidad por instalación en Android Keystore para recordar equipos de confianza (hoy se empareja y confirma en cada sesión).
- [ ] Canal de respaldo Bluetooth RFCOMM / L2CAP para control y notificaciones sin red Wi-Fi.
- [x] *(IA-008)* Reensamblado de flujo y vigilancia de latidos (umbral de 3 s de `LinkSupervisorConfig`) integrados en los adaptadores reales; el cierre del enlace emite `PhoneEvent.LinkClosed` y finaliza la sesión.
- [x] *(IA-015)* Reconexión automática USB → Wi-Fi: si cae el cable y el Wi-Fi está permitido, el escritorio espera la reconexión por la red local y Android reconecta solo con el ordenador descubierto (nuevo emparejamiento y confirmación del PIN).
- [x] *(IA-010)* Versión de protocolo en `HandshakeHello` (`PROTOCOL_VERSION = 1` en Rust y Kotlin, vector binario compartido): si el otro extremo usa otra versión, el escritorio y Android cierran el enlace con un motivo legible.

### Fase 4: Notificaciones Resolvibles y Portapapeles — **100% Completada (código)**
- [x] Modelos `PhoneNotificationItem` y `NotificationResolutionAction` (Responder en línea, Marcar como leído, Descartar).
- [x] Casos de uso en `DesktopConnectionService` y bandeja interactiva en el panel de escritorio.
- [x] Repositorio `AndroidNotificationBridgeRepository` y ViewModel `AndroidConnectionViewModel`.
- [x] Adaptadores separados `LinuxFreedesktopNotificationAdapter` / `WindowsWinRtNotificationAdapter` y `LinuxClipboardAdapter` / `WindowsWin32ClipboardAdapter`.
- [x] *(IA-006)* Flujo de eventos entrantes del teléfono (`PhoneEventStreamOutboundPort`) procesado por el servicio respetando los interruptores de espejo y sincronización.
- [x] *(IA-006)* Resoluciones y portapapeles viajan codificados con `ChannelMessageCodec` (sin cadenas `"REPLY|id|texto"` vulnerables a separadores).
- [x] *(IA-006)* Pantallas dedicadas de Avisos y Portapapeles (historial por origen) en escritorio y Android.
- [x] *(IA-008)* Mensaje de protocolo `NotificationPosted` (`0x13`, canal 1) en Rust y Kotlin con vector binario compartido: las notificaciones del teléfono, las respuestas y el portapapeles viajan por el enlace real.
- [x] *(IA-009)* Publicación real en el escritorio: `org.freedesktop.Notifications` por D-Bus con `gdbus` (GNU/Linux) y toasts `Windows.UI.Notifications` con PowerShell (Windows); la notificación se reemplaza si llega de nuevo y se retira al resolverla desde la PC. El contenido del teléfono viaja escapado y sin shell.
- [x] *(IA-014)* GNU/Linux: botones **Marcar como leída** y **Descartar** (y **Responder** en línea en KDE Plasma, extensión `inline-reply`) dentro de la notificación del sistema; `gdbus monitor` escucha `ActionInvoked`/`NotificationReplied` y el servicio aplica la resolución solo si la notificación sigue pendiente.
- [x] *(IA-015)* Windows: botones «Responder», «Marcar como leída» y «Descartar» en los toasts mediante un proceso residente de PowerShell que recibe el evento `Activated` (`WindowsToastHostScript`). **Probado con proceso falso; falta pulsarlos en un Windows real.**
- [x] *(IA-010)* `UpiicsaNotificationListenerService` (Android): captura con filtros (app propia, persistentes, resúmenes de grupo), respuesta en línea con `RemoteInput` (incluidas acciones `WearableExtender`), «marcar como leída» semántica (Android 9+) y descarte; tarjeta para conceder el acceso a notificaciones. **Compilado, con lint y pruebas JVM; sin probar en dispositivo.**
- [x] *(IA-009)* Portapapeles real del escritorio: `wl-clipboard` (Wayland), `xclip`/`xsel` (X11) o AWT como respaldo en GNU/Linux; `user32.dll` vía JNA en Windows. Vigilancia cada 1 s que envía al teléfono lo copiado en la PC durante la sesión (sin reenviar lo copiado antes de conectar ni lo recibido del teléfono).
- [x] *(IA-010)* `ClipboardManager` real en Android con el enlace real: el texto de la PC se copia al teléfono y lo copiado en el teléfono (con la app en primer plano, límite de Android 10+) se envía a la PC sin eco. **Sin probar en dispositivo.**
- [x] *(IA-011)* Relectura automática del portapapeles de Android al regresar la app a primer plano (`onResume`), botón explícito **«Enviar portapapeles del teléfono»**, captura segura de `SecurityException` en `PendingIntent` y prueba de integración JVM del `AndroidConnectionViewModel` sobre socket loopback.

### Fase 5: Music Mode y Cámara/Micrófono Virtual — **90% Completada**
- [x] Flujo *Music Mode* en dominio, DSP Rust (`process_music_mode_pcm_block`), ViewModel Android y panel de escritorio.
- [x] Adaptadores segregados `LinuxPipeWireAudioSinkAdapter`, `WindowsWasapiAudioSinkAdapter`, `LinuxV4l2CameraMicAdapter` y `WindowsDirectShowCameraMicAdapter`.
- [x] *(IA-006)* `PcmJitterBuffer` (Rust): reordenamiento por secuencia, ocultamiento de pérdidas con silencio y telemetría.
- [x] *(IA-006)* Cadena continua PCM -> DSP del core -> sumidero del S.O. con medidor de nivel en vivo y control de ganancia.
- [x] *(IA-006)* Interruptores independientes de cámara, micrófono y cámara trasera con vista previa y medidor de micrófono.
- [x] *(IA-014)* Base Android para medios reales: permisos en tiempo de ejecución `CAMERA`/`RECORD_AUDIO` (con caso denegado y denegado permanentemente) y servicio en primer plano `LinkForegroundService` con notificación de estado (PIN, «Desconectar») que mantiene el enlace en segundo plano; `POST_NOTIFICATIONS` opcional en Android 13+. **Pruebas JVM; sin probar en dispositivo.**
- [x] *(IA-014)* Protocolo v2: mensajes `AudioPcmChunk` (`0x41`, PCM 16 bits 48 kHz con secuencia) y `VideoFrame` (`0x31`, JPEG) en Rust y Kotlin con vectores compartidos; `PROTOCOL_VERSION = 2`.
- [x] *(IA-014)* Captura real en Android con el enlace real: audio interno con `MediaProjection` + `AudioPlaybackCaptureConfiguration` (Android 10+; consentimiento del sistema y servicio `mediaProjection`), micrófono con `AudioRecord` y cámara frontal/trasera con Camera2 (YUV → JPEG 640×480, 15 fps). Las órdenes de Music Mode y cámara viajan en ambos sentidos sin eco. **Pruebas JVM; sin probar en dispositivo.**
- [x] *(IA-009)* Reproducción real en la tarjeta de sonido de la PC con `javax.sound.sampled` (ALSA/PipeWire en GNU/Linux, DirectSound/WASAPI en Windows) en un hilo propio con cola acotada que descarta bloques atrasados sin frenar el enlace.
- [x] *(IA-014)* GNU/Linux: cámara virtual en `v4l2loopback` alimentada por `ffmpeg` (MJPEG → YUV 4:2:0) y micrófono virtual «Microfono-UPIICSA-Connect» con `pactl` (sumidero nulo + `module-remap-source`) y `pacat`, mediante tuberías con cola acotada. **Probado con procesos falsos; falta prueba con teléfono.**
- [ ] Windows: fuente virtual MediaFoundation/DirectShow para cámara y micrófono (requiere controlador o *Frame Server*).
- [x] *(IA-015)* Corrección del giro de la cámara según la orientación del sensor (`transpose` de `ffmpeg` hacia `v4l2loopback`) y Opus para el audio por Wi-Fi.

### Fase 6: Monitor Secundario, Pruebas E2E y Empaquetado — **80% Completada**
- [x] Modelos `SecondaryDisplayConfig`, puertos `OsVirtualDisplayOutboundPort` y adaptadores `LinuxVirtualDisplayAdapter` / `WindowsIddCxDisplayAdapter`.
- [x] *(IA-006)* Pantalla de Monitor Secundario con vista previa, resolución (1280×800 / 1920×1080 / 2560×1600), tasa (30/60/90 fps) y retorno táctil; envío de cuadros por señal `DisplayVsync`.
- [x] *(IA-006)* Suite automatizada: 9 pruebas `shared` (códec y paridad con Rust), 12 pruebas de escritorio (servicio, JNA nativo, **reglas de arquitectura** y **capturas fuera de pantalla** claro/oscuro de las 7 secciones).
- [x] *(IA-006)* App Android ejecutable (`MainActivity`, manifiesto, recursos e ícono adaptable); `assembleDebug` genera el APK (verificado solo por compilación, sin emulador).
- [x] *(IA-006)* Distribuciones nativas declaradas en `desktopApp` (`.deb` y `.msi`).
- [x] *(IA-015)* Monitor secundario **por espejo** (sin controlador): el escritorio captura la pantalla o la región `UPIICSA_PANTALLA_REGION` con `ffmpeg` (`x11grab` en X11, `gdigrab` en Windows), la codifica en H.264 de baja latencia y la envía por unidades NAL (`DisplayVideoChunk`); Android la decodifica con `MediaCodec` en un `SurfaceView` a pantalla completa (modo inmersivo).
- [x] *(IA-015)* Retorno táctil: `TouchInput` normalizado → `xdotool` (X11) o `user32.dll` (Windows).
- [ ] Pantalla **extendida** real con controlador virtual (**EVDI** en Linux; **IddCx** en Windows) y captura en **Wayland** (portal PipeWire ScreenCast).
- [x] *(IA-007)* Integración continua (`.github/workflows/ci.yml`): core Rust (fmt, clippy, pruebas, clippy y símbolos JNI para Android), pruebas Kotlin en **GNU/Linux y Windows** con el binario nativo, APK debug y lint de Android.
- [x] *(IA-007)* Liberación automatizada (`.github/workflows/release.yml`) por etiqueta `v*`: `.deb`, `.AppImage`, `.tar.gz` (GNU/Linux), `.msi`, `.zip` (Windows), **APK firmado** con almacén en secretos del repositorio y `SHA256SUMS.txt`.
- [x] *(IA-007)* Íconos de instaladores (`packaging/icons/`) y entrada de escritorio GNU/Linux; pruebas de escritorio en modo `headless` (sin servidor X).
- [x] *(IA-015)* APK de liberación con R8 (`isMinifyEnabled`, `isShrinkResources`, reglas para el puente JNI): de 18,5 MB a 3 MB.
- [x] *(IA-015)* `.AppImage` con información de actualización `gh-releases-zsync` y archivo `.zsync` (actualización delta).
- [x] *(IA-015)* Revisión de seguridad documentada ([`REVISION_SEGURIDAD.md`](REVISION_SEGURIDAD.md)) y script guiado de prueba con teléfono (`scripts/prueba-e2e-dispositivo.sh`).
- [ ] Firma de código del `.msi` (requiere certificado de firma del equipo).
- [ ] Pruebas E2E entre dispositivos físicos (teléfono/tablet reales) y prueba de humo de la app Android en dispositivo.

---

## Criterios de Verificación de Cumplimiento Arquitectónico

| Verificación | Estado Actual | Evidencia |
| :--- | :---: | :--- |
| Separación Ports & Adapters en Escritorio sin Clases Dios | **Cumple** | `ArchitectureRulesTest` (6 reglas automáticas) sobre `desktopApp/src/desktopMain` |
| La UI de escritorio solo depende de puertos de entrada | **Cumple** | `ui/` usa `DesktopUseCases` vía `DesktopPanelController`; la fábrica solo se usa en `bootstrap/` |
| Separación MVVM en Android | **Cumple** | `androidApp/.../{model,viewmodel,ui}/*.kt`; la vista solo observa `StateFlow` y delega eventos |
| Prioridad USB (1ª) sobre Wi-Fi/BT (2ª) | **Cumple** | `transport.rs`, `link_supervisor.rs`, `DesktopSessionAggregate.kt` y pruebas |
| Tema UPIICSA-IPN Light y Dark adaptable | **Cumple** | `UpiicsaTheme.kt` + capturas `desktopApp/build/screenshots/*-{light,dark}.png` |
| Comentarios en español solo por clase/función + etiquetas dummy/técnicas | **Cumple** | Auditoría automatizada de declaraciones sin bloque doc y de comentarios en línea (IA-006) |
| Pruebas unitarias del core Rust (`cargo test`) | **Cumple** | 24 pruebas, `cargo clippy --all-targets -- -D warnings` (anfitrión y `aarch64-linux-android`), `cargo fmt --check` |
| Pruebas Kotlin (`./gradlew :shared:desktopTest :desktopApp:desktopTest`) | **Cumple** | 21 pruebas en verde |
| Compilación Android (`./gradlew :androidApp:assembleDebug`) | **Cumple** | APK debug y de liberación firmado con `libupiicsa_core_rs.so` en 4 ABI; lint sin errores; no se ejecutó en emulador ni dispositivo |
| Instaladores con core nativo | **Cumple** | `.deb`/`.AppImage` verificados localmente (binario incluido y cargado: `native=true version=0.3.0`); `.msi` verificado en el runner Windows de CI |

---

## Pendiente por Hardware, Controladores o Certificados

Por decisión del líder (2026-12-02) solo se implementó lo viable con código; lo siguiente queda pendiente con su justificación y no puede cerrarse sin recursos externos:

| Entregable | Fase | Qué se necesita | Por qué no se cierra solo con código |
| :--- | :---: | :--- | :--- |
| Bluetooth RFCOMM/L2CAP | 3 | Pila Bluetooth nativa en el escritorio (BlueZ por D-Bus o Winsock `AF_BTH`) y dos equipos con Bluetooth | La JVM no ofrece sockets Bluetooth; requiere código nativo validado con hardware. |
| USB Accessory (AOAv2) | 3 | `libusb` en el escritorio y permisos USB del sistema | Requiere controlador/acceso USB nativo y un teléfono para negociar el modo accesorio. |
| Identidad en Android Keystore y equipos de confianza | 3 | Validación en dispositivo (Keystore depende del hardware seguro) | Hoy se empareja en cada sesión; recordar equipos requiere persistencia que se validará con el teléfono. |
| Pantalla extendida real | 6 | Controlador **EVDI** (GNU/Linux) o **IddCx** (Windows) | Windows y Linux solo crean monitores virtuales con un controlador de kernel/usuario firmado. |
| Captura en Wayland | 6 | Portal `org.freedesktop.portal.ScreenCast` + PipeWire | Requiere consentimiento interactivo del compositor y GStreamer/PipeWire; se valida en un escritorio Wayland real. |
| Cámara y micrófono virtuales en Windows | 5 | Controlador o *Frame Server* de MediaFoundation y micrófono virtual | Windows no permite crear dispositivos de captura sin un controlador firmado. |
| Firma de código del `.msi` | 6 | Certificado de firma de código del equipo | Es un secreto que debe adquirirse y guardarse en GitHub Secrets. |
| Pruebas E2E en dispositivos | 3–6 | Teléfono/tablet físicos | Ver «Lista de verificación con dispositivo físico» y `scripts/prueba-e2e-dispositivo.sh`. |

## Requisitos de Documentación

Los 24 temas de documentación solicitados por el líder del proyecto (2026-12-02) se mapean a su documento en [`docs/README.md`](README.md). Por decisión del líder, lo que el plan de fases no contempla se documenta como **No aplica** con justificación, sin implementarse: base de datos local (Room), DataStore en Android, backend remoto, multimedia en la nube y cola de sincronización Pendiente/Sincronizado (ver [`DATOS_PERSISTENCIA_Y_SINCRONIZACION.md`](DATOS_PERSISTENCIA_Y_SINCRONIZACION.md)).

## Lista de Verificación con Dispositivo Físico

Pendiente para la sesión con teléfono conectado (no se usa emulador):

- [x] *(IA-016 ✓)*  Instalar el APK debug (`adb install -r`) y abrir la app sin fallas (`adb logcat`).
- [x] *(IA-016 ✓, por ADB inalámbrico)*  Enlace real por USB: `adb reverse`, **Conectar** en ambos equipos, PIN **verificado (ECDH)** igual en ambos, latidos y desconexión.
- [x] *(IA-016 ✓ salvo respuesta en línea: sin app con `RemoteInput`)*  Acceso a notificaciones: caso denegado (tarjeta y botón) y concedido (espejo, respuesta en línea, marcar leída, descartar desde la PC).
- [x] *(IA-016 ✓)*  Portapapeles en ambos sentidos, relectura al volver a primer plano y botón «Enviar portapapeles del teléfono».
- [x] *(IA-016 ✓ cámara/micrófono; notificaciones de Android 13+ no aplica en Android 11)*  Permisos: conceder, negar una vez, negar permanentemente (tarjeta y «Abrir ajustes de la app») para cámara/micrófono y notificaciones (Android 13+).
- [x] *(IA-016 ✓)*  Notificación de estado: aparece al conectar, muestra el PIN, «Desconectar» cierra el enlace y el enlace sobrevive con la app en segundo plano.
- [x] *(IA-016 ✓ audio y micrófono virtual en PipeWire; cámara H.264 en `/dev/videoN` pendiente: sin `v4l2loopback`)* Music Mode real: consentimiento «Iniciar grabación», audio de una app de música audible en la PC; cámara frontal/trasera visible en `/dev/videoN` (OBS, Meet) y micrófono «Microfono-UPIICSA-Connect» en GNU/Linux (`sudo modprobe v4l2loopback`, `ffmpeg`, `pactl`, `pacat`).
- [x] *(IA-016 ✓ con IP manual; DNS-SD no cruza subredes)*  Wi-Fi: permitir el Wi-Fi en Ajustes del escritorio, ver el ordenador en la lista del teléfono, confirmar el PIN en ambos y comprobar que los datos solo fluyen después; desconectar el cable con el Wi-Fi permitido y verificar la reconexión automática.
- [ ] Códecs: cámara en H.264 con la imagen derecha en `/dev/videoN`; audio por Wi-Fi en Opus (con `libopus0` en el escritorio).
- [x] *(IA-016 ✓ en X11)*  Monitor secundario: activar en la tablet, ver la pantalla del ordenador a pantalla completa y mover/hacer clic con el dedo (X11 con `ffmpeg` y `xdotool`, o Windows con `ffmpeg`).
- [ ] Windows: botones de los toasts (responder, marcar como leída, descartar).
- [ ] APK de liberación con R8: instalarlo firmado y repetir la prueba de humo (el puente JNI debe cargar el core).
- [ ] Accesibilidad con TalkBack y *Accessibility Scanner* en las 5 pestañas.
- [ ] Capturas de cada vista en claro y oscuro en `docs/capturas/android/` y comentarios en `UI_NAVEGACION_Y_ACCESIBILIDAD.md` §5.2.

## Hoja de Ruta de Pendientes por Versión

Ordena los entregables aún sin marcar (`[ ]`) en versiones incrementales. Cada versión se libera con una etiqueta `vX.Y.Z[-alpha|-beta]` sobre `dev` (ver `.github/workflows/release.yml`). Los simuladores (`DummyPhoneEventStreamAdapter`, repositorios Android) se conservan como modo por omisión hasta que el reemplazo real se verifique.

| Versión | Fase(s) | Entregables | Puertos / Adaptadores / Repositorios afectados | Criterio de verificación |
| :--- | :--- | :--- | :--- | :--- |
| **v0.1.0-alpha** *(liberada en IA-007)* | 2, 6 | Binding JNI en Android, core nativo empaquetado, CI y liberación automatizada multiplataforma, APK firmado. | `JniRustCoreBridge`, `NativeCoreLoader`, `desktopApp/build.gradle.kts`, `.github/workflows/*` | CI en verde; artefactos publicados con `SHA256SUMS.txt`. |
| **v0.2.0** *(código completo en IA-008 e IA-010; falta la prueba con teléfono físico)* | 3 | Enlace real por TCP: servidor en escritorio, túnel USB con `adb reverse`, cliente en Android; reensamblado y latidos *(hecho)*; saludo con versión de protocolo *(hecho en IA-010)*; prueba con teléfono físico *(pendiente)*. El descubrimiento mDNS/NSD en LAN se mueve a v0.4.0 para no exponer el puerto sin mTLS. | `DeviceTransportOutboundPort` (nuevo `TcpLinkServerAdapter`, `AdbReverseTunnelAdapter`), `PhoneEventStreamOutboundPort` (`SocketPhoneEventStreamAdapter`), `AndroidDeviceRepository` (+ `AndroidSocketLinkRepository`) | Prueba E2E en bucle local JVM (escritorio + cliente que actúa como teléfono): saludo, PIN, latidos, notificación, respuesta, portapapeles y desconexión; prueba manual con teléfono físico por USB. |
| **v0.3.0** *(escritorio en IA-009, Android en IA-010; falta validar en dispositivo)* | 4 | Portapapeles real (`wl-clipboard`/`xclip`, Win32 vía JNA, `ClipboardManager`) y notificaciones reales (D-Bus `org.freedesktop.Notifications`, toasts WinRT, `NotificationListenerService` + `RemoteInput`/`PendingIntent`). | `OsClipboardOutboundPort`, `OsNotificationOutboundPort` (adaptadores Linux y Windows), `AndroidNotificationBridgeRepository` | Pruebas con ejecutor de procesos simulado; viaje de ida y vuelta real del portapapeles en GNU/Linux y en el runner Windows; validación manual en dispositivo físico. |
| **v0.4.0** *(código completo salvo Bluetooth y Keystore — IA-014/IA-015)* | 3 (seguridad) | Emparejamiento ECDH + SAS *(hecho)*, canal cifrado AES-256-GCM en lugar de mTLS *(hecho)*, Wi-Fi LAN con DNS-SD y reconexión *(hecho)*, identificador en Android Keystore y Bluetooth *(pendientes por hardware)*. | `pairing.rs`, `RustCoreBridgeContract`, `AndroidPairingRepository`, adaptadores de transporte | Vectores de prueba del intercambio en Rust y Kotlin; rechazo de pares no emparejados; prueba manual Bluetooth con dispositivo. |
| **v0.5.0** *(código completo salvo Windows — IA-009/IA-014/IA-015)* | 5 | *Music Mode* real (`AudioPlaybackCaptureConfiguration` en Android; reproducción PipeWire/`javax.sound` y WASAPI en escritorio), códec Opus, cámara/micrófono virtual (`v4l2loopback` + nodo PipeWire; fuente virtual MediaFoundation). | `OsAudioSinkOutboundPort`, `OsVirtualCameraMicOutboundPort`, `AndroidMediaStreamRepository`, `signal_dsp.rs` | Reproducción audible del tono del simulador; latencia medida con `PcmJitterBuffer`; dispositivo `/dev/video*` visible en GNU/Linux. |
| **v0.6.0** *(espejo hecho en IA-015; extendido pendiente)* | 6 | Monitor secundario por espejo con H.264 y retorno táctil *(hecho)*; pantalla extendida EVDI/IddCx y Wayland *(pendientes por controladores)*. | `OsVirtualDisplayOutboundPort`, `AndroidMediaStreamRepository` | Cuadros a 60 fps en tablet física; latencia extremo a extremo < 50 ms por USB. |
| **v1.0.0** *(R8, AppImage delta y revisión de seguridad hechos en IA-015)* | 6 | Pruebas E2E con dispositivos físicos *(pendiente)*, R8 *(hecho)*, firma de código del `.msi` *(pendiente: certificado)*, `.AppImage` con actualización delta *(hecho)* y revisión de seguridad *(hecha)*. | Todos | Lista de verificación E2E firmada por el equipo; liberación estable (no *pre-release*). |
