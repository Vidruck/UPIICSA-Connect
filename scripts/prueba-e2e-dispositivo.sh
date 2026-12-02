#!/usr/bin/env bash
# =============================================================================
# UPIICSA-Connect — Apoyo para la prueba extremo a extremo con un teléfono físico.
#
# Uso:
#   bash scripts/prueba-e2e-dispositivo.sh [serial-adb]
#
# Pasos automáticos: compila e instala el APK debug, concede los permisos de tiempo de ejecución, abre la app, crea
# el túnel adb reverse, guarda capturas de pantalla de cada paso en docs/capturas/android/ y recopila el logcat de la
# app. Los pasos que requieren a la persona (Conectar en el escritorio, comparar el PIN, aceptar diálogos) se piden en
# la terminal. No modifica el teléfono fuera de la app (desinstalar: adb uninstall mx.ipn.upiicsa.connect.android).
# =============================================================================
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
PACKAGE="mx.ipn.upiicsa.connect.android"
CAPTURES="$REPO_ROOT/docs/capturas/android"
LOG_DIR="$REPO_ROOT/build/e2e"
SERIAL="${1:-}"
ADB=(adb)
[[ -n "$SERIAL" ]] && ADB=(adb -s "$SERIAL")

command -v adb >/dev/null || { echo "Instale Android Platform-Tools (adb)." >&2; exit 1; }
mkdir -p "$CAPTURES" "$LOG_DIR"

estado="$("${ADB[@]}" get-state 2>/dev/null || true)"
[[ "$estado" == "device" ]] || { echo "No hay teléfono autorizado (adb devices). Active la depuración USB." >&2; exit 1; }
sdk="$("${ADB[@]}" shell getprop ro.build.version.sdk | tr -d '\r')"
modelo="$("${ADB[@]}" shell getprop ro.product.model | tr -d '\r')"
echo "Teléfono: $modelo (API $sdk)"

pausa() {
    read -r -p "→ $1 [Enter para continuar]" _
}

captura() {
    "${ADB[@]}" exec-out screencap -p > "$CAPTURES/$1.png"
    echo "  captura: docs/capturas/android/$1.png"
}

echo "1) Compilando e instalando el APK debug…"
(cd "$REPO_ROOT" && ./gradlew -q :androidApp:assembleDebug)
"${ADB[@]}" install -r "$REPO_ROOT/androidApp/build/outputs/apk/debug/androidApp-debug.apk" >/dev/null

echo "2) Abriendo la app con los permisos sin conceder (caso denegado)…"
"${ADB[@]}" shell pm revoke "$PACKAGE" android.permission.CAMERA 2>/dev/null || true
"${ADB[@]}" shell pm revoke "$PACKAGE" android.permission.RECORD_AUDIO 2>/dev/null || true
"${ADB[@]}" logcat -c
"${ADB[@]}" shell am start -n "$PACKAGE/.MainActivity" >/dev/null
sleep 2
captura enlace-light

echo "3) Túnel USB hacia el escritorio (puerto 47800)…"
"${ADB[@]}" reverse tcp:47800 tcp:47800
pausa "En el escritorio active Ajustes → Enlace real, reinicie y pulse Buscar y Conectar"
pausa "En el teléfono active «Enlace real por cable USB» y pulse Conectar; compare el PIN en ambos equipos"
captura enlace-conectado

pausa "Abra la pestaña Avisos sin conceder el acceso a notificaciones"
captura avisos-sin-acceso
pausa "Conceda el acceso a notificaciones y vuelva a la app"
captura avisos-light

pausa "Abra Multimedia y active la cámara; NIEGUE el permiso dos veces"
captura permiso-denegado
"${ADB[@]}" shell pm grant "$PACKAGE" android.permission.CAMERA
"${ADB[@]}" shell pm grant "$PACKAGE" android.permission.RECORD_AUDIO
pausa "Active cámara y micrófono; verifique la webcam en el escritorio (/dev/videoN o la app de videollamadas)"
captura multimedia-light

pausa "Copie un texto en el teléfono y otro en la PC; abra Portapapeles"
captura portapapeles-light

pausa "Baje el panel de notificaciones del teléfono para ver la notificación de estado"
captura notificacion-estado

pausa "Active «Usar como pantalla extendida» en la pestaña Pantalla y toque la pantalla compartida"
captura pantalla-light

echo "4) Guardando el registro de la app…"
"${ADB[@]}" logcat -d --pid="$("${ADB[@]}" shell pidof "$PACKAGE" | tr -d '\r')" > "$LOG_DIR/logcat-app.txt" 2>/dev/null \
    || "${ADB[@]}" logcat -d > "$LOG_DIR/logcat-app.txt"
"${ADB[@]}" reverse --remove tcp:47800 || true
echo "Listo. Capturas en docs/capturas/android/ y registro en build/e2e/logcat-app.txt"
echo "Complete la lista de verificación de docs/PLAN_DE_FASES.md con lo observado."
