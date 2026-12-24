plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.example.voiceanswer"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.example.voicephone"
        minSdk = 26
        targetSdk = 34
        versionCode = 58
        versionName = "1.14"
        manifestPlaceholders["appLabel"] = "Голосовой телефон"
        resValue("bool", "is_beta", "false")
        // Бета-сборка (gradle -Pbeta=true): отдельное приложение рядом с обычным, без автообновления
        if (project.hasProperty("beta")) {
            applicationIdSuffix = ".beta"
            versionNameSuffix = "-beta"
            versionName = "1.15"
            versionCode = 59
            manifestPlaceholders["appLabel"] = "Голосовой телефон β"
            resValue("bool", "is_beta", "true")
        }
    }

    signingConfigs {
        create("release") {
            // Постоянный ключ подписи: одинаков при каждой сборке, поэтому обновления
            // ставятся поверх, а Android/Play Protect не видят каждый раз «нового автора».
            storeFile = file("release.jks")
            storePassword = "voiceanswer"
            keyAlias = "voiceanswer"
            keyPassword = "voiceanswer"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}
