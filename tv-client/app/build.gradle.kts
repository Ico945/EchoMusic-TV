import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val keystoreProps = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.isFile) {
        file.inputStream().use(::load)
    }
}

fun signingOption(propKey: String, envKey: String): String? =
    keystoreProps.getProperty(propKey)?.trim()?.takeIf(String::isNotEmpty)
        ?: providers.gradleProperty(propKey).orNull?.trim()?.takeIf(String::isNotEmpty)
        ?: System.getenv(envKey)?.trim()?.takeIf(String::isNotEmpty)

android {
    namespace = "com.kutv.music"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.kutv.music"
        minSdk = 26 // Android 8.0，覆盖绝大多数 TV
        targetSdk = 35
        versionCode = 42
        versionName = "0.5.0-native.22"
        // P1（第十轮）：androidTest 正确 Runner（否则 AndroidJUnit4 测试无法被设备发现/运行）
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        getByName("debug") {
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
        create("release") {
            val customPath = signingOption("storeFile", "KUTV_KEYSTORE_PATH")
            val customStore = customPath?.let { path ->
                rootProject.file(path).takeIf { it.isFile } ?: file(path).takeIf { it.isFile }
            }
            val debugConfig = signingConfigs.getByName("debug")
            if (customStore != null) {
                storeFile = customStore
                storePassword = signingOption("storePassword", "KUTV_KEYSTORE_PASSWORD") ?: "android"
                keyAlias = signingOption("keyAlias", "KUTV_KEY_ALIAS") ?: "androiddebugkey"
                keyPassword = signingOption("keyPassword", "KUTV_KEY_PASSWORD") ?: "android"
            } else {
                val strict = providers.gradleProperty("strictReleaseSigning").orNull?.toBoolean() == true
                if (strict) {
                    throw GradleException("strictReleaseSigning=true requires keystore.properties or KUTV_KEYSTORE_PATH")
                }
                logger.warn("WARNING: Release signing fell back to debug keystore; configure keystore.properties or KUTV_KEYSTORE_* for production builds.")
                storeFile = debugConfig.storeFile
                storePassword = debugConfig.storePassword
                keyAlias = debugConfig.keyAlias
                keyPassword = debugConfig.keyPassword
            }
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
    }

    buildTypes {
        getByName("debug") {
            // Keep instrumentation and exploratory installs isolated from the
            // signed TV build. UI tests intentionally stop playback and clear
            // their queue during cleanup, so sharing the release applicationId
            // would overwrite the installed app and mutate the real session.
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            // 第十轮质量项：R8 + 资源压缩（release 最小化）
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // 优先使用 keystore.properties / KUTV_KEYSTORE_* 指定的固定签名，确保各平台构建覆盖安装不冲突。
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += setOf(
                "META-INF/versions/9/OSGI-INF/MANIFEST.MF",
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE.md",
                "META-INF/NOTICE.md",
            )
        }
    }

}

tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    systemProperty("tv.main.source", file("src/main/java").absolutePath)
}

dependencies {
    // Compose TV
    implementation(platform("androidx.compose:compose-bom:2025.06.01"))
    implementation("androidx.tv:tv-material:1.0.0")
    implementation("androidx.tv:tv-foundation:1.0.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.4")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")

    // Media3 播放
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-session:1.5.1")
    implementation("androidx.media3:media3-common:1.5.1")

    // QR 生成（扫码登录展示）
    implementation("com.google.zxing:core:3.5.3")
    // 会话持久化（P0-3：EncryptedSharedPreferences，Keystore 主密钥）
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    // P1-3（第十九轮）：Coil 图片加载（封面——采样/缓存/流关闭/状态码由库处理，替代自制加载器）
    implementation("io.coil-kt:coil-compose:2.7.0")
    // Explicit dependency for cancellable API calls; same version already used by Coil.
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // SMB2/SMB3 client for local NAS music shares (jcifs-ng).
    implementation("eu.agno3.jcifs:jcifs-ng:2.1.10")

    // ---- 测试（第九轮 P1：质量保障）----
    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    // JVM 单测用真实 org.json 实现（Android stub 的 optJSONArray 等未 mock——getLyrics/search 解析测试需要）
    testImplementation("org.json:json:20240303")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
    // androidTest 骨架（需模拟器/真机执行：Compose UI + Media3 服务测试）
    // 测试依赖统一由 Compose BOM 管理版本（第十轮质量项：消除版本不一致）
    androidTestImplementation(platform("androidx.compose:compose-bom:2025.06.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
    androidTestImplementation("androidx.media3:media3-test-utils:1.5.1")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
