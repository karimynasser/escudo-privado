# Shizuku: o método newProcess é acessado por reflexão
-keep class rikka.shizuku.** { *; }
-keep class moe.shizuku.** { *; }
# Componentes declarados no manifesto já são mantidos pelo AGP; serviços do WorkManager também.
-keepattributes Signature,InnerClasses,EnclosingMethod
-dontwarn org.slf4j.**
