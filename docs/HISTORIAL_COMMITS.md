# Historial de Commits — UPIICSA-Connect

Historial generado automáticamente con `scripts/generar-historial-commits.sh` desde la rama `dev`.
Equivale al historial de *Version Control → Log* de Android Studio. Las fusiones (`Fusionar …`) corresponden a
Pull Requests hacia `dev`; el alcance del mensaje (`feat(android)`, `docs`, etc.) indica el módulo afectado.

> Regenerar tras cada integración: `bash scripts/generar-historial-commits.sh`.

## Resumen

| Dato | Valor |
| :--- | :--- |
| Commits totales | 65 |
| Fusiones (Pull Requests) | 8 |
| Primer commit | 2026-11-18 |
| Último commit | 2026-12-04 |
| Etiquetas | v0.1.0-alpha v1.0.0 |

## Commits por tipo

| Tipo | Cantidad |
| :--- | ---: |
| `feat` | 29 |
| `docs` | 16 |
| `merge` | 7 |
| `fix` | 4 |
| `chore` | 4 |
| `ci` | 3 |
| `perf` | 1 |
| `otro` | 1 |

## Historial cronológico

| # | Fecha | Hash | Etiqueta | Mensaje |
| ---: | :--- | :--- | :--- | :--- |
| 1 | 2026-11-18 | `c97e8d0` |  | feat: estructura inicial de UPIICSA-Connect con core Rust, KMP, Ports & Adapters y MVVM |
| 2 | 2026-11-18 | `1b6e17d` |  | docs(contributing): definir flujo de ramas main y dev con pull requests |
| 3 | 2026-11-18 | `82960e2` |  | docs: agregar stack técnico, manual de instalación en Windows 10/11 y prevención de errores |
| 4 | 2026-11-19 | `40bc0b0` |  | docs: agregar bitácora obligatoria de intervenciones de IA y actualizar reglas de contribución |
| 5 | 2026-11-23 | `e37266d` |  | chore(entorno): agregar Gradle Wrapper 8.10.2 y script de preparación de entorno GNU/Linux |
| 6 | 2026-11-23 | `a544dbb` |  | feat(core-rust): agregar protocolo de canales, reensamblado de flujo, supervisor de enlace y búfer de jitter |
| 7 | 2026-11-23 | `594d634` |  | feat(shared): agregar códec de protocolo, contrato Rust extendido y biblioteca de componentes visuales UPIICSA |
| 8 | 2026-11-23 | `af7b020` |  | feat(desktop): rediseñar panel con navegación por secciones, flujo de eventos del teléfono y núcleo nativo vía JNA |
| 9 | 2026-11-23 | `68e266e` |  | feat(android): completar app ejecutable con Activity, recursos e interfaz por pestañas MVVM |
| 10 | 2026-11-23 | `4149483` |  | docs: actualizar plan de fases, inventario dummy, arquitectura, bitácora IA-006 y guías de compilación |
| 11 | 2026-11-24 | `d9b8e03` |  | feat(core-rust): agregar puente JNI para Android y publicar versión 0.3.0 |
| 12 | 2026-11-24 | `1cc8e68` |  | feat(android): cargar el core nativo vía JNI y firmar el APK de liberación |
| 13 | 2026-11-24 | `17af222` |  | feat(desktop): empaquetar el core nativo e íconos en los instaladores |
| 14 | 2026-11-24 | `e86afd3` |  | ci: agregar integración continua y flujo de liberación multiplataforma |
| 15 | 2026-11-24 | `3b0a65a` |  | docs: registrar liberación v0.1.0-alpha, hoja de ruta y bitácora IA-007 |
| 16 | 2026-11-24 | `b116a70` |  | ci: compilar artefactos de liberación en Pull Requests de empaquetado |
| 17 | 2026-11-24 | `7b189a1` | v0.1.0-alpha | Fusionar feat/primera-liberacion en dev (#2) |
| 18 | 2026-11-24 | `3706e1e` |  | feat(shared): agregar mensaje NotificationPosted, reensamblador y canal TCP compartido |
| 19 | 2026-11-24 | `aeecf76` |  | feat(desktop): enlace real por TCP con túnel adb reverse |
| 20 | 2026-11-24 | `1ea73ef` |  | feat(android): cliente del enlace real por cable USB |
| 21 | 2026-11-24 | `fcdf9d3` |  | docs: documentar el enlace real por USB y registrar la intervención IA-008 |
| 22 | 2026-11-24 | `583d994` |  | feat(desktop): portapapeles real en GNU/Linux y Windows con vigilancia de copias |
| 23 | 2026-11-24 | `f2d4283` |  | feat(desktop): notificaciones reales por D-Bus y toasts de Windows |
| 24 | 2026-11-24 | `2279781` |  | feat(desktop): reproducir Music Mode en la tarjeta de sonido y conectar las integraciones del sistema |
| 25 | 2026-11-24 | `9d1dede` |  | ci: ejecutar en Windows las pruebas con portapapeles, toasts y audio reales |
| 26 | 2026-11-24 | `d61bf2d` |  | docs: documentar las integraciones reales del escritorio y registrar la intervención IA-009 |
| 27 | 2026-11-24 | `ab40b32` |  | Fusionar feat/transporte-real en dev (#3) |
| 28 | 2026-11-24 | `c344b0a` |  | Fusionar feat/integraciones-so-escritorio en dev (#4) |
| 29 | 2026-11-24 | `016c8ce` |  | feat(protocolo): incluir la versión de protocolo en el saludo y cerrar el enlace si no coincide |
| 30 | 2026-11-24 | `3ef1034` |  | Fusionar feat/version-protocolo en dev (#5) |
| 31 | 2026-11-24 | `ea9ec3a` |  | feat(android): notificaciones y portapapeles reales del sistema con el enlace real |
| 32 | 2026-11-24 | `27975f4` |  | Fusionar feat/android-notificaciones-portapapeles en dev (#6) |
| 33 | 2026-11-24 | `8944733` |  | feat(desktop): interruptor del enlace real en Ajustes con preferencia persistente |
| 34 | 2026-11-24 | `88cbc6d` |  | feat(android): relectura de portapapeles en primer plano, manejo seguro de PendingIntent y prueba real del ViewModel |
| 35 | 2026-11-24 | `5490fe4` |  | Fusionar feat/ajustes-modo-enlace en dev y unificar bitácora |
| 36 | 2026-11-24 | `4476e29` |  | chore: agregar aviso temporal de sincronización para Claude (borrar tras leer) |
| 37 | 2026-11-24 | `e6cea13` |  | chore: eliminar el aviso temporal de sincronización y registrar la intervención IA-013 |
| 38 | 2026-12-02 | `440ce7e` |  | feat(ui): mejorar accesibilidad de interruptores, PIN, medidores y mensaje de estado |
| 39 | 2026-12-02 | `28c8bb2` |  | docs: documentar plataforma, ciclo de vida, navegación, accesibilidad, permisos, datos, seguridad y auditoría IA |
| 40 | 2026-12-02 | `819b8e1` |  | feat(desktop): botones de resolución en las notificaciones de GNU/Linux |
| 41 | 2026-12-02 | `afcb8aa` |  | feat(android): servicio en primer plano con notificación de estado y permisos en tiempo de ejecución |
| 42 | 2026-12-02 | `e5930f4` |  | feat(protocolo): mensajes de audio PCM y cuadros de cámara (v2) y dispositivos virtuales reales en GNU/Linux |
| 43 | 2026-12-02 | `090d102` |  | feat(android): captura real de audio interno, micrófono y cámara hacia el ordenador |
| 44 | 2026-12-02 | `7cb67a8` |  | feat(seguridad): emparejamiento ECDH P-256 con compromiso y código SAS de 6 dígitos |
| 45 | 2026-12-02 | `1cd6638` |  | docs: registrar la intervención IA-014 completa y actualizar el plan de fases al 78% |
| 46 | 2026-12-02 | `69c2e02` |  | docs: regenerar el historial de commits |
| 47 | 2026-12-02 | `5b85eed` |  | Merge branch 'feat/emparejamiento-seguro' into dev |
| 48 | 2026-12-02 | `8538aa3` |  | feat(desktop): botones de resolución en los toasts de Windows con un proceso residente de PowerShell |
| 49 | 2026-12-02 | `5ac2994` |  | feat(enlace): canal cifrado AES-256-GCM, confirmación del PIN y enlace por Wi-Fi con descubrimiento y reconexión |
| 50 | 2026-12-02 | `42def4b` |  | feat(medios): H.264 por hardware con corrección de giro, Opus y negociación de códecs |
| 51 | 2026-12-02 | `79d848c` |  | feat(monitor): pantalla del ordenador en la tablet con H.264 y retorno táctil; R8, AppImage con actualización delta y script E2E |
| 52 | 2026-12-02 | `1449dcb` |  | docs: registrar la intervención IA-015, la revisión de seguridad y el avance al 93% con los pendientes por hardware justificados |
| 53 | 2026-12-02 | `9384917` |  | docs: regenerar el historial de commits |
| 54 | 2026-12-03 | `81bca9f` |  | fix: corregir los bugs encontrados en la prueba con teléfono físico |
| 55 | 2026-12-03 | `544cc4d` |  | docs: informe de pruebas con teléfono físico, registro de bugs y capturas reales; intervención IA-016 |
| 56 | 2026-12-03 | `a8d3961` |  | docs: regenerar el historial de commits |
| 57 | 2026-12-03 | `51dea1a` |  | feat: identidad persistente, enlace real por omisión, cierre B-18/B-19 y preparación v1.0.0; intervención IA-017 |
| 58 | 2026-12-03 | `52118ae` |  | docs: regenerar el historial de commits para v1.0.0 |
| 59 | 2026-12-04 | `269ced7` |  | fix: prevenir fugas de recursos nativos y fallos P0 en audio, cámara, monitor y cierre; intervención IA-018 |
| 60 | 2026-12-04 | `e6e95ba` |  | perf: optimizar rutas calientes P1 en FFI Rust, cifrado AES-GCM, video, cámara y puntero X11; intervención IA-019 |
| 61 | 2026-12-04 | `24cdf43` |  | fix: acotar notificaciones en Android y sincronizar documentación de fases P2; intervención IA-020 |
| 62 | 2026-12-04 | `c33176f` |  | docs: regenerar el historial de commits tras P0, P1 y P2 |
| 63 | 2026-12-04 | `5ab88fa` |  | fix: evitar el cierre de la app al conceder el acceso a notificaciones con el enlace activo (B-20); intervención IA-021 |
| 64 | 2026-12-04 | `d9ebbe4` |  | chore: preparar la liberación v1.0.1 con la corrección de B-20; intervención IA-021 |
| 65 | 2026-12-04 | `56d3d7c` |  | Fusionar fix/crash-acceso-notificaciones en dev (B-20, v1.0.1) |
