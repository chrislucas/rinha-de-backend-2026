package dev.handson.fraudlab.instrument

/**
 * Conta operações por nome (comparações, nós visitados, links atualizados…). Contar é determinístico; tempo não.
 * Compare algoritmos pelos contadores e confirme com o benchmark. Desligado ([OFF]), não faz nada: o algoritmo chama
 * sem testar, e o benchmark passa [OFF]. Não é thread-safe: um por execução.
 */
class Counters(val enabled: Boolean = true) {
  private val values = HashMap<String, LongArray>()

  fun inc(name: String) = add(name, 1)

  fun add(name: String, n: Long) {
    if (enabled) values.getOrPut(name) { LongArray(1) }[0] += n
  }

  operator fun get(name: String): Long = values[name]?.get(0) ?: 0

  fun reset() = values.clear()

  /** Nomes em ordem alfabética. */
  fun names(): List<String> = values.keys.sorted()

  /** Uma linha por contador, alinhada. */
  override fun toString(): String {
    val width = names().maxOfOrNull { it.length } ?: 0
    return names().joinToString("") { "  ${it.padEnd(width)} ${this[it]}\n" }
  }

  companion object {
    val OFF = Counters(enabled = false)
  }
}
