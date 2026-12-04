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

rootProject.name = "kubai-icons-compose"

include(":kubai-icons-core")
include(":kubai-icons-layered")
include(":kubai-icons-duotone")
include(":kubai-icons-line")
include(":sample")
