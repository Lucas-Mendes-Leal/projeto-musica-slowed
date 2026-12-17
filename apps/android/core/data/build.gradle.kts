// Fase 18 · N3.1a: dados do app em Kotlin puro (playlists, coleções, histórico, rádios, letras e
// fontes de letra, retomada, lançamentos, backup, links e estado do efeito), usados pelo app
// antigo e pelo app nativo. Os pacotes continuam com.slowcore.studio.* para não mudar nada no app
// antigo; os testes vieram junto e rodam na JVM.
plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.slowcore.core.data"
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
    testImplementation("junit:junit:4.13.2")
    // org.json real nos testes JVM (o android.jar só traz stubs)
    testImplementation("org.json:json:20240303")
}
