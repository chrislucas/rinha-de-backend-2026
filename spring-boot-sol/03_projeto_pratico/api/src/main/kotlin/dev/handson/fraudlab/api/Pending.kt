package dev.handson.fraudlab.api

import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.web.ErrorResponseException

/**
 * O placeholder do backend: a rota existe, mas o código dela nasce no passo [step] do GUIA.
 * Responde `501 Not Implemented` em `application/problem+json` (RFC 9457) com `{"passo": N}`.
 */
fun pendingStep(step: Int): Nothing {
  val problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_IMPLEMENTED, "nasce no passo $step do GUIA.md")
  problem.title = "Not Implemented"
  problem.setProperty("passo", step)
  throw ErrorResponseException(HttpStatus.NOT_IMPLEMENTED, problem, null)
}
