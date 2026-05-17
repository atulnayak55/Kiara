plugins {
    id("com.android.application")
    kotlin("android")
}

android {
    namespace = "dev.kiara"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.kiara"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.11.0")
    implementation("com.google.android.gms:play-services-tflite-gpu:16.4.0")
}
