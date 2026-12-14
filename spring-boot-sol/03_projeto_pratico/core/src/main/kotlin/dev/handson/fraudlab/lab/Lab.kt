package dev.handson.fraudlab.lab

import dev.handson.fraudlab.instrument.Counters
import dev.handson.fraudlab.instrument.Rng
import dev.handson.fraudlab.instrument.Tracer
import java.io.PrintStream

/** Placeholder do laboratório: o experimento (ou função) existe, mas o código dele nasce no passo [step]. */
class PendingStepException(val step: Int) : RuntimeException("pendente: nasce no passo $step do GUIA.md")

/** Uso: `fun solve(...): Solution = pending(3)`. */
fun pending(step: Int): Nothing = throw PendingStepException(step)

/**
 * O que um experimento recebe: saída, argumentos e instrumentos já configurados pela CLI.
 * [counters] e [tracer] existem sempre; ficam desligados com --no-counters / sem --trace.
 */
data class Env(
  val out: PrintStream,
  val args: List<String>,
  val seed: Long,
  val rng: Rng,
  val counters: Counters,
  val tracer: Tracer,
)

/** Uma entrada da CLI (o equivalente à tela de um lab Android). [step]: passo do GUIA em que nasce; 0 = pronto. */
data class Experiment(
  val name: String,
  val step: Int,
  val description: String,
  val run: (Env) -> Unit,
)

/** Os experimentos na ordem em que foram registrados; nomes únicos. */
class Registry(vararg experiments: Experiment) {
  val all: List<Experiment> = experiments.toList()

  init {
    all.forEach { require(it.name.isNotBlank()) { "experimento sem nome" } }
    val dup = all.groupBy { it.name }.filterValues { it.size > 1 }.keys
    require(dup.isEmpty()) { "experimento duplicado: $dup" }
  }

  fun find(name: String): Experiment? = all.firstOrNull { it.name == name }
}
