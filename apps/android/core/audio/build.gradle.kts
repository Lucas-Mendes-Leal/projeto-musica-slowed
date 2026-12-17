// Fase 18 · N4 (ADR 014): motor de som do app nativo. Núcleo em C++17 puro (src/main/cpp/engine,
// compila também no PC para os testes de som), camada JNI fina e o processador do Media3 com a
// cadeia própria (a velocidade fica com o nosso processador, não com o Media3).
plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

val media3Version = "1.11.1"

android {
    namespace = "com.slowcore.core.audio"
    // Media3 1.11 exige compileSdk 36
    compileSdk = 36

    defaultConfig {
        minSdk = 26
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        val rawAbiFilter = (findProperty("abiFilter") as? String)?.trim().orEmpty()
        val configuredAbis =
            if (rawAbiFilter.isEmpty()) listOf("arm64-v8a", "armeabi-v7a", "x86_64")
            else rawAbiFilter.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        ndk {
            abiFilters += configuredAbis
        }
        externalNativeBuild {
            cmake {
                // -O2 mesmo na versão de teste: o som precisa rodar em tempo real
                arguments += listOf("-DCMAKE_BUILD_TYPE=Release")
            }
        }
    }

    // O APK de testes no aparelho mira o mesmo Android dos apps (sem isso o Play Protect bloqueia)
    testOptions {
        targetSdk = 35
    }
    lint {
        targetSdk = 35
    }

    ndkVersion = "27.3.13750724"
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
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
    api("androidx.media3:media3-exoplayer:$media3Version")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
}
