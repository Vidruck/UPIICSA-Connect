# Documentación Técnica — UPIICSA-Connect

Índice de la carpeta `docs/` y del tema que responde cada documento.

## Documentos

| Documento | Contenido |
| :--- | :--- |
| [`PLAN_DE_FASES.md`](PLAN_DE_FASES.md) | Plan maestro por fases, porcentaje de cumplimiento, hoja de ruta por versión y lista de verificación con dispositivo. |
| [`PLATAFORMA_Y_ENTORNO.md`](PLATAFORMA_Y_ENTORNO.md) | Plataforma destino, `minSdk`/`targetSdk`, Android Studio, Kotlin, Gradle y dependencias con versiones. |
| [`STACK_E_INSTALACION_WINDOWS.md`](STACK_E_INSTALACION_WINDOWS.md) | Instalación paso a paso en Windows 10/11 y solución de fallas comunes. |
| [`ARQUITECTURA_Y_CAPAS.md`](ARQUITECTURA_Y_CAPAS.md) | Módulos, Ports & Adapters (escritorio), MVVM + Repository (Android) y su justificación, estructura de carpetas, diagrama de componentes, core Rust y protocolo binario. |
| [`CICLO_DE_VIDA_Y_CONCURRENCIA.md`](CICLO_DE_VIDA_Y_CONCURRENCIA.md) | Ciclo de vida de la Activity, ViewModel y servicios; hilos, corrutinas y E/S fuera del hilo principal. |
| [`UI_NAVEGACION_Y_ACCESIBILIDAD.md`](UI_NAVEGACION_Y_ACCESIBILIDAD.md) | Mapa de navegación, flujo de interacción y eventos, Material Design y diseño responsivo, accesibilidad y capturas comentadas. |
| [`HARDWARE_PERMISOS_Y_NOTIFICACIONES.md`](HARDWARE_PERMISOS_Y_NOTIFICACIONES.md) | Hardware y sensores, permisos en tiempo de ejecución y caso denegado, notificaciones locales y mensajes de estado. |
| [`DATOS_PERSISTENCIA_Y_SINCRONIZACION.md`](DATOS_PERSISTENCIA_Y_SINCRONIZACION.md) | Preferencias, base de datos local y diagrama ER, backend remoto, multimedia en la nube, resiliencia sin conexión y cola de sincronización. |
| [`SEGURIDAD.md`](SEGURIDAD.md) | Credenciales, claves de firma, tokens y seguridad del enlace (emparejamiento y cifrado). |
| [`REVISION_SEGURIDAD.md`](REVISION_SEGURIDAD.md) | Revisión de seguridad: activos, superficie de ataque, amenazas (STRIDE), hallazgos y riesgos residuales. |
| [`PRUEBAS_DISPOSITIVO.md`](PRUEBAS_DISPOSITIVO.md) | Pruebas con teléfono físico: entorno, 34 casos, resultados, métricas y pendientes. |
| [`BUGS.md`](BUGS.md) | Registro de bugs con pasos, causa, corrección, prueba de regresión y estado. |
| [`CONTRATOS_DUMMY.md`](CONTRATOS_DUMMY.md) | Inventario de datos simulados y contratos temporales (`[DUMMY-PRUEBAS]`). |
| [`BITACORA_IA.md`](BITACORA_IA.md) | Bitácora obligatoria de intervenciones de IA y auditoría del código generado (validación, depuración y corrección). |
| [`HISTORIAL_COMMITS.md`](HISTORIAL_COMMITS.md) | Historial de commits generado desde Git (equivalente al *Log* de Android Studio). |
| [`capturas/`](capturas/) | Capturas de escritorio (automáticas) y de Android (tomadas en dispositivo). |

## Temas Solicitados → Documento

| # | Tema | Documento (sección) |
| ---: | :--- | :--- |
| 1 | Plataforma destino (Android), `minSdk` y `targetSdk` | `PLATAFORMA_Y_ENTORNO.md` §1 |
| 2 | Entorno de desarrollo (Android Studio, Kotlin, Gradle, dependencias) | `PLATAFORMA_Y_ENTORNO.md` §2–3 |
| 3 | Ciclo de vida de la app y de Activities/Fragments | `CICLO_DE_VIDA_Y_CONCURRENCIA.md` §1–2 |
| 4 | Estructura de carpetas y capas arquitectónicas | `ARQUITECTURA_Y_CAPAS.md` §8 |
| 5 | Patrón arquitectónico (MVVM + Repository) y su justificación | `ARQUITECTURA_Y_CAPAS.md` §9 |
| 6 | Diagrama de componentes | `ARQUITECTURA_Y_CAPAS.md` §10 (y §1 para todo el sistema) |
| 7 | Historial de commits | `HISTORIAL_COMMITS.md` |
| 8 | Bitácora de auditoría de IA | `BITACORA_IA.md` (tabla + «Auditoría del código generado con IA») |
| 9 | Mapa de navegación entre vistas | `UI_NAVEGACION_Y_ACCESIBILIDAD.md` §1 |
| 10 | Capturas de pantalla comentadas | `UI_NAVEGACION_Y_ACCESIBILIDAD.md` §5 |
| 11 | Diseño responsivo y Material Design | `UI_NAVEGACION_Y_ACCESIBILIDAD.md` §3 |
| 12 | Accesibilidad | `UI_NAVEGACION_Y_ACCESIBILIDAD.md` §4 |
| 13 | Flujo de interacción y manejo de eventos | `UI_NAVEGACION_Y_ACCESIBILIDAD.md` §2 |
| 14 | Notificaciones locales/push y mensajes de estado | `HARDWARE_PERMISOS_Y_NOTIFICACIONES.md` §3 |
| 15 | Sensores y hardware | `HARDWARE_PERMISOS_Y_NOTIFICACIONES.md` §1 |
| 16 | Permisos en tiempo de ejecución y permiso denegado | `HARDWARE_PERMISOS_Y_NOTIFICACIONES.md` §2 |
| 17 | Preferencias de usuario (DataStore / SharedPreferences) | `DATOS_PERSISTENCIA_Y_SINCRONIZACION.md` §2 |
| 18 | Base de datos local y diagrama Entidad-Relación | `DATOS_PERSISTENCIA_Y_SINCRONIZACION.md` §3 (No aplica + ER conceptual) |
| 19 | Esquema del backend remoto | `DATOS_PERSISTENCIA_Y_SINCRONIZACION.md` §4 (No aplica) |
| 20 | Multimedia en la nube | `DATOS_PERSISTENCIA_Y_SINCRONIZACION.md` §5 (No aplica) |
| 21 | Resiliencia sin conexión (Offline-First / SSOT) | `DATOS_PERSISTENCIA_Y_SINCRONIZACION.md` §6 |
| 22 | Cola de sincronización y estados | `DATOS_PERSISTENCIA_Y_SINCRONIZACION.md` §7 (No aplica + estados de resolución) |
| 23 | Hilos y operaciones asíncronas | `CICLO_DE_VIDA_Y_CONCURRENCIA.md` §3 |
| 24 | Seguridad de credenciales y claves | `SEGURIDAD.md` (y `REVISION_SEGURIDAD.md`) |
