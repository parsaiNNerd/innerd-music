# JNA is reached by reflection and from native code.
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-dontwarn java.awt.**

# UniFFI bindings: JNA maps these names and struct fields to the Rust library.
-keep class io.github.parsainnerd.musicplayer.core.** { *; }
