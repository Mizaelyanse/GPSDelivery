plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.gpsdelivery.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.gpsdelivery.app"
        minSdk = 26
        targetSdk = 36
        // Na versão da loja, o número cresce a cada envio (vem do GitHub Actions)
        versionCode = (System.getenv("VERSION_CODE") ?: "1").toInt()
        versionName = "1.0"
    }

    // Chave de envio da Play Store: vem dos secrets do GitHub, nunca do repositório
    val keystorePath: String? = System.getenv("KEYSTORE_PATH")
    signingConfigs {
        // Chave de TESTE fixa (pública, só para as versões de teste): cada APK novo
        // atualiza por cima do anterior, sem desinstalar. A loja usa outra chave.
        getByName("debug") {
            storeFile = file("teste.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (keystorePath != null) {
            create("loja") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (keystorePath != null) signingConfig = signingConfigs.getByName("loja")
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
