# O serviço em primeiro plano é instanciado pelo sistema Android.
-keep class com.novamonitor.service.MonitorService { *; }

# Preferências criptografadas: o Keystore/security-crypto usa classes por
# reflexão, e os nomes das chaves precisam sobreviver ao R8.
-keep class com.novamonitor.data.SecurePrefs { *; }
-keep class androidx.security.crypto.** { *; }

# Conscrypt pode não existir em todos os aparelhos.
-dontwarn org.conscrypt.**

# Anotações só de compilação usadas pelo Tink (via security-crypto): não
# existem no runtime e o R8 reclama delas.
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
