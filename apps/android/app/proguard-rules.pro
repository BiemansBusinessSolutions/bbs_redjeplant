# Bouncy Castle: only the ML-DSA verifier is used, through direct class references (no JCA provider lookup),
# so R8 can shrink it. Keep nothing extra.
-dontwarn org.bouncycastle.**

# ONNX Runtime: its native code finds these classes and their members by name.
-keep class ai.onnxruntime.** { *; }
