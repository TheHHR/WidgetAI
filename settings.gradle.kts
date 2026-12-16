pluginManagement {
    repositories {
        google { content { excludeGroupByRegex("com\\.google\\.devtools\\.ksp(\\..*)?") } }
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
rootProject.name = "WidgetAI"
include(":app")
