import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

fun leerPropiedades(archivo: File) = Properties().apply {
    if (archivo.exists()) archivo.inputStream().use { load(it) }
}

val versionApp: String = leerPropiedades(rootProject.file("version.properties")).getProperty("version")

// La clave de firma y su contraseña viven fuera del repositorio (ver docs/publicar-version.md).
val firma = leerPropiedades(File(System.getProperty("user.home"), ".lasnotas/keystore.properties"))

android {
    namespace = "io.github.jgarro123.lasnotas"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "io.github.jgarro123.lasnotas"
        minSdk = 29
        targetSdk = 37
        versionName = versionApp
        // 1.2.3 -> 1002003: siempre crece, como exige Android para instalar encima.
        versionCode = versionApp.split(".").map(String::toInt)
            .let { (mayor, menor, parche) -> mayor * 1_000_000 + menor * 1_000 + parche }
            .coerceAtLeast(1)
    }

    signingConfigs {
        if (!firma.isEmpty) {
            create("release") {
                storeFile = file(firma.getProperty("storeFile"))
                storePassword = firma.getProperty("password")
                keyAlias = firma.getProperty("keyAlias")
                keyPassword = firma.getProperty("password")
            }
        }
    }

    buildTypes {
        debug {
            // Se instala al lado de la versión publicada, sin tocar sus datos.
            applicationIdSuffix = ".pruebas"
        }
        release {
            signingConfig = signingConfigs.findByName("release")
        }
        // Para comparar dos versiones en la tablet (docs/rendimiento.md): `-Pmedicion=antes assembleMedicion`.
        // Va igual de rápida que la publicada, pero se instala aparte y sin la clave de firma.
        providers.gradleProperty("medicion").orNull?.let { nombre ->
            create("medicion") {
                initWith(getByName("release"))
                matchingFallbacks += "release"
                signingConfig = signingConfigs.getByName("debug")
                applicationIdSuffix = ".medicion.$nombre"
                resValue("string", "app_name", "Notas $nombre")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
        resValues = true
    }
}

dependencies {
    implementation(project(":secuencias"))

    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.1")

    // Tinta de baja latencia. Todas las piezas deben tener la misma versión.
    implementation("androidx.ink:ink-authoring:1.0.0")
    implementation("androidx.ink:ink-brush:1.0.0")
    implementation("androidx.ink:ink-geometry:1.0.0")
    implementation("androidx.ink:ink-rendering:1.0.0")
    implementation("androidx.ink:ink-strokes:1.0.0")
    implementation("androidx.input:input-motionprediction:1.0.1")

    // Google Drive: permiso de la cuenta y subidas en segundo plano.
    implementation("com.google.android.gms:play-services-auth:22.0.0")
    implementation("androidx.work:work-runtime:2.12.0")

    testImplementation("junit:junit:4.13.2")
    // En las pruebas del PC, org.json de Android es un cascarón vacío: hace falta el real.
    testImplementation("org.json:json:20250517")
}
