// Fase 18 · N3.1b: serviços que dependem do Android, usados pelo app antigo e pelo app nativo:
// downloads do YouTube (youtubedl-android + FFmpeg) e cookies, ponte com o PC (e de letras),
// importação de músicas do aparelho e o PersonalPlaylistManager, que junta tudo com os dados de
// :core:data. Os pacotes continuam com.slowcore.studio.* para não mudar nada no app antigo.
// O empacotamento das bibliotecas nativas (ABIs, useLegacyPackaging) fica em cada app.
plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.slowcore.core.services"
    compileSdk = 35
    defaultConfig {
        minSdk = 26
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
    val youtubedlAndroidVersion = "0.18.1"
    // o gerenciador devolve tipos de :core:data (lojas, faixas, histórico)
    api(project(":core:data"))
    implementation("io.github.junkfood02.youtubedl-android:library:$youtubedlAndroidVersion")
    implementation("io.github.junkfood02.youtubedl-android:ffmpeg:$youtubedlAndroidVersion")
    testImplementation("junit:junit:4.13.2")
    // org.json real nos testes JVM (o android.jar só traz stubs)
    testImplementation("org.json:json:20240303")
}
