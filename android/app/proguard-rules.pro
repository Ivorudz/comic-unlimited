# Reglas para achicar el APK. Por ahora no hace falta nada especial.

# Marvel Comics: la página llama a postMessage() (si el teléfono no tiene addWebMessageListener).
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
