# Seguridad de Credenciales, Claves y Enlace — UPIICSA-Connect

Cubre cómo se protegen las credenciales y claves (API keys, tokens, almacenes de firma) y las medidas de seguridad del enlace teléfono ↔ ordenador.

---

## 1. Inventario de Secretos

| Secreto | ¿Existe? | Dónde vive | Cómo se protege |
| :--- | :---: | :--- | :--- |
| API keys de servicios externos | **No** | — | La app no consume APIs de terceros ni servidores propios; no hay claves que filtrar en el APK. |
| Tokens de sesión / OAuth | **No** | — | No hay cuentas de usuario ni backend. |
| Almacén de firma del APK (`.jks`) y contraseñas | Sí | **GitHub Secrets**: `UPIICSA_ANDROID_KEYSTORE_B64`, `UPIICSA_KEYSTORE_PASSWORD`, `UPIICSA_KEY_ALIAS`, `UPIICSA_KEY_PASSWORD` | Nunca se versionan. `androidApp/build.gradle.kts` las lee de **variables de entorno** (`UPIICSA_KEYSTORE_PATH`, …) con `providers.environmentVariable`; sin ellas el APK de liberación local sale sin firmar en lugar de usar una clave por omisión. El flujo `release.yml` decodifica el almacén en `$RUNNER_TEMP`, lo borra al terminar y **se niega a publicar** si falta el secreto. |
| `local.properties` (ruta del SDK) | Sí | Equipo de cada desarrollador | Excluido en `.gitignore`. |
| Claves de emparejamiento ECDH P-256 *(IA-014)* | Sí (efímeras, una por sesión) | Memoria del proceso | Se generan con `SecureRandom` al conectar y se descartan al cerrar; nunca se escriben en disco ni viajan las privadas. El código SAS resultante solo se muestra en pantalla. |
| Identidad persistente EC P-256 *(IA-017)* | Sí (una por instalación) | `AndroidKeyStore` (Android) / `identidad.properties` `0600` (escritorio) | Clave privada no exportable en Android; archivo restringido al propietario en POSIX. Se usa únicamente para firmar `IdentityProof` (`0x55`) dentro del canal ya cifrado AES-256-GCM y recordar equipos de confianza por huella SHA-256. |

### Reglas para el equipo
1. Ningún secreto en el código, en `gradle.properties` ni en `build.gradle.kts`: solo variables de entorno o GitHub Secrets.
2. Si en el futuro se agrega un servicio con API key, se inyectará en tiempo de compilación desde variables de entorno (`buildConfigField` alimentado por `providers.environmentVariable`) y **nunca** se confiará en ella como secreto real (un APK puede descompilarse): cualquier clave sensible debe vivir en un servidor.
3. Revisar `git diff` antes de cada commit; `.gitignore` excluye `local.properties`, compilados y `*.log`.

---

## 2. Medidas en la App Android

| Medida | Detalle |
| :--- | :--- |
| `android:allowBackup="false"` | El estado y cualquier dato de la app no se copian a respaldos en la nube ni por `adb backup`. |
| Servicio protegido | `UpiicsaNotificationListenerService` exige `BIND_NOTIFICATION_LISTENER_SERVICE`: ninguna otra app puede enlazarlo. |
| `PendingIntent` de terceros | Las acciones de respuesta/lectura de otras apps se envían con `sendQuietly`, que captura `SecurityException`/`CanceledException` sin cerrar la app (IA-011). |
| Filtrado de notificaciones | No se espejan las notificaciones propias, persistentes ni resúmenes de grupo (`NotificationMapper`). |
| Sin datos persistidos | No hay base de datos ni archivos con notificaciones o portapapeles (ver [`DATOS_PERSISTENCIA_Y_SINCRONIZACION.md`](DATOS_PERSISTENCIA_Y_SINCRONIZACION.md)). |
| APK de liberación firmado | Firma con almacén privado del equipo y `SHA256SUMS.txt` publicado para verificar integridad. |

## 3. Seguridad del Enlace

| Medida | Estado |
| :--- | :--- |
| Servidor TCP del escritorio en loopback (`127.0.0.1:47800`) | Implementado: solo es alcanzable por el túnel `adb reverse`, que exige que el usuario haya autorizado la depuración USB de ese ordenador en el teléfono. |
| Escucha Wi-Fi (`0.0.0.0:47801`) y anuncio mDNS *(IA-015)* | **Apagada por omisión**; el usuario la permite en Ajustes. Por Wi-Fi ningún dato del usuario circula sin emparejamiento ECDH, PIN confirmado en ambos equipos y canal cifrado. |
| Integridad de tramas (CRC32) y límite de 4 MiB por carga útil | Implementado: protege contra corrupción y reservas de memoria abusivas; **no** es protección criptográfica. |
| Decodificación estricta | Implementado: booleanos 0/1, sin bytes sobrantes, longitudes con prefijo; mensajes malformados se descartan. |
| Versión de protocolo en el saludo | Implementado: versiones distintas cierran el enlace. |
| Ejecución de procesos sin shell (`ProcessRunner`), contenido del teléfono escapado/Base64 para `gdbus` y PowerShell | Implementado: evita inyección de órdenes desde el texto de una notificación. |
| Emparejamiento ECDH P-256 + SAS con compromiso *(IA-014)* | Implementado en el enlace real (ver §4). El PIN CRC32 de antes queda solo como provisional/simulado. |
| Canal cifrado AES-256-GCM *(IA-015)* | Implementado en USB y Wi-Fi tras el emparejamiento (ver §5). Sustituye al mTLS planeado. |
| Confirmación del PIN *(IA-015)* | Botón «El PIN coincide» en ambos equipos; obligatoria por Wi-Fi antes de cualquier dato del usuario. |

## 4. Emparejamiento Criptográfico (ECDH + SAS) *(IA-014)*

Esquema de **comparación numérica** inspirado en Bluetooth *Secure Simple Pairing*, implementado en `shared/src/jvmCommonMain/.../link/PairingHandshake.kt` con las APIs estándar de Java (`KeyPairGenerator("EC")`, `KeyAgreement("ECDH")`, `HmacSHA256`, `SHA-256`), disponibles igual en JDK 17 y Android 8+ (sin dependencias nuevas):

```mermaid
sequenceDiagram
    participant T as Teléfono (iniciador)
    participant O as Ordenador (respondedor)
    T->>O: HandshakeHello (versión 2)
    Note over T: genera (PkT, skT) P-256 y nonce nT
    T->>O: PairingCommit = SHA-256(PkT ‖ nT)
    Note over O: genera (PkO, skO) y nO
    O->>T: PairingKey(PkO, nO)
    T->>O: PairingKey(PkT, nT)
    Note over O: verifica SHA-256(PkT ‖ nT) = compromiso<br/>si no coincide → cierra el enlace
    Note over T,O: secreto = ECDH(sk, Pk del otro)<br/>SAS = HMAC-SHA256(secreto, "UPIICSA-SAS-v1" ‖ PkT ‖ PkO ‖ nT ‖ nO) → 32 bits mod 10⁶
    Note over T,O: ambos muestran el mismo PIN de 6 dígitos «verificado»
```

- **Por qué el compromiso:** el teléfono se compromete con su clave *antes* de ver la del ordenador; un intermediario no puede probar millones de claves para lograr que ambos equipos muestren el mismo código. Sin compromiso, la búsqueda de 10⁶ códigos sería factible en segundos.
- **Seguridad que aporta:** si los usuarios confirman que ambos PIN coinciden, la probabilidad de que un intermediario pase inadvertido es 1 en 10⁶ por intento, y cada intento requiere que el usuario lo acepte.
- **Fallas:** una clave inválida, un compromiso repetido o una clave que no coincide con su compromiso cierran el enlace con un motivo legible.
- **Identidad persistente *(IA-017)*:** tras cifrar el canal con AES-256-GCM, cada extremo firma `IdentityProof` (`0x55`, rol + transcripción) con su clave EC P-256 persistente (`AndroidKeyStore` / `identidad.properties` `0600`). Los equipos cuya huella SHA-256 y clave pública ya están en el almacén de confianza se autentican automáticamente en reconexiones sin repetir la confirmación manual del PIN.

## 5. Cifrado del Canal *(IA-015)*

- **Derivación:** HKDF-SHA256 con el secreto ECDH como material, el SHA-256 de la transcripción (claves y nonces) como sal y etiquetas distintas por sentido → dos claves AES-256 (`SessionKeys`).
- **Sellado:** `FrameSocketChannel` cifra cada carga con AES-256-GCM (etiqueta de 128 bits); el nonce de 96 bits es un contador por sentido (nunca se repite: las claves son nuevas en cada sesión) y el canal lógico va como dato asociado. El mensaje viaja como `Sealed` (`0x7F`).
- **En claro:** solo saludo, emparejamiento y latidos (`PLAINTEXT_TAGS`). Tras el primer mensaje sellado del otro extremo, cualquier otro mensaje en claro se descarta.
- **Fallas:** una trama alterada, repetida o reordenada no pasa la verificación y se descarta.
- **Por qué no mTLS:** el emparejamiento ya autentica ambos extremos con el PIN; AES-GCM sobre esas claves da la misma confidencialidad e integridad sin generar, distribuir ni revocar certificados, y funciona igual en JDK 17 y Android 8+.

Ver también la [revisión de seguridad](REVISION_SEGURIDAD.md).

