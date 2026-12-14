package dev.handson.fraudlab.instrument

/**
 * SplitMix64: pequeno, rápido e IGUAL nos esqueletos Go, Java, Kotlin e Rust do kit. Mesma semente, mesma sequência
 * em qualquer linguagem: dá para gerar um caso num lado e reproduzir no outro. Não é criptográfico.
 * (Não use `kotlin.random.Random(seed)` nos testes do lab: a sequência dele não é a das outras linguagens.)
 */
class Rng(seed: Long) {
  private var state: ULong = seed.toULong()

  fun nextULong(): ULong {
    state += 0x9E3779B97F4A7C15uL
    var z = state
    z = (z xor (z shr 30)) * 0xBF58476D1CE4E5B9uL
    z = (z xor (z shr 27)) * 0x94D049BB133111EBuL
    return z xor (z shr 31)
  }

  /** Inteiro em [0, n). Usa resto (o mesmo das outras linguagens). */
  fun nextInt(n: Int): Int {
    require(n > 0) { "n deve ser > 0" }
    return (nextULong() % n.toULong()).toInt()
  }

  /** Número em [0, 1). */
  fun nextDouble(): Double = (nextULong() shr 11).toDouble() / (1L shl 53)

  /** Fisher–Yates, de trás para a frente. */
  fun <T> shuffle(list: MutableList<T>) {
    for (i in list.lastIndex downTo 1) {
      val j = nextInt(i + 1)
      list[i] = list[j].also { list[j] = list[i] }
    }
  }

  fun shuffle(a: IntArray) {
    for (i in a.lastIndex downTo 1) {
      val j = nextInt(i + 1)
      a[i] = a[j].also { a[j] = a[i] }
    }
  }
}
