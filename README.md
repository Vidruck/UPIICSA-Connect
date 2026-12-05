# UPIICSA-Connect

Plataforma multiplataforma de convergencia y continuidad entre equipos de escritorio (**Windows** y **GNU/Linux**) y dispositivos **Android** (`minSdk 26` / `targetSdk 34`), diseñada bajo la identidad visual institucional de la **UPIICSA - IPN** con soporte adaptable para **Modo Claro (Light)** y **Modo Oscuro (Dark)**.

> **Aviso Legal:** Todos los derechos reservados al equipo desarrollador. Consulte [`LICENSE`](LICENSE).  
> **Reglas de Contribución:** Consulte [`CONTRIBUTING.md`](CONTRIBUTING.md) antes de realizar cambios o commits.

---

## Capacidades Principales

1. **Panel Bidireccional de Conexión y Opciones:**
   - Conexión iniciada desde el **Ordenador hacia el Móvil** y desde el **Móvil hacia el Ordenador**.
   - Prioridad de transporte determinista:
     1. **Cable USB** (primera opción: mayor ancho de banda y menor latencia vía ADB/AOAv2).
     2. **Wi-Fi LAN / Bluetooth** (segunda opción inalámbrica).
2. **Resolución Remota de Notificaciones:**
   - Espejo de notificaciones del teléfono hacia el escritorio y **resolución directa desde el ordenador** (respuesta rápida en línea vía `RemoteInput`, marcado como leído y descarte) para evitar distracciones y pérdida de flujo de trabajo.
3. **Portapapeles Compartido Bidireccional:**
   - Sincronización inmediata de texto entre PC y Android.
4. **Monitor Secundario:**
   - Permite utilizar un dispositivo Android (por ejemplo, una tablet) como pantalla extendida o secundaria de una PC Windows o GNU/Linux.
5. **Cámara y Micrófono Remotos para Videollamadas:**
   - Convierte la cámara y micrófono del teléfono en webcam y entrada de audio virtual del portátil por cable USB o red inalámbrica.
6. **Music Mode (Audio Offload hacia la PC):**
   - Transmite el flujo de audio del teléfono directamente a la tarjeta de sonido de la PC para aprovechar mejores altavoces o amplificación sin consumir RAM/CPU del ordenador en navegadores o reproductores pesados.

---

## Stack Tecnológico y Arquitectura

- **Core de Señales y Transporte (`core-rust/`):** Implementado en **Rust** (`std`) para procesamiento DSP de baja latencia (*Music Mode*, micrófono, video), empaquetado binario con verificación CRC32 y multiplexing de transporte con prioridad `USB -> Wi-Fi / Bluetooth`, expuesto mediante interfaz FFI (`extern "C"`) para Kotlin Multiplatform.
- **Módulo Compartido (`shared/`):** **Kotlin Multiplatform** con modelos de dominio, códec del protocolo binario, contratos hacia el core Rust, tema oficial **UPIICSA - IPN** (Verde `#006341`, Oro `#F2A900`, Guinda `#6C1D45`) adaptable a Light/Dark y biblioteca de componentes visuales compartidos.
- **Escritorio Windows y GNU/Linux (`desktopApp/`):** Arquitectura **Ports & Adapters (Hexagonal)** con **adaptadores estrictamente segregados por S.O. y por servicio** (evitando Clases Dios), panel con 7 secciones y carga del core Rust vía **JNA**.
- **Móvil Android (`androidApp/`):** Arquitectura **MVVM** (`Model` -> `ViewModel` con `StateFlow` -> `View` en Compose).

---

## Documentación Técnica y Seguimiento

- [`docs/README.md`](docs/README.md) — **Índice de la documentación técnica por tema** (plataforma, ciclo de vida, arquitectura, navegación, accesibilidad, permisos, datos, seguridad, historial y auditoría IA).
- [`docs/PLAN_DE_FASES.md`](docs/PLAN_DE_FASES.md) — Plan maestro por fases y grado real de cumplimiento actual.
- [`docs/ARQUITECTURA_Y_CAPAS.md`](docs/ARQUITECTURA_Y_CAPAS.md) — Diagramas y especificación de capas, infraestructura y puertos/adaptadores.
- [`docs/CONTRATOS_DUMMY.md`](docs/CONTRATOS_DUMMY.md) — Inventario explícito de contratos dummy y datos hardcodeados para pruebas.
- [`docs/STACK_E_INSTALACION_WINDOWS.md`](docs/STACK_E_INSTALACION_WINDOWS.md) — Stack técnico requerido, manual de instalación en Windows 10/11 y prevención de errores.
- [`docs/BITACORA_IA.md`](docs/BITACORA_IA.md) — Bitácora obligatoria de auditoría para toda intervención de Inteligencia Artificial.
- [`docs/PRUEBAS_DISPOSITIVO.md`](docs/PRUEBAS_DISPOSITIVO.md) y [`docs/BUGS.md`](docs/BUGS.md) — Pruebas con teléfono físico y registro de bugs.
- [`CHANGELOG.md`](CHANGELOG.md) — Registro de cambios y notas de cada liberación.

---

## Descargas e Instalación

Las versiones compiladas se publican en la sección [*Releases*](https://github.com/Vidruck/UPIICSA-Connect/releases) del repositorio. La versión actual es **`v1.0.1`** (estable, probada con dispositivo físico; ver [`CHANGELOG.md`](CHANGELOG.md)).

| Plataforma | Artefacto | Instalación |
| :--- | :--- | :--- |
| Debian / Ubuntu | `.deb` | `sudo apt install ./UPIICSA-Connect-<versión>-linux-amd64.deb` |
| Cualquier GNU/Linux | `.AppImage` o `.tar.gz` | `chmod +x UPIICSA-Connect-<versión>-x86_64.AppImage && ./UPIICSA-Connect-<versión>-x86_64.AppImage` |
| Windows 10/11 | `.msi` o `.zip` | Ejecutar el `.msi` (instalación por usuario) o extraer el `.zip` y abrir `UPIICSA-Connect.exe`. |
| Android 8.0+ | `.apk` firmado | Copiar al teléfono e instalar permitiendo orígenes desconocidos. |

Verifique la integridad con `sha256sum -c SHA256SUMS.txt`.

### Proceso de Liberación

1. Integrar los cambios en `dev` mediante Pull Request (la CI de `.github/workflows/ci.yml` debe estar en verde).
2. Actualizar `CHANGELOG.md` con una sección `## [X.Y.Z]` y las versiones de `desktopApp/build.gradle.kts` y `androidApp/build.gradle.kts`.
3. Crear y empujar una etiqueta firmada sobre `dev`: `git tag -s vX.Y.Z -m "..." && git push origin vX.Y.Z`.
4. `.github/workflows/release.yml` compila en GNU/Linux, Windows y Android, firma el APK con los secretos `UPIICSA_*` del repositorio y publica la liberación (las etiquetas con sufijo `-alpha`/`-beta` se marcan como *pre-release*).

Sin publicar, el mismo flujo compila todos los artefactos en cada Pull Request que modifique el empaquetado (`packaging/`, `build.gradle.kts` de las apps, `core-rust/Cargo.toml` o el propio flujo) y puede ejecutarse manualmente desde la pestaña *Actions* una vez que esté en la rama por omisión.

## Enlace Real por Cable USB y Wi-Fi LAN

Por omisión ambas apps inician con el **enlace real** activo (con tarjetas guía cuando aún no hay un equipo conectado y un botón/interruptor para cambiar al modo simulado de demostración sin hardware):

1. Active la **depuración USB** en el teléfono, conéctelo por cable y autorice el equipo (`adb devices` debe mostrarlo como `device`).
2. En el escritorio, el modo real ya viene activo (la preferencia se guarda en `~/.config/upiicsa-connect/ajustes.properties` o `%APPDATA%\UPIICSA-Connect\ajustes.properties`). Para forzar el modo simulado o real en una ejecución puede usar `UPIICSA_ENLACE=simulado|real` o `-Dupiicsa.enlace=simulado|real`, que tienen prioridad sobre Ajustes.
3. En el escritorio pulse **Buscar** y **Conectar** sobre el teléfono detectado: se crea el túnel `adb reverse tcp:47800 tcp:47800` y el servidor espera 30 s.
4. En Android pulse **Conectar**. Ambos equipos muestran el mismo PIN.
5. Para espejar las notificaciones reales, en la pestaña **Avisos** pulse **Abrir ajustes de acceso** y conceda el «Acceso a notificaciones» a UPIICSA-Connect.

El servidor USB escucha únicamente en `127.0.0.1`. Tras el emparejamiento ECDH ambos equipos muestran un PIN **verificado**, intercambian su prueba de identidad persistente EC P-256 (`AndroidKeyStore` / `identidad.properties`) y cifran el canal con AES-256-GCM; la primera vez pulse **El PIN coincide** en ambos para guardar el equipo como dispositivo de confianza y automatizar las siguientes reconexiones.

**Wi-Fi (opcional):** en el escritorio active **Ajustes → Permitir conexión por Wi-Fi** y reinicie. El teléfono encuentra el ordenador en la misma red (DNS-SD) y lo muestra en la pestaña Enlace; si están en subredes distintas o la red bloquea el multicast, use **Conectar por Wi-Fi con la IP** (puerto TCP 47801) y pulse **Conectar** en el escritorio sobre «Teléfono por Wi-Fi»; por Wi-Fi no circula ningún dato hasta confirmar el PIN en ambos equipos. Si se desconecta el cable con el Wi-Fi permitido, la sesión se reconecta sola por la red.

**Monitor secundario (espejo):** con `ffmpeg` (y `xdotool` en GNU/Linux X11) active **Usar como pantalla extendida** en la tablet: verá la pantalla del ordenador a pantalla completa y podrá mover y hacer clic con el dedo. Para compartir un solo monitor use `UPIICSA_PANTALLA_REGION=1920x1080+1920+0`. En Wayland aún no está disponible.

**Audio Opus por Wi-Fi:** instale `libopus0` (GNU/Linux) para recibir audio comprimido; sin ella se usa PCM.

Con el enlace real, el escritorio usa además el portapapeles y las notificaciones del sistema:

- **GNU/Linux:** instale `wl-clipboard` (Wayland) o `xclip`/`xsel` (X11) para el portapapeles; sin ellos se usa el de AWT. Las notificaciones requieren `gdbus` (paquete `libglib2.0-bin`) y un demonio de notificaciones (GNOME, KDE, etc.).
- **Windows:** portapapeles por `user32.dll`; las notificaciones aparecen como toasts de *Windows PowerShell*.

*Music Mode* reproduce el audio en la salida predeterminada de la PC (en GNU/Linux con `pacat`, incluido en PipeWire/PulseAudio); con el enlace real el audio proviene de las apps del teléfono (Android 10+).

**Cámara y micrófono del teléfono en GNU/Linux:** instale `v4l2loopback` (`sudo modprobe v4l2loopback exclusive_caps=1 card_label=UPIICSA`), `ffmpeg` y las utilidades de PulseAudio/PipeWire (`pactl`, `pacat`). La cámara aparece como dispositivo `/dev/videoN` y el micrófono como «Microfono-UPIICSA-Connect». En Windows aún no hay dispositivos virtuales.

## Compilación, Ejecución y Pruebas

El repositorio incluye el **Gradle Wrapper 8.10.2**. Requisitos: JDK 17, Android SDK 34 (para configurar los módulos KMP) y Rust estable. En GNU/Linux puede prepararse todo con [`scripts/setup-cloud-env.sh`](scripts/setup-cloud-env.sh); en Windows consulte [`docs/STACK_E_INSTALACION_WINDOWS.md`](docs/STACK_E_INSTALACION_WINDOWS.md).

```bash
# Core nativo Rust (24 pruebas; sin dependencias externas en escritorio)
cargo test --manifest-path core-rust/Cargo.toml

# Compilar el core como biblioteca compartida y ejecutar el escritorio (lo carga vía JNA)
./gradlew :desktopApp:buildRustCore
./gradlew :desktopApp:run

# Pruebas Kotlin: códec, paridad con Rust, servicio, reglas de arquitectura y capturas de pantalla
./gradlew :shared:desktopTest :desktopApp:desktopTest

# Además prueba el portapapeles, las notificaciones y el audio reales del equipo (muestra un aviso breve)
UPIICSA_PRUEBAS_SO_REAL=1 ./gradlew :desktopApp:desktopTest

# APK debug de Android (agregue -Pupiicsa.buildRustCore=true para incluir el core vía cargo-ndk)
./gradlew :androidApp:assembleDebug

# Instaladores de escritorio del sistema anfitrión (incluyen el core nativo)
./gradlew :desktopApp:packageDeb          # GNU/Linux
./gradlew :desktopApp:packageMsi          # Windows
bash packaging/linux/construir-appimage.sh 1.0.1   # .AppImage (tras createDistributable)
```

Las pruebas de escritorio guardan capturas de las 7 secciones en modo claro y oscuro en `desktopApp/build/screenshots/`. Mientras no existan los transportes y drivers reales, los datos en vivo (notificaciones, audio, cámara, latidos) provienen de simuladores documentados en [`docs/CONTRATOS_DUMMY.md`](docs/CONTRATOS_DUMMY.md).
