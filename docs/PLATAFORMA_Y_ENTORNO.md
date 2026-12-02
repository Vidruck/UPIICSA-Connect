# Plataforma Destino y Entorno de Desarrollo — UPIICSA-Connect

Este documento fija la plataforma objetivo de la app móvil, las versiones del SDK y el entorno de desarrollo (IDE, lenguajes, Gradle y dependencias) de todos los módulos. La guía paso a paso de instalación en Windows está en [`STACK_E_INSTALACION_WINDOWS.md`](STACK_E_INSTALACION_WINDOWS.md); en GNU/Linux se usa [`scripts/setup-cloud-env.sh`](../scripts/setup-cloud-env.sh).

---

## 1. Plataforma Destino

| Concepto | Valor | Fuente |
| :--- | :--- | :--- |
| Plataforma móvil | **Android** (teléfonos y tablets) | `androidApp/` |
| `applicationId` / `namespace` | `mx.ipn.upiicsa.connect.android` | `androidApp/build.gradle.kts` |
| `minSdk` | **26** (Android 8.0 Oreo) | `androidApp/build.gradle.kts`, `shared/build.gradle.kts` |
| `targetSdk` | **34** (Android 14) | `androidApp/build.gradle.kts` |
| `compileSdk` | **34** | `androidApp/build.gradle.kts`, `shared/build.gradle.kts` |
| ABI nativas del core Rust | `arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64` (API 26 en `cargo ndk -P 26`) | tarea `buildRustAndroidCore` |
| Versión de la app | `versionCode 1`, `versionName 0.1.0-alpha` | `androidApp/build.gradle.kts` |
| APK de liberación | R8 con `isMinifyEnabled` e `isShrinkResources` (`proguard-rules.pro`) | `androidApp/build.gradle.kts` |
| Contraparte de escritorio | Windows 10/11 y GNU/Linux (x64) — JVM 17 con Compose Desktop | `desktopApp/` |

### Justificación de `minSdk 26` y `targetSdk 34`
- **API 26** es la mínima que ofrece de forma nativa lo que el proyecto necesita sin bibliotecas de compatibilidad: canales de notificación (`NotificationChannel`), íconos adaptables (`mipmap-anydpi-v26`), `java.time` y `NotificationListenerService` estable con `RemoteInput`. Cubre la gran mayoría de los teléfonos en uso.
- Las funciones más recientes se activan **por versión en tiempo de ejecución** (`Build.VERSION.SDK_INT`): «marcar como leído» semántico (API 28), captura de audio interno `AudioPlaybackCaptureConfiguration` (API 29), restricción de lectura del portapapeles en segundo plano (API 29) y permiso `POST_NOTIFICATIONS` (API 33).
- **`targetSdk 34`** es el exigido por Google Play desde 2024 y obliga a declarar el tipo de cada servicio en primer plano (`foregroundServiceType`) y a usar `PendingIntent` explícitos/inmutables, reglas que el proyecto ya respeta.

---

## 2. Entorno de Desarrollo

| Herramienta | Versión | Uso |
| :--- | :--- | :--- |
| **Android Studio** | Ladybug 2024.2 o posterior (compatible con AGP 8.5) | Edición, depuración por ADB, *Logcat*, *Layout Inspector*, historial de Git. |
| **Lenguaje principal** | **Kotlin 2.0.21** (100 % Kotlin, sin Java) | `androidApp`, `shared`, `desktopApp`. |
| Lenguaje del core nativo | **Rust** estable (edición 2021; probado con `rustc 1.100.0`) | `core-rust` (DSP, tramas CRC32, protocolo, JNI/C-ABI). |
| UI | **Jetpack Compose / Compose Multiplatform 1.7.1** + **Material 3** | Vistas declarativas en Android y escritorio. |
| **Gradle** | **8.10.2** (Gradle Wrapper versionado: `gradlew`, `gradlew.bat`) | Construcción de todos los módulos JVM/Android. |
| Android Gradle Plugin | **8.5.2** | `com.android.application` / `com.android.library`. |
| JDK | **17** (Temurin/OpenJDK; probado con 17.0.21) | `jvmTarget = "17"`, `sourceCompatibility = 17`. |
| Android SDK | Platform 34, Build-Tools 34, Platform-Tools (ADB) | Compilación y depuración USB. |
| Android NDK + `cargo-ndk` | NDK r26 o posterior | Solo con `-Pupiicsa.buildRustCore=true` (incluye `libupiicsa_core_rs.so` en el APK). |
| Control de versiones | Git + GitHub (ramas `master` / `dev` + `feat/*`, PR, CI) | Ver [`CONTRIBUTING.md`](../CONTRIBUTING.md). |

### Plugins Gradle (`build.gradle.kts` raíz)

| Plugin | Versión |
| :--- | :--- |
| `org.jetbrains.kotlin.multiplatform` | 2.0.21 |
| `org.jetbrains.kotlin.android` | 2.0.21 |
| `org.jetbrains.kotlin.plugin.compose` | 2.0.21 |
| `org.jetbrains.compose` | 1.7.1 |
| `com.android.application` / `com.android.library` | 8.5.2 |

---

## 3. Dependencias por Módulo

### `androidApp`

| Dependencia | Versión | Propósito |
| :--- | :--- | :--- |
| `project(":shared")` | — | Modelos, protocolo, tema y componentes compartidos. |
| `compose.runtime` / `foundation` / `material3` | 1.7.1 (Compose MP) | Interfaz declarativa Material 3. |
| `androidx.lifecycle:lifecycle-viewmodel-ktx` | 2.8.4 | `ViewModel` + `viewModelScope`. |
| `androidx.lifecycle:lifecycle-viewmodel-compose` | 2.8.4 | Fábrica `viewModelFactory` / integración con Compose. |
| `androidx.lifecycle:lifecycle-runtime-compose` | 2.8.4 | `collectAsStateWithLifecycle` (recolección consciente del ciclo de vida). |
| `androidx.activity:activity-compose` | 1.9.1 | `ComponentActivity.setContent`, `viewModels`, `ActivityResultContracts`. |
| `androidx.core:core-ktx` | 1.13.1 | `NotificationCompat`, `ContextCompat`, utilidades Kotlin. |
| `org.jetbrains.kotlinx:kotlinx-coroutines-android` | 1.8.1 | Corrutinas y `Dispatchers.Main`/`IO`. |
| *(prueba)* `kotlin("test")`, `kotlinx-coroutines-test` | 2.0.21 / 1.8.1 | Pruebas JVM sin emulador. |

### `shared` (Kotlin Multiplatform: `desktop` + `android`)

| Dependencia | Versión | Propósito |
| :--- | :--- | :--- |
| `compose.runtime` / `foundation` / `material3` | 1.7.1 | Tema UPIICSA y componentes visuales comunes. |
| `compose.materialIconsExtended` (`api`) | 1.7.1 | Iconografía Material compartida. |
| `kotlinx-coroutines-core` | 1.8.1 | `Flow`, `Mutex`, `Dispatchers.IO` en `jvmCommonMain`. |

### `desktopApp`

| Dependencia | Versión | Propósito |
| :--- | :--- | :--- |
| `compose.desktop.currentOs` + `material3` | 1.7.1 | Ventana, bandeja e interfaz del panel. |
| `kotlinx-coroutines-core` / `-swing` | 1.8.1 | Corrutinas y `Dispatchers.Main` sobre AWT/Swing. |
| `net.java.dev.jna:jna` | 5.15.0 | Carga del core Rust (`.so`/`.dll`), `user32.dll` en Windows y `libopus` (opcional). |
| `org.jmdns:jmdns` *(IA-015)* | 3.5.9 | Anuncio DNS-SD del escritorio en la red local (solo con el Wi-Fi permitido). |

**Herramientas opcionales del sistema (escritorio):** `adb` (enlace USB), `gdbus` (notificaciones GNU/Linux), `wl-clipboard`/`xclip` (portapapeles), `ffmpeg` + `v4l2loopback` (cámara virtual y monitor), `pactl`/`pacat` (micrófono virtual), `xdotool` (retorno táctil en X11) y `libopus0` (audio Opus). Sin ellas la función correspondiente se degrada sin cerrar la app.

### `core-rust`

| Dependencia | Versión | Propósito |
| :--- | :--- | :--- |
| *(ninguna en escritorio)* | — | Solo `std`: compilación determinista y superficie de ataque mínima. |
| `jni` (solo `target_os = "android"`) | 0.21 | Puente JNI tipado hacia `JniRustCoreBridge`. |

---

## 4. Comandos de Referencia

```bash
# Preparar entorno GNU/Linux (JDK, SDK Android, Rust)
bash scripts/setup-cloud-env.sh

# Abrir en Android Studio: File → Open → carpeta raíz (sincroniza el Gradle Wrapper 8.10.2)

# APK debug (sin core nativo) e instalación en un teléfono por USB
./gradlew :androidApp:assembleDebug
adb install -r androidApp/build/outputs/apk/debug/androidApp-debug.apk

# APK con el core Rust compilado para 4 ABI
./gradlew :androidApp:assembleDebug -Pupiicsa.buildRustCore=true
```

Las dependencias se resuelven desde `google()` y `mavenCentral()` (`settings.gradle.kts`); no se usa catálogo `libs.versions.toml`, por lo que las versiones viven en los `build.gradle.kts` de cada módulo y en el bloque `plugins` de la raíz.
