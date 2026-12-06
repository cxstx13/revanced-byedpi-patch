pluginManagement {
    repositories {
        gradlePluginPortal()
        google()
        mavenCentral()
    }
}

rootProject.name = "morphe-byedpi-patch"

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        google()
        mavenCentral()
    }
}

if (file("morphe-patcher").exists()) {
    includeBuild("morphe-patcher") {
        dependencySubstitution {
            substitute(module("app.morphe:morphe-patcher")).using(project(":patcher"))
        }
    }
}

include(":app")
