// 블로그도우미 안드로이드 앱 (순수 네이티브, Kotlin + Compose). AI 는 서버(/api/*)를 그대로 쓴다.
// 서명: debug 빌드와 direct 배포본(assembleDirectRelease)은 이 PC 의 ~/.android/debug.keystore (예전 TWA 앱과 같은 키라 덮어 설치된다).
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.blogdoumi.app"
    compileSdk {
        version = release(37)
    }
    defaultConfig {
        applicationId = "com.blogdoumi.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 25
        versionName = "4.10"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"   // 가상 폰 스모크 시험 (connectedDirectDebugAndroidTest)
    }
    // 정식 서명 (플레이 등록용): 프로젝트 밖 %USERPROFILE%\.blogdoumi\keystore.properties 가 있을 때만.
    // 키는 사용자가 직접 만든다. 없으면 release 는 서명 없이 만들어진다 (빌드는 깨지지 않음)
    val keyFile = File(System.getProperty("user.home"), ".blogdoumi/keystore.properties")
    val keyProps = Properties().apply { if (keyFile.isFile) keyFile.inputStream().use { load(it) } }
    if (keyFile.isFile) signingConfigs {
        create("release") {
            storeFile = File(keyProps.getProperty("storeFile"))
            storePassword = keyProps.getProperty("storePassword")
            keyAlias = keyProps.getProperty("keyAlias")
            keyPassword = keyProps.getProperty("keyPassword")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false   // 서명은 아래 flavor 마다 (build type 에 넣으면 flavor 설정을 덮는다)
        }
    }
    // direct = APK 를 직접 설치 (앱 안 업데이트 포함) / play = 구글 플레이용 (업데이트는 플레이가, 설치 권한 없음)
    // 배포용 direct 는 release 빌드(debuggable 아님, 회사 SSL 검사 인증서 없음)를 debug.keystore 로 서명한다:
    // 설치된 앱과 같은 서명이어야 덮어 설치·앱 안 업데이트가 된다. play 는 keystore.properties 가 있을 때만 정식 키
    flavorDimensions += "dist"
    productFlavors {
        create("direct") {
            dimension = "dist"
            signingConfig = signingConfigs.getByName("debug")
        }
        create("play") {
            dimension = "dist"
            if (keyFile.isFile) signingConfig = signingConfigs.getByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    // 3.7 규칙 엔진 다리 시험(RulesJsTest)이 JVM 시험과 같은 golden 을 읽게 시험 APK assets 에 함께 넣는다 (앱 APK 에는 안 들어감)
    sourceSets.getByName("androidTest").assets.srcDir("src/test/resources")
    buildFeatures {
        compose = true
        buildConfig = true   // 앱 안 업데이트가 BuildConfig.VERSION_CODE 로 새 버전을 알아본다
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    debugImplementation(libs.androidx.compose.ui.tooling)
    testImplementation(libs.junit)
    testImplementation(libs.org.json)   // 기기의 org.json 은 JVM 시험에서 못 쓰므로 진짜 것을 넣는다
    // 가상 폰 스모크 시험 전용 (앱 APK 에는 안 들어감)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
}

// 예전 점검 명령(testDebugUnitTest)이 그대로 되게: 버전이 둘이 된 뒤에도 direct 빌드로 규칙 점검을 돌린다
tasks.register("testDebugUnitTest") { dependsOn("testDirectDebugUnitTest") }
