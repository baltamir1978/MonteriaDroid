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
rootProject.name = "MonteriaDroid"
include(":app")

// Lo que comparten las apps (tema Material 3 Expressive): el repositorio droid-common, clonado en
// la carpeta de al lado. Gradle sustituye `es.altamirano:common` por él.
includeBuild("../droid-common")
