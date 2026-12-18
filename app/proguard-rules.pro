# kotlinx.serialization: @Serializable 클래스의 serializer 유지
-keepattributes *Annotation*, InnerClasses
-keepclassmembers @kotlinx.serialization.Serializable class com.jwchoi.rotakey.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class com.jwchoi.rotakey.**$$serializer { *; }

# Argon2Kt: JNI 네이티브 메서드 유지
-keep class com.lambdapioneer.argon2kt.** { *; }

# 보안: 릴리스 빌드에서 android.util.Log 호출 제거(실수로 남은 로그 방지)
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
    public static int w(...);
    public static int e(...);
}
