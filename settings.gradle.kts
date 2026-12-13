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
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "Eta"
include(":app")

// Fork pt-BR: publica a causa da falha como anotacao do GitHub Actions,
// ja que os logs completos exigem acesso admin ao repositorio.
gradle.buildFinished {
    val failure = result.failure
    if (failure != null) {
        var current: Throwable? = failure
        var depth = 0
        while (current != null && depth < 8) {
            val message = (current.message ?: current.javaClass.name)
                .replace("%", "%25").replace("\n", " | ").take(900)
            println("::error::BUILD_FAILURE[$depth] ${current.javaClass.name}: $message")
            current = current.cause
            depth++
        }
    }
}
