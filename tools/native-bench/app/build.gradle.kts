// Bancada da N0.3 (app nativo): mede o custo do motor de som no celular. Não é o app final.
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val media3 = (findProperty("media3Version") as? String) ?: "1.11.1"

android {
    namespace = "com.slowcore.bench"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.slowcore.bench"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        ndk { abiFilters += listOf("arm64-v8a") }
    }
    ndkVersion = "27.3.13750724"
    externalNativeBuild {
        cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.22.1" }
    }
    buildTypes {
        // A medição usa a versão "release" (com otimização), assinada com a chave de teste
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-session:$media3")
}
