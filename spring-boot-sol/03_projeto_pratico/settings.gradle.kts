pluginManagement {
  repositories {
    mavenCentral()
    gradlePluginPortal()
  }
}

plugins {
  // Baixa o JDK do toolchain se ele não estiver instalado.
  id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
  repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
  repositories { mavenCentral() }
}

rootProject.name = "FraudLab"

// core: o assunto (vetorização, busca vetorial, formatos) + a CLI de experimentos. Sem Spring.
// api: o servidor HTTP da Rinha (Spring Boot), que usa o core.
// loadtest: o gerador de carga que mede p99 e calcula a pontuação oficial.
include("core", "api", "loadtest")
