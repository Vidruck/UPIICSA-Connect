# Revisión de Seguridad — UPIICSA-Connect

Revisión del diseño y del código de la versión en `dev` (IA-015, 2026-12-02): activos, superficie de ataque, amenazas, mitigaciones y riesgos residuales. Complementa [`SEGURIDAD.md`](SEGURIDAD.md), que describe las medidas una por una.

> Alcance: revisión de diseño y de código con pruebas automatizadas. **No** incluye pruebas de penetración ni validación en dispositivos físicos (pendientes en la lista de verificación de [`PLAN_DE_FASES.md`](PLAN_DE_FASES.md)).

---

## 1. Activos

| Activo | Dónde está | Sensibilidad |
| :--- | :--- | :--- |
| Notificaciones de otras apps (remitentes, mensajes) | Teléfono → escritorio | Alta (datos personales de terceros) |
| Portapapeles (puede contener contraseñas) | Ambos | Alta |
| Audio interno, micrófono y cámara | Teléfono → escritorio | Alta |
| Pantalla del ordenador (monitor secundario) | Escritorio → tablet | Alta |
| Control del puntero del ordenador (retorno táctil) | Tablet → escritorio | Alta (permite actuar en el equipo) |
| Claves de firma del APK | GitHub Secrets | Crítica |

## 2. Superficie de Ataque

| Punto de entrada | Exposición | Control |
| :--- | :--- | :--- |
| Servidor TCP `127.0.0.1:47800` | Solo el equipo local (y el teléfono por `adb reverse`) | El usuario autorizó la depuración USB de ese ordenador en el teléfono. |
| Servidor TCP `0.0.0.0:47801` (Wi-Fi) | Red local | **Apagado por omisión**; al encenderlo exige emparejamiento ECDH, PIN confirmado en ambos equipos y canal cifrado antes de cualquier dato. |
| Anuncio mDNS `_upiicsa._tcp` | Red local | Solo con el Wi-Fi permitido; revela el nombre del equipo y el puerto (no datos). |
| Procesos externos (`adb`, `gdbus`, `ffmpeg`, `xdotool`, `pactl`, PowerShell) | Equipo local | `ProcessRunner`/tuberías sin shell; el contenido del teléfono va escapado o en Base64. |
| Mensajes del protocolo | Enlace | Decodificación estricta (longitudes, enumeraciones, sin bytes sobrantes, límite de 4 MiB). |
| `NotificationListenerService` | Sistema Android | Protegido por `BIND_NOTIFICATION_LISTENER_SERVICE`. |
| Servicio en primer plano | App | `exported="false"`, `PendingIntent` explícitos e inmutables. |

## 3. Amenazas y Mitigaciones (STRIDE)

| Amenaza | Escenario | Mitigación | Estado |
| :--- | :--- | :--- | :---: |
| **Suplantación** | Un equipo de la red se hace pasar por el ordenador o el teléfono. | ECDH P-256 efímero + compromiso SHA-256 + PIN SAS de 6 dígitos que el usuario compara y confirma en ambos equipos; por Wi-Fi no circula ningún dato sin la doble confirmación. | Mitigado |
| **Intermediario (MITM)** | Un atacante en la red relaya y sustituye claves. | El compromiso impide adaptar claves al código; códigos distintos en cada lado delatan el ataque (probabilidad de éxito 1/10⁶ por intento, y el usuario debe aceptarlo). | Mitigado |
| **Manipulación** | Alterar, reordenar o repetir tramas. | AES-256-GCM con contador por sentido y canal como dato asociado; CRC32 para errores de transmisión. Prueba: alteración, repetición y cambio de canal rechazados. | Mitigado |
| **Inyección en claro** | Tras el emparejamiento, inyectar mensajes sin cifrar. | Tras el primer mensaje sellado solo se aceptan en claro saludo, emparejamiento y latidos. Prueba `canalCifradoTrasElEmparejamiento`. | Mitigado |
| **Repudio** | — | Bitácora de actividad local por sesión (no se persiste por privacidad). | Aceptado |
| **Divulgación** | Escucha pasiva en la red. | Canal cifrado; Wi-Fi apagado por omisión; sin backend ni nube. | Mitigado |
| **Divulgación local** | Copias de seguridad o archivos con datos del usuario. | `allowBackup=false`; sin base de datos ni archivos de notificaciones/portapapeles. | Mitigado |
| **Denegación de servicio** | Tramas gigantes o basura. | Límite de 4 MiB por carga, resincronización del reensamblador, colas acotadas que descartan lo atrasado, un teléfono a la vez. | Mitigado |
| **Elevación de privilegios** | Texto del teléfono ejecutado como orden en el escritorio. | Sin shell; argumentos aislados; GVariant/XML escapados; PowerShell con `-EncodedCommand` y contenido en Base64. | Mitigado |
| **Control remoto del puntero** | Un tercero mueve el ratón del ordenador. | Solo con monitor activo, retorno táctil activado y sesión emparejada/confirmada (por Wi-Fi); coordenadas acotadas a la región compartida. | Mitigado |
| **Robo de claves de firma** | Filtración del almacén del APK. | Solo en GitHub Secrets; el flujo borra el archivo temporal y se niega a publicar sin firma. | Mitigado |

## 4. Hallazgos de esta Revisión y Correcciones

| # | Hallazgo | Severidad | Corrección |
| ---: | :--- | :---: | :--- |
| 1 | El texto de la pantalla de portapapeles del escritorio afirmaba un canal cifrado cuando aún no lo era. | Baja (engañoso) | Corregido en IA-014; desde IA-015 el canal sí se cifra tras el emparejamiento. |
| 2 | Por USB los datos pueden fluir antes de que el usuario compare el PIN. | Baja | Aceptado: el túnel requiere depuración USB autorizada en el teléfono para ese ordenador; el PIN se muestra igualmente. Por Wi-Fi la confirmación es obligatoria. |
| 3 | El modo simulado usa un PIN CRC32 no criptográfico. | Informativo | Solo en el simulador; el enlace real lo reemplaza por el SAS verificado. |
| 4 | Sin persistencia de equipos de confianza: cada sesión exige comparar el PIN. | Informativo | **Resuelto en IA-017:** identidad EC P-256 en `AndroidKeyStore` / `FileDesktopIdentityAdapter` (`0600`) con prueba `IdentityProof` (`0x55`) cifrada y almacén de confianza con opción «Olvidar». |
| 5 | `libopus`, `ffmpeg` y `xdotool` son dependencias del sistema no verificadas por la app. | Baja | Se usan solo si el usuario las instaló (gestor de paquetes del sistema); sin ellas se degrada a PCM/JPEG/simulado. |
| 6 | El APK de liberación con R8 no se ha probado en dispositivo. | Media (funcional) | Reglas `keep` del puente JNI verificadas en `mapping.txt`; prueba de humo en la lista de verificación. |

## 5. Riesgos Residuales

- Ataques al propio sistema operativo (teléfono con *root*, escritorio comprometido) quedan fuera del modelo.
- Un usuario que confirma el PIN sin compararlo anula la protección contra intermediarios (mitigado con textos claros en ambas interfaces).
- La revisión no sustituye una auditoría externa ni pruebas de penetración antes de la versión 1.0.0.
