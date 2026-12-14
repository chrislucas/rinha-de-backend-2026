package dev.handson.fraudlab.api

import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RestController

// TODO(passo 4): troque este controller pelo do GUIA (carrega o motor de busca e responde de verdade).
@RestController
class FraudController {
  @GetMapping("/ready")
  fun ready(): ResponseEntity<Void> = ResponseEntity.ok().build()

  @PostMapping("/fraud-score")
  fun fraudScore(): Nothing = pendingStep(4)
}
