plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "com.jwchoi.rotakey"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.jwchoi.rotakey"
        minSdk = 26
        targetSdk = 36
        versionCode = 3
        versionName = "0.3.0-stage3"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            // 보안: 릴리스 빌드는 코드 축소/난독화. 서명은 Android Studio의 Generate Signed APK로 한다.
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
    }
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

// 설치 파일 이름: P.Rotakey.<버전>.apk (예: P.Rotakey.0.1.0-stage1.apk)
// debug/release는 각각 build/outputs/apk/debug, release 폴더에 같은 이름으로 생성된다.
@Suppress("DEPRECATION")
android.applicationVariants.all {
    val ver = versionName
    outputs.all {
        (this as com.android.build.gradle.internal.api.BaseVariantOutputImpl).outputFileName = "P.Rotakey.$ver.apk"
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.06.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.fragment:fragment-ktx:1.8.8")
    implementation("androidx.lifecycle:lifecycle-process:2.9.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.1")
    implementation("androidx.biometric:biometric:1.1.0")
    // 2단계: 주 1회 자동 백업(기기 안에서만 실행, 네트워크 미사용) / SAF 폴더 쓰기
    implementation("androidx.work:work-runtime-ktx:2.10.1")
    implementation("androidx.documentfile:documentfile:1.0.1")
    // 3단계: 자동완성 인라인 추천(키보드 위) UI
    implementation("androidx.autofill:autofill:1.1.0")

    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    // 키 유도(Argon2id): 검증된 네이티브 구현(libargon2) 래퍼. 직접 구현하지 않는다.
    implementation("com.lambdapioneer.argon2kt:argon2kt:1.6.0")

    // PC(JVM) 단위 테스트 전용: Argon2Kt는 안드로이드 네이티브라 JVM에서 실행 불가 → BouncyCastle로 대체.
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.bouncycastle:bcprov-jdk18on:1.81")

    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("org.bouncycastle:bcprov-jdk18on:1.81")
}
