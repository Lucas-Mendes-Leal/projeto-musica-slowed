plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.slowcore.studio"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.slowcore.studio"
        minSdk = 26
        targetSdk = 35
        versionCode = 28
        versionName = "0.24.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Motor nativo da Camada B (5C.3): celulares ARM + x86_64 para o emulador
        // Etapa P3.4: permite gerar APK enxuto via `-PabiFilter=arm64-v8a` mantendo universal por padrão (CI)
        val supportedAbis = setOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
        val rawAbiFilter = (findProperty("abiFilter") as? String)?.trim().orEmpty()
        val configuredAbis =
            if (rawAbiFilter.isEmpty()) {
                listOf("arm64-v8a", "armeabi-v7a", "x86_64")
            } else {
                rawAbiFilter
                    .split(',')
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .onEach { abi ->
                        if (abi !in supportedAbis) {
                            throw GradleException("ABI inválida em -PabiFilter: $abi")
                        }
                    }
            }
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

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    androidResources {
        noCompress += listOf("js", "html", "css", "wav")
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

dependencies {
    val youtubedlAndroidVersion = "0.18.1"
    implementation(project(":core:data"))
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("androidx.media:media:1.7.0")
    implementation("io.github.junkfood02.youtubedl-android:library:$youtubedlAndroidVersion")
    implementation("io.github.junkfood02.youtubedl-android:ffmpeg:$youtubedlAndroidVersion")
    testImplementation("junit:junit:4.13.2")
    // org.json real nos testes JVM (o android.jar só traz stubs)
    testImplementation("org.json:json:20240303")
    // Testes no aparelho real (motor AudioEffect)
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
}
