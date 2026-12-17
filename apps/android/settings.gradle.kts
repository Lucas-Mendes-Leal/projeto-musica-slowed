pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "SlowCoreStudio"
include(":app")
// Fase 18: app nativo em Kotlin + Compose, instalado ao lado do app antigo
include(":nativo")
// Catálogo de presets gerado de packages/audio-presets (N2.2)
include(":core:presets")
// Dados em Kotlin puro compartilhados pelos dois apps (N3.1a)
include(":core:data")
// Serviços Android compartilhados (downloads, ponte com o PC, importação) (N3.1b)
include(":core:services")
// Efeitos em outros apps: AudioEffect, Modo Estúdio (C++) e regras da Bolha (N3.2a)
include(":core:effects")
// Motor de som do app nativo: C++ + JNI + processador do Media3 (N4)
include(":core:audio")
