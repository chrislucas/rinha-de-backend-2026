package dev.handson.fraudlab.instrument

/**
 * Teste de propriedade mínimo: gera [n] casos com `Rng(seed)` e confere [property] em cada um (ela falha lançando
 * AssertionError, como os asserts do kotlin.test). Na primeira falha, diz o índice, a semente e o caso.
 * Uso típico: comparar o algoritmo com um oráculo de força bruta em entradas pequenas.
 */
fun <T> forAll(seed: Long, n: Int, generator: (Rng) -> T, property: (T) -> Unit) {
  val rng = Rng(seed)
  repeat(n) { i ->
    val case = generator(rng)
    try {
      property(case)
    } catch (e: AssertionError) {
      throw AssertionError("propriedade falhou no caso $i (seed=${seed.toULong()}): ${e.message}\ncaso: $case", e)
    }
  }
}
