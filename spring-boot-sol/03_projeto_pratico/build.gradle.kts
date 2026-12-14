// Os plugins são declarados aqui uma vez (versões do catálogo) e aplicados em cada módulo.
plugins {
  alias(libs.plugins.kotlin.jvm) apply false
  alias(libs.plugins.kotlin.spring) apply false
  alias(libs.plugins.spring.boot) apply false
}
