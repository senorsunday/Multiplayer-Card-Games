# Keep core models, engines, and catalog localization classes intact while R8 shrinks unused code & resources
-keep class com.cardgames.core.** { *; }
-keep class com.cardgames.app.network.PeerChannelCrypto { *; }
-keep class com.cardgames.app.network.LanFrameCrypto { *; }
-keep class com.cardgames.app.ui.TableAudioSynthesizer { *; }
-dontwarn com.google.android.gms.**
-dontwarn okhttp3.**
-dontwarn okio.**

# Strip diagnostic log calls in release builds so peer/game details never leak to logcat
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
}


