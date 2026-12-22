// 独立子项目：不并入主工程构建，main 构建不受影响。
// 构建方式（CI）：./gradlew -p keygen assembleRelease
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
rootProject.name = "keygen"
include(":app")
