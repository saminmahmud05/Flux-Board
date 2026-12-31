# Flux Board release keep rules
-keep class com.saminmahmud.fluxboard.NativeEngine { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}
-keep public class com.saminmahmud.fluxboard.MainActivity
-keep public class com.saminmahmud.fluxboard.FluxBoardImeService
-keep class androidx.core.content.FileProvider { *; }
