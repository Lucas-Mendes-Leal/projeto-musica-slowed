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
