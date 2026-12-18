// Google Maven (dl.google.com) из некоторых сетей отвечает 404, причём непостоянно:
// Gradle успевает найти метаданные на google(), а скачать сам файл не может, и сборка падает.
// Поэтому первым идёт зеркало Aliyun (копия Google Maven), а google() — запасным.
// Если google() у вас работает стабильно, строки с зеркалом можно удалить.
pluginManagement {
    repositories {
        maven("https://maven.aliyun.com/repository/google")
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        maven("https://maven.aliyun.com/repository/google")
        google()
        mavenCentral()
    }
}

rootProject.name = "tasbih"
include(":app")
