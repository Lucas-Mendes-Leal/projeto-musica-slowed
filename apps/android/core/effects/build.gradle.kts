// Fase 18 · N3.2a: efeitos em outros apps, usados pelo app antigo e pelo app nativo: motor
// AudioEffect (sessões de áudio dos players), Modo Estúdio (captura + tom ao vivo em C++ com
// Signalsmith Stretch) e as regras puras da Bolha. Os pacotes continuam com.slowcore.studio.*;
// os serviços e a tela de consentimento seguem declarados no manifesto de cada app.
plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.slowcore.core.effects"
    compileSdk = 35

    defaultConfig {
        minSdk = 26
        // Mesmas ABIs do app (-PabiFilter=arm64-v8a gera só a do celular)
        val rawAbiFilter = (findProperty("abiFilter") as? String)?.trim().orEmpty()
        val configuredAbis =
            if (rawAbiFilter.isEmpty()) listOf("arm64-v8a", "armeabi-v7a", "x86_64")
            else rawAbiFilter.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        ndk {
            abiFilters += configuredAbis
        }
    }

    // NDK r27 (suporte longo); CMake 3.22.1 é o padrão do plugin Android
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
    // as regras de mistura e o estado do efeito vêm de :core:data
    api(project(":core:data"))
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
