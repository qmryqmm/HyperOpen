// Gradle 工程配置：声明插件仓库、依赖源（含 Xposed API 与 JitPack）及包含模块
pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven { url = java.net.URI("https://api.xposed.info/") }
        maven { url = java.net.URI("https://jitpack.io/") }
    }
}

rootProject.name = "HyperOpen"
include(":app")
