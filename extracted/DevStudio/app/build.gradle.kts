import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "dev.tablauncher"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.tablauncher"
        minSdk = 26
        targetSdk = 34
        versionCode = 12
        versionName = "6.1"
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
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    // serves the 3D assistant from assets over https://appassets.androidplatform.net
    implementation("androidx.webkit:webkit:1.12.1")
}
