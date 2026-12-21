# Bouncy Castle: only the ML-DSA verifier is used, through direct class references (no JCA provider lookup),
# so R8 can shrink it. Keep nothing extra.
-dontwarn org.bouncycastle.**
