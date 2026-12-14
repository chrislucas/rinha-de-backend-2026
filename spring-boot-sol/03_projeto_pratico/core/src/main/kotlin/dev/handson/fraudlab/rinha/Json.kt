package dev.handson.fraudlab.rinha

import tools.jackson.databind.DeserializationFeature
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.KotlinModule

/** O `JsonMapper` do lab (Jackson 3 + módulo Kotlin). Imutável e thread-safe: um só para todos. */
val json: JsonMapper = JsonMapper.builder()
  .addModule(KotlinModule.Builder().build())
  .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
  .build()
