# App-specific R8 rules go here. Libraries ship their own consumer rules.

# Release builds drop verbose, debug and info logging.
# Warnings and errors stay, and never include show or episode names, ids or URLs.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

# sherpa-onnx's native code reads its config classes' fields by name.
-keep class com.k2fsa.sherpa.onnx.** { *; }

# ML Kit (Gemini Nano, for ad detection) creates its registrars by reflection. Its own rule keeps the
# classes but not their constructors, which R8 then removes, and the model can't start.
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }
