package dev.handson.fraudlab.experiments

import dev.handson.fraudlab.instrument.Counters
import dev.handson.fraudlab.instrument.Rng
import dev.handson.fraudlab.instrument.Tracer
import dev.handson.fraudlab.instrument.measure
import dev.handson.fraudlab.lab.Env
import dev.handson.fraudlab.lab.Experiment
import dev.handson.fraudlab.lab.Registry
import dev.handson.fraudlab.lab.pending

/**
 * Registro da CLI. Cada experimento do lab é um placeholder que aponta o passo do GUIA em que nasce; o passo troca o
 * `{ pending(N) }` pela função do experimento. "instrumentos" mostra os instrumentos prontos.
 */
fun registry() = Registry(
  Experiment("instrumentos", 0, "demonstra contadores, trace, gerador e benchmark", ::instruments),
  Experiment("vetorizar", 1, "vetoriza payloads de exemplo (as 14 dimensões)") { pending(1) },
  Experiment("memoria", 2, "carrega as 3M referências como objetos: heap e tempo") { pending(2) },
  Experiment("acuracia", 3, "detecção sobre test-data.json × gabarito oficial") { pending(3) },
  Experiment("bench", 8, "latência e contadores por consulta, por variante") { pending(8) },
  Experiment("preprocessar", 9, "gera os binários de data/ (int16 e índices)") { pending(9) },
  Experiment("crescimento", 10, "distâncias calculadas × tamanho do dataset") { pending(10) },
  Experiment("arvore", 11, "trace da KD-tree num dataset pequeno") { pending(11) },
  Experiment("ivf", 12, "varre nprobe: recall, erros de detecção e latência") { pending(12) },
)

/** Ordena uma permutação pequena por inserção só para exercitar os instrumentos. */
internal fun instruments(env: Env) {
  val n = env.args.firstOrNull()?.toInt() ?: 8
  val a = IntArray(n) { it }
  env.rng.shuffle(a)
  env.out.println("entrada: ${a.contentToString()}")
  insertionSort(a, env.counters, env.tracer)
  env.out.println("saída:   ${a.contentToString()}")

  val input = IntArray(1000)
  val rng = Rng(env.seed)
  env.out.println(
    measure("insertion sort n=1000") {
      for (i in input.indices) input[i] = rng.nextInt(1_000_000)
      insertionSort(input, Counters.OFF, Tracer.OFF)
      input
    },
  )
}

internal fun insertionSort(a: IntArray, c: Counters, tr: Tracer) {
  for (i in 1 until a.size) {
    for (j in i downTo 1) {
      c.inc("comparisons")
      if (a[j - 1] <= a[j]) break
      a[j - 1] = a[j].also { a[j] = a[j - 1] }
      c.inc("swaps")
      tr.event(1) { "troca ${j - 1}↔$j → ${a.contentToString()}" }
    }
  }
}
