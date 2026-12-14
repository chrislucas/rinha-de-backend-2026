plugins {
  alias(libs.plugins.kotlin.jvm)
  application
}

kotlin {
  jvmToolchain(25)
  compilerOptions { allWarningsAsErrors = true }
}

dependencies {
  implementation(project(":core"))
  implementation(libs.hdrhistogram)

  testImplementation(libs.kotlin.test)
  testImplementation(platform(libs.junit.bom))
  testImplementation(libs.junit.jupiter)
  testRuntimeOnly(libs.junit.platform.launcher)
}

application {
  mainClass = "dev.handson.fraudlab.loadtest.MainKt"
  applicationName = "loadtest" // ./gradlew :loadtest:installDist → loadtest/build/install/loadtest/bin/loadtest
}

tasks.test {
  useJUnitPlatform()
  testLogging {
    events("failed")
    exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
  }
}
