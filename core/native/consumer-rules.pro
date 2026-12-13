# liblocusnative.so binds JniNativeEngine's native methods by name
# (Java_dev_locus_core_nativeengine_JniNativeEngine_*), so R8 must keep the class and those
# methods' names. app/r8-kept-names.txt checks it on every release build.
-keep class dev.locus.core.nativeengine.JniNativeEngine { native <methods>; }
