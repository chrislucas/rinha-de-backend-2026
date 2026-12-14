plugins {
  alias(libs.plugins.kotlin.jvm)
  application
}

kotlin {
  jvmToolchain(25)
  // Aviso é erro: o "lint" do Kotlin no lab é o próprio compilador.
  compilerOptions { allWarningsAsErrors = true }
}

dependencies {
  api(platform(libs.jackson.bom))
  api(libs.jackson.databind)
  implementation(libs.jackson.module.kotlin)

  testImplementation(libs.kotlin.test)
  testImplementation(platform(libs.junit.bom))
  testImplementation(libs.junit.jupiter)
  testRuntimeOnly(libs.junit.platform.launcher)
}

application {
  mainClass = "dev.handson.fraudlab.MainKt"
  applicationName = "lab" // ./gradlew :core:installDist → core/build/install/lab/bin/lab
  // 3 milhões de vetores: a versão ingênua (objetos) precisa de heap; as outras, não.
  applicationDefaultJvmArgs = listOf("-Xmx6g", "-XX:+UseParallelGC")
}

tasks.test {
  useJUnitPlatform()
  maxHeapSize = "2g"
  testLogging {
    events("failed")
    exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
  }
}
