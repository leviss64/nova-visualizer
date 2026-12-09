# Regras do R8 para o release (minifyEnabled + shrinkResources).
# Sem elas, o build de release pode quebrar o app em tempo de execução.

# A ponte JavaScript é chamada por reflexão pela WebView: os métodos
# anotados com @JavascriptInterface não podem ser removidos nem renomeados.
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Serviço em primeiro plano e cliente de rede, referenciados por nome no
# Manifest e via reflexão.
-keep class com.novamonitor.service.MonitorService { *; }
-keep class com.novamonitor.data.NovaClient { *; }

# EncryptedSharedPreferences / MasterKey (androidx.security).
-keep class androidx.security.crypto.** { *; }
