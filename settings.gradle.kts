pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "lasnotas"
include(":app")

// Las animaciones hechas con PNG. No sabe nada de Las notas: se puede llevar a otra app (secuencias/LEEME.md).
include(":secuencias")
project(":secuencias").projectDir = file("secuencias/android")
