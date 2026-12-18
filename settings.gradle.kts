// Google Maven (dl.google.com) из некоторых сетей отвечает 404, причём непостоянно:
// Gradle успевает найти метаданные на google(), а скачать сам файл не может, и сборка падает.
// Поэтому первым идёт зеркало Aliyun (копия Google Maven), а google() — запасным.
// Если google() у вас работает стабильно, строки с зеркалом можно удалить.
// Зеркало отвечает 502 на артефакты не из Google Maven, поэтому оба источника
// ограничены группами Google (см. googleGroups), остальное идёт в Maven Central.

pluginManagement {
    // Блок вычисляется отдельно от остального файла, поэтому фильтр повторён здесь.
    val googleOnly: org.gradle.api.artifacts.repositories.MavenArtifactRepository.() -> Unit = {
        content {
            includeGroupByRegex("androidx\\..*")
            includeGroupByRegex("com\\.android(\\..*)?")
            includeGroupByRegex("com\\.google\\.android\\..*")
            includeGroupByRegex("com\\.google\\.testing\\..*")
        }
    }
    repositories {
        maven("https://maven.aliyun.com/repository/google", googleOnly)
        google(googleOnly)
        mavenCentral()
        gradlePluginPortal()
    }
}

fun org.gradle.api.artifacts.repositories.MavenArtifactRepository.googleGroups() = content {
    includeGroupByRegex("androidx\\..*")
    includeGroupByRegex("com\\.android(\\..*)?")
    includeGroupByRegex("com\\.google\\.android\\..*")
    includeGroupByRegex("com\\.google\\.testing\\..*")
    includeGroup("com.google.firebase")
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        maven("https://maven.aliyun.com/repository/google") { googleGroups() }
        google { googleGroups() }
        mavenCentral()
    }
}

rootProject.name = "tasbih"
include(":app")
