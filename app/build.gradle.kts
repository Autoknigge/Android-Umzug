plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "de.autoknigge.androidumzug"
    compileSdk = 36
    defaultConfig {
        applicationId = "de.autoknigge.androidumzug"
        minSdk = 26
        targetSdk = 36
        versionCode = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionName = "1." + (System.getenv("GITHUB_RUN_NUMBER") ?: "0")
    }
    // "play": zum Veröffentlichen, inzwischen mit denselben Funktionen wie "pro" (Anrufliste, Notizen).
    flavorDimensions += "edition"
    productFlavors {
        create("play") {
            dimension = "edition"
            resValue("string", "app_name", "Android Umzug")
            resValue("bool", "pro", "true")
        }
        create("pro") {
            dimension = "edition"
            applicationIdSuffix = ".pro"
            resValue("string", "app_name", "Android Umzug Pro")
            resValue("bool", "pro", "true")
        }
    }
    val keystoreFile = System.getenv("KEYSTORE_FILE")?.let { file(it) }
    val hasKey = keystoreFile != null && keystoreFile.exists()
    signingConfigs {
        if (hasKey) create("fest") {
            storeFile = keystoreFile
            storePassword = System.getenv("KEYSTORE_PASSWORD")
            keyAlias = System.getenv("KEY_ALIAS")?.ifEmpty { null } ?: "statussicherer"
            keyPassword = System.getenv("KEYSTORE_PASSWORD")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName(if (hasKey) "fest" else "debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    // ZIP mit AES-Passwort
    implementation("net.lingala.zip4j:zip4j:2.11.5")
    implementation("com.google.android.gms:play-services-ads:23.6.0") // AdMob inkl. Einwilligung (UMP)
}
