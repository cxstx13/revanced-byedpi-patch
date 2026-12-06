pluginManagement {
    repositories {
        gradlePluginPortal()
        google()
        maven {
            url = uri("https://googleapis.com")
        }
        mavenCentral()
        maven {
            val host = "maven.pkg." + "github.com"
            url = uri("https://$host/revanced/registry")
            credentials {
                username = System.getenv("GITHUB_ACTOR") ?: ""
                password = System.getenv("GITHUB_TOKEN") ?: ""
            }
        }
    }
}

plugins {
    id("app.revanced.patches") version "1.0.0-dev.7"
}

rootProject.name = "revanced-byedpi-patch"

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        google()
        maven {
            url = uri("https://googleapis.com")
        }
        mavenCentral()
        maven {
            val host = "maven.pkg." + "github.com"
            url = uri("https://$host/revanced/registry")
            credentials {
                username = System.getenv("GITHUB_ACTOR") ?: ""
                password = System.getenv("GITHUB_TOKEN") ?: ""
            }
        }
    }
}

include(":app")
