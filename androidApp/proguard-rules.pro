# Reglas de R8 para el APK de liberación de UPIICSA-Connect.

# El core Rust exporta funciones JNI con nombres fijos Java_mx_ipn_upiicsa_connect_android_model_nativecore_JniRustCoreBridge_*:
# la clase y sus métodos nativos no pueden renombrarse ni eliminarse.
-keep class mx.ipn.upiicsa.connect.android.model.nativecore.JniRustCoreBridge { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}

# Servicios declarados en el manifiesto (R8 ya los conserva; se explicita por claridad).
-keep class mx.ipn.upiicsa.connect.android.model.notifications.UpiicsaNotificationListenerService
-keep class mx.ipn.upiicsa.connect.android.model.service.LinkForegroundService

# Conserva números de línea para trazas legibles en reportes de fallas.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
