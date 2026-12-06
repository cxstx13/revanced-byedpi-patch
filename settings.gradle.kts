pluginManagement {
    repositories {
        gradlePluginPortal()
        google()
        mavenCentral()
        maven {
            val rvHost = "maven.revanced." + "app"
            url = uri("https://$rvHost")
        }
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

rootProject.name = "revanced-byedpi-patch"

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        google()
        mavenCentral()
        maven {
            val rvHost = "maven.revanced." + "app"
            url = uri("https://$rvHost")
        }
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
