import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    kotlin("android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.menuapp.android"
    compileSdk = 36
    buildToolsVersion = "35.0.0"

    defaultConfig {
        applicationId = "com.menuapp.android"
        minSdk = 23
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    buildTypes {
        debug {
            val token = providers.environmentVariable("MENU_DEV_ANDROID_TOKEN").orElse("").get()
            require(token.isEmpty() || token.matches(Regex("[a-zA-Z0-9_-]{32,128}"))) {
                "MENU_DEV_ANDROID_TOKEN must be an opaque local development token."
            }
            buildConfigField("String", "LOCAL_MENU_TOKEN", "\"$token\"")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    // Reuse the pinned Gradle distribution's JVM test libraries offline.
    val testLib = System.getenv("A09_GRADLE_LIB")?.let { file(it) } ?: gradle.gradleHomeDir!!.resolve("lib")
    testImplementation(files(testLib.resolve("junit-4.13.2.jar"), testLib.resolve("hamcrest-core-1.3.jar")))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.material3:material3:1.3.2")
    implementation("androidx.camera:camera-camera2:1.4.2")
    implementation("androidx.camera:camera-lifecycle:1.4.2")
    implementation("androidx.camera:camera-view:1.4.2")
    implementation("androidx.work:work-runtime:2.10.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    debugImplementation("com.squareup.okhttp3:okhttp:4.12.0")
}
