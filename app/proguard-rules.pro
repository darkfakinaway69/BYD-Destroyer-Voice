# The Rust core makes this one by its name (rust/src/bridge.rs).
-keep class com.gil.byd.destroyer.voice.BadVoice { <init>(java.lang.String); }
# ONNX Runtime's Java part isn't used: the core calls the library itself.
-dontwarn ai.onnxruntime.**
