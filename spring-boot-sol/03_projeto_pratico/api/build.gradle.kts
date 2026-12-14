plugins {
  alias(libs.plugins.kotlin.jvm)
  alias(libs.plugins.kotlin.spring)
  alias(libs.plugins.spring.boot)
}

kotlin {
  jvmToolchain(25)
  compilerOptions {
    allWarningsAsErrors = true
    freeCompilerArgs.add("-Xjsr305=strict")
  }
}

dependencies {
  // BOM do Spring Boot como platform do Gradle (sem o plugin io.spring.dependency-management):
  // as versões gerenciadas valem, mas o Kotlin 2.5 do catálogo não é rebaixado para o 2.4 do BOM.
  implementation(platform(libs.spring.boot.bom))
  implementation(project(":core"))
  implementation(libs.spring.boot.starter.webmvc)
  implementation(libs.jackson.module.kotlin)

  testImplementation(libs.spring.boot.starter.webmvc.test)
  testImplementation(libs.kotlin.test)
  testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
  useJUnitPlatform()
  testLogging {
    events("failed")
    exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
  }
}

// Só o jar executável (o "plain" não serve para nada aqui).
tasks.named<Jar>("jar") { enabled = false }
