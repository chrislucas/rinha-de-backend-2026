package dev.handson.fraudlab.instrument

/**
 * Guarda eventos do algoritmo (um por linha, indentados pela profundidade da recursão) até um limite; o resto é
 * contado em [dropped]. Use para ver o algoritmo andar em entradas pequenas. [event] é `inline`: desligado, a
 * mensagem nem é montada.
 */
class Tracer(val enabled: Boolean = true, limit: Int = 1000) {
  private val limit = if (limit <= 0) 1000 else limit
  private val events = ArrayList<String>()

  var dropped = 0
    private set

  inline fun event(depth: Int, message: () -> String) {
    if (enabled) record(depth, message())
  }

  @PublishedApi
  internal fun record(depth: Int, message: String) {
    if (events.size >= limit) dropped++ else events += "  ".repeat(depth) + message
  }

  fun events(): List<String> = events.toList()

  companion object {
    val OFF = Tracer(enabled = false)
  }
}
