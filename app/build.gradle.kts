plugins {
    alias(libs.plugins.ksp)
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// 고정 서명 키: CI가 GitHub Secrets에서 꺼내 임시 파일로 만든 경우에만 쓴다 (키스토어는 저장소에 넣지 않음).
val stableKeystore: String? = System.getenv("OCRNOTE_KEYSTORE_PATH")?.takeIf { file(it).exists() }
// 빌드 번호를 버전 코드로: 새 APK가 항상 이전보다 커서 덮어 설치된다.
val buildNumber: Int = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1

android {
    sourceSets["debug"].assets.srcDir("schemas")
    namespace = "kr.ocrnote"
    compileSdk = 35

    defaultConfig {
        applicationId = "kr.ocrnote"
        minSdk = 26
        targetSdk = 35
        versionCode = buildNumber
        versionName = "0.1.$buildNumber"
    }

    signingConfigs {
        if (stableKeystore != null) create("stable") {
            storeFile = file(stableKeystore)
            storePassword = System.getenv("OCRNOTE_KEYSTORE_PASSWORD")
            keyAlias = "ocrnote"
            keyPassword = System.getenv("OCRNOTE_KEYSTORE_PASSWORD")
        }
    }
    buildTypes {
        debug {
            if (stableKeystore != null) signingConfig = signingConfigs.getByName("stable")
        }
        release {
            isMinifyEnabled = false
            signingConfig = if (stableKeystore != null) signingConfigs.getByName("stable") else signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
    }
    packaging.resources {
        merges += setOf("META-INF/LICENSE.txt", "META-INF/NOTICE.txt")
    }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all { it.maxHeapSize = "3g" }
        }
    }
}

tasks.withType<Test>().configureEach {
    systemProperty("roborazzi.test.record", "true")
    // 작업 034 속도 재기: -Docrnote.perf=full 일 때만 큰 시험 자료로 돈다(docs/034/README.md).
    System.getProperty("ocrnote.perf")?.let { systemProperty("ocrnote.perf", it) }
    outputs.dir(layout.buildDirectory.dir("outputs/roborazzi"))
    testLogging {
        events("failed", "skipped")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

// 테스트는 디버그에서 한 번만
tasks.matching { it.name == "testReleaseUnitTest" }.configureEach { enabled = false }

kotlin {
    jvmToolchain(17)
}

ksp { arg("room.schemaLocation", "$projectDir/schemas") }

dependencies {
    for (module in listOf("authoring", "brush", "strokes", "rendering", "geometry")) {
        implementation("androidx.ink:ink-$module:1.0.0")
    }
    // 서예펜의 저지연(앞 버퍼) 그리기. ink가 이미 쓰는 판과 같다.
    implementation("androidx.graphics:graphics-core:1.0.4")
    implementation(libs.room.runtime)
    implementation("androidx.work:work-runtime-ktx:2.10.1")
    ksp(libs.room.compiler)
    implementation(project(":core"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.icons)
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    // PDF 만들기·글자층 (기기 안에서만)
    implementation(libs.pdfbox.android)
    // 문서 스캐너와 한글 글자 인식 (Google Play 서비스, 기기 안에서 인식)
    implementation("com.google.android.gms:play-services-mlkit-document-scanner:16.0.0")
    implementation("com.google.android.gms:play-services-base:18.5.0")
    implementation("com.google.android.gms:play-services-mlkit-text-recognition-korean:16.0.1")

    testImplementation(libs.robolectric)
    testImplementation(libs.junit4)
    testImplementation("androidx.room:room-testing:2.7.1")
    testImplementation(libs.androidx.test.core)
}

// Robolectric runs Android Ink's JNI calls on the host JVM.
// Each Robolectric SDK needs its own native library, extracted by Ink's JVM loader.
val hostInk by configurations.creating
dependencies {
    hostInk("androidx.ink:ink-nativeloader-jvm:1.0.0@jar")
    testRuntimeOnly(files(hostInk))
}
configurations.matching { it.name.endsWith("UnitTestRuntimeClasspath") }.configureEach {
    exclude(group = "androidx.ink", module = "ink-nativeloader")
    exclude(group = "androidx.ink", module = "ink-nativeloader-android")
}
