# Keep JNI bridge methods and class name intact under R8
-keep class com.mgba.android.emu.MgbaNative {
    native <methods>;
    *;
}
