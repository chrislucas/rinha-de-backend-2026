package dev.handson.fraudlab.instrument

import java.util.Locale

/** Resumo das execuções medidas. */
data class Stats(val name: String, val runs: Int, val minNanos: Long, val medianNanos: Long, val meanNanos: Long, val maxNanos: Long) {
  override fun toString() =
    "$name: mediana ${formatNanos(medianNanos)} (min ${formatNanos(minNanos)}, média ${formatNanos(meanNanos)}, " +
      "max ${formatNanos(maxNanos)}, $runs execuções)"
}

/** Guarda o último resultado para o JIT não eliminar a chamada medida. */
@Volatile
private var sink: Any? = null

/**
 * Mini-benchmark para comparar versões de um algoritmo na CLI. Na JVM, o aquecimento importa (JIT): os números só
 * valem depois dele, e comparam versões na mesma máquina. Para números publicáveis, use JMH (kotlinx-benchmark).
 */
fun <T> measure(name: String, warmup: Int = 5, runs: Int = 10, fn: () -> T): Stats {
  val w = if (warmup <= 0) 5 else warmup
  val r = if (runs <= 0) 10 else runs
  repeat(w) { sink = fn() }
  val d = LongArray(r) {
    val start = System.nanoTime()
    sink = fn()
    System.nanoTime() - start
  }
  d.sort()
  return Stats(name, r, d.first(), d[r / 2], d.sum() / r, d.last())
}

/** Duração legível, sempre com ponto decimal (independe do locale da máquina). */
fun formatNanos(nanos: Long): String = when {
  nanos >= 1_000_000 -> String.format(Locale.ROOT, "%.3fms", nanos / 1e6)
  nanos >= 1_000 -> String.format(Locale.ROOT, "%.3fµs", nanos / 1e3)
  else -> "${nanos}ns"
}
