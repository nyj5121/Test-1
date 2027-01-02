plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "app.paperscan"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.paperscan.scanner"
        minSdk = 29
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
        ndk { abiFilters += listOf("arm64-v8a") }
    }

    // 빌드 서버가 바뀌어도 서명이 같아야 업데이트가 덮어 설치된다 (개인용 디버그 빌드 전용 열쇠)
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.core:core-ktx:1.13.1")
    // 문서 스캐너(모서리 자동 인식, 여러 장, 갤러리 가져오기) - 무료, 구글 플레이 서비스 사용
    implementation("com.google.android.gms:play-services-mlkit-document-scanner:16.0.0")
    // 글자 인식(한국어+영어), 기기 안에서 처리
    implementation("com.google.mlkit:text-recognition-korean:16.0.1")
    // 카메라(연속 자동 스캔)
    val camerax = "1.3.4"
    implementation("androidx.camera:camera-core:$camerax")
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")
    implementation("androidx.camera:camera-view:$camerax")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    // 종이 모서리 찾기와 반듯하게 펴기
    implementation("org.opencv:opencv:4.9.0")
}
