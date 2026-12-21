// Fase 18 (ADR 013 e 014): app nativo em Kotlin + Jetpack Compose, instalado ao lado do
// app antigo (`:app`, WebView). Nome e id próprios para os dois conviverem no celular.
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.slowcore.nativo"
    // Media3 1.11 (N4) exige compileSdk 36; o alvo continua 35 como no app antigo
    compileSdk = 36

    defaultConfig {
        applicationId = "com.slowcore.nativo"
        minSdk = 26
        targetSdk = 35
        versionCode = 2
        versionName = "0.2.0"

        // N5.2a: o baixador traz programas para 4 tipos de processador; aqui ficam os mesmos do app antigo
        val abis = (findProperty("abiFilter") as? String)?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        ndk {
            abiFilters += abis.ifEmpty { listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
        }
    }

    packaging {
        jniLibs {
            // o youtubedl-android roda o Python e o FFmpeg como programas: eles precisam estar soltos no aparelho
            useLegacyPackaging = true
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
        // N4.9: o código da versão final, assinado com a chave de teste, para medir o desempenho no
        // celular (a versão de teste roda o Kotlin bem mais devagar). Instala por cima dela, com os dados.
        create("medicao") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            isProfileable = true
            matchingFallbacks += "release"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
    }
}

// N5.6a: a aba Online usa o mesmo script do site do app antigo (gaveta de efeitos, som pelo Web Audio),
// gerado na raiz por `npm run build:android-assets` dentro de app/src/main/assets.
val siteAssetsDir = layout.buildDirectory.dir("generated/siteAssets")
val copySiteAssets = tasks.register<Sync>("copySiteAssets") {
    val source = rootProject.file("app/src/main/assets")
    from(source) { include("slowcore-inject.js", "slowcore-media-hook.js", "textures/*.ogg", "textures/CREDITOS.md", "audio-presets.json") }
    into(siteAssetsDir)
    doFirst {
        if (!File(source, "slowcore-inject.js").isFile) {
            throw GradleException("Falta o script do site: rode `npm run build:android-assets` na raiz do projeto.")
        }
    }
}
android.sourceSets.getByName("main").assets.srcDir(siteAssetsDir)
tasks.named("preBuild") { dependsOn(copySiteAssets) }

dependencies {
    implementation(project(":core:presets"))
    implementation("androidx.webkit:webkit:1.12.1")
    implementation(project(":core:audio"))
    // regras puras do app antigo: timer para dormir, repetir trecho (N4.1c)
    implementation(project(":core:data"))
    // N5.2a: músicas guardadas, importação e downloads, os mesmos do app antigo
    implementation(project(":core:services"))
    // N5.7a: a Bolha, os efeitos em outros apps e o Modo Estúdio, os mesmos do app antigo
    implementation(project(":core:effects"))
    implementation("androidx.media3:media3-session:1.11.1")
    val composeBom = platform("androidx.compose:compose-bom:2025.06.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
    // org.json real nos testes JVM (o android.jar só traz stubs)
    testImplementation("org.json:json:20240303")
}
