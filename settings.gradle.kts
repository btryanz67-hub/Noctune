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
        google {
            content {
                excludeGroup("com.github.styropyr0.PrismalAGSL")
            }
        }
        mavenCentral {
            content {
                excludeGroup("com.github.styropyr0.PrismalAGSL")
            }
        }
        maven("https://jitpack.io") {
            content {
                includeGroup("com.github.racra")
                includeGroup("com.github.styropyr0")
                includeGroup("com.github.styropyr0.PrismalAGSL")
            }
        }
    }
}

rootProject.name = "Noctune"
include(":app")
