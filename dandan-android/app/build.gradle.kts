plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "app.dandan"
    compileSdk = 35

    defaultConfig {
        // 예전 설치본과 부딪힐 때를 위해 -PappId=... 로 패키지 이름만 바꿔 빌드할 수 있다
        applicationId = (findProperty("appId") as String?) ?: "app.dandan.lock"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "0.1"
        // -PappAlt=1 이면 이름과 아이콘만 다른 대체판(기능은 같다)
        val alt = findProperty("appAlt") != null
        manifestPlaceholders["appLabel"] = if (alt) "다짐" else "@string/app_name"
        manifestPlaceholders["appIcon"] = if (alt) "@mipmap/ic_launcher_alt" else "@mipmap/ic_launcher"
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

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
    buildFeatures {
        compose = true
    }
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
    testImplementation("junit:junit:4.13.2")
}
