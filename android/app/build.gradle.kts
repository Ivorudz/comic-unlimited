plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// La llave para firmar el APK llega desde un secreto de GitHub (nunca está en el código).
// Sin esa llave se firma con la de prueba: se instala igual, pero para actualizar hay que desinstalar antes.
val keystoreFile = System.getenv("ANDROID_KEYSTORE_FILE")

android {
    namespace = "com.comicunlimited.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.comicunlimited.app"
        minSdk = 26
        targetSdk = 35
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "0.21"
        // El servidor común de la comunidad: dirección y clave pública, desde los secretos de GitHub (nunca en el código).
        fun secret(name: String) = "\"" + (System.getenv(name) ?: "").filter { it.isLetterOrDigit() || it in ":/._-" } + "\""
        buildConfigField("String", "COMMUNITY_URL", secret("COMMUNITY_URL"))
        buildConfigField("String", "COMMUNITY_KEY", secret("COMMUNITY_KEY"))
    }

    signingConfigs {
        if (keystoreFile != null) {
            create("release") {
                storeFile = file(keystoreFile)
                storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
                // Alcanza con dos secretos: la clave en base64 y su contraseña.
                keyAlias = System.getenv("ANDROID_KEY_ALIAS")?.takeIf { it.isNotBlank() } ?: "comicunlimited"
                keyPassword = System.getenv("ANDROID_KEY_PASSWORD")?.takeIf { it.isNotBlank() }
                    ?: System.getenv("ANDROID_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            // Solo para probar en un teléfono virtual la versión final (nunca se usa al compilar en GitHub).
            isDebuggable = System.getenv("CU_PROBAR_FINAL") == "1"
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (keystoreFile != null) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
            // Solo las versiones para teléfonos (el traductor trae una pieza de ~15 MB por cada tipo de procesador).
            if (System.getenv("CU_PROBAR_FINAL") != "1") ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
        }
    }

    // Las piezas nativas van comprimidas dentro del APK (se baja más rápido).
    packaging { jniLibs { useLegacyPackaging = true } }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    // Solo piezas oficiales de Google (y, desde la etapa 2, una para abrir .cbr/.cb7).
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    // Navegador de Marvel Comics: scripts al empezar cada página y mensajes de la página (biblioteca oficial de Google).
    implementation("androidx.webkit:webkit:1.12.1")
    // La única biblioteca que no es de Google: libarchive (la misma que usa el iPhone) para abrir .cbr, .cb7 y .cbt.
    implementation("me.zhanghai.android.libarchive:library:1.1.6")
    // Traducción de los textos de Comic Vine en el teléfono (ML Kit de Google; baja el idioma la primera vez).
    implementation("com.google.mlkit:translate:17.0.3")
    // Escanear el código QR de una invitación a la comunidad (escáner de Google; sin permiso de cámara para la app).
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
    testImplementation("junit:junit:4.13.2")
    // Solo para las pruebas (no va en la app): el lector de JSON que en el teléfono trae Android.
    testImplementation("org.json:json:20240303")
}
