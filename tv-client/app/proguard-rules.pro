# 第十轮质量项：release 已启用 R8（isMinifyEnabled=true + isShrinkResources=true）。
# Media3 / Compose 由 AGP 默认规则覆盖；如遇反射/序列化问题在此补充 keep 规则。

# jcifs-ng (SMB2/SMB3) & BouncyCastle
-dontwarn javax.servlet.**
-dontwarn javax.naming.**
-dontwarn javax.security.auth.callback.**
-dontwarn javax.security.auth.kerberos.**
-dontwarn javax.security.auth.login.**
-dontwarn org.ietf.jgss.**
-dontwarn org.bouncycastle.**
-dontwarn org.slf4j.**
-keep class jcifs.** { *; }
-keep class org.bouncycastle.jce.provider.** { *; }
