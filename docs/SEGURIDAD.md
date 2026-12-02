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
| PIN de emparejamiento | Sí (por sesión) | Memoria | Ver §3: hoy es una derivación **dummy no criptográfica**. |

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
| Servidor TCP del escritorio **solo en loopback** (`127.0.0.1:47800`) | Implementado: solo es alcanzable por el túnel `adb reverse`, que exige que el usuario haya autorizado la depuración USB de ese ordenador en el teléfono. |
| Integridad de tramas (CRC32) y límite de 4 MiB por carga útil | Implementado: protege contra corrupción y reservas de memoria abusivas; **no** es protección criptográfica. |
| Decodificación estricta | Implementado: booleanos 0/1, sin bytes sobrantes, longitudes con prefijo; mensajes malformados se descartan. |
| Versión de protocolo en el saludo | Implementado: versiones distintas cierran el enlace. |
| Ejecución de procesos sin shell (`ProcessRunner`), contenido del teléfono escapado/Base64 para `gdbus` y PowerShell | Implementado: evita inyección de órdenes desde el texto de una notificación. |
| PIN de 6 dígitos para comparar visualmente | **Dummy** (CRC32 de identificadores): orienta al usuario, pero no autentica criptográficamente. |
| Emparejamiento criptográfico (ECDH + SAS), mTLS en Wi-Fi | Planeado (v0.4.0). Hasta entonces el enlace no se expone a la red. |
