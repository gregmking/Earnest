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
