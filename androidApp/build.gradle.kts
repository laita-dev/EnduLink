plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    kotlin("android")
}

android {
    namespace = "com.oscar.endulink"
    compileSdk = libs.versions.android.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.oscar.endulink.test"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()

        val envVersionName = project.findProperty("appVersionName") as? String
        val envVersionCode = (project.findProperty("appVersionCode") as? String)?.toIntOrNull()

        val resolvedVersionName = envVersionName ?: "0.2.0-test"
        val baseVersion = resolvedVersionName.substringBefore("-")
        val versionParts = baseVersion.split(".").mapNotNull { it.toIntOrNull() }
        val derivedVersionCode = if (versionParts.size >= 3) {
            versionParts[0] * 10000 + versionParts[1] * 100 + versionParts[2]
        } else {
            200
        }

        versionCode = envVersionCode ?: derivedVersionCode
        versionName = resolvedVersionName
        resourceConfigurations += listOf("es", "en")
    }

    signingConfigs {
        create("release") {
            storeFile = file("endulink-keystore.jks")
            storePassword = "***REMOVED***"
            keyAlias = "endulink"
            keyPassword = "***REMOVED***"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            ndk {
                abiFilters += listOf("armeabi-v7a", "arm64-v8a")
            }
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            signingConfig = signingConfigs.getByName("release")
        }
    }

    packaging {
        resources {
            excludes += listOf(
                "META-INF/INDEX.LIST",
                "META-INF/io.netty.versions.properties",
                "DebugProbesKt.bin"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation(projects.shared)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
}

