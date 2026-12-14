package dev.handson.fraudlab.rinha

import java.util.Locale
import kotlin.math.log10
import kotlin.math.max

/**
 * A pontuação oficial (docs/br/AVALIACAO.md e test/test.js), como funções puras.
 * Final = [p99Score] + [Breakdown.detectionScore], cada um em [-3000, 3000].
 */
object Scoring {
  private const val K = 1000.0
  private const val T_MAX_MS = 1000.0
  private const val P99_MIN_MS = 1.0
  private const val P99_MAX_MS = 2000.0
  private const val EPSILON_MIN = 0.001
  private const val BETA = 300.0
  private const val FAILURE_CUT = 0.15
  private const val CUT_SCORE = -3000.0

  /** Cada 10× mais rápido vale +1000; satura em 3000 com p99 ≤ 1 ms; -3000 acima de 2000 ms. */
  fun p99Score(p99Ms: Double): Double = when {
    p99Ms <= 0 -> 0.0 // nenhuma resposta: o test.js devolve 0 para não gerar Infinity
    p99Ms > P99_MAX_MS -> CUT_SCORE
    else -> K * log10(T_MAX_MS / max(p99Ms, P99_MIN_MS))
  }

  /** Matriz de confusão + erros HTTP. Fraude = "positivo" (negar a transação). */
  data class Breakdown(val tp: Long = 0, val tn: Long = 0, val fp: Long = 0, val fn: Long = 0, val errors: Long = 0) {
    val n: Long get() = tp + tn + fp + fn + errors
    val failures: Long get() = fp + fn + errors

    /** E = 1·FP + 3·FN + 5·Err. */
    val weightedErrors: Long get() = fp + 3 * fn + 5 * errors
    val epsilon: Double get() = if (n == 0L) 0.0 else weightedErrors.toDouble() / n
    val failureRate: Double get() = if (n == 0L) 0.0 else failures.toDouble() / n
    val cutTriggered: Boolean get() = failureRate > FAILURE_CUT

    fun detectionScore(): Double =
      if (cutTriggered) CUT_SCORE
      else K * log10(1 / max(epsilon, EPSILON_MIN)) - BETA * log10(1.0 + weightedErrors)

    /** Soma uma resposta: [expectedApproved] é o gabarito; [approved] é o que a API disse (null = erro HTTP). */
    fun add(expectedApproved: Boolean, approved: Boolean?): Breakdown = when {
      approved == null -> copy(errors = errors + 1)
      approved == expectedApproved -> if (approved) copy(tn = tn + 1) else copy(tp = tp + 1)
      approved -> copy(fn = fn + 1) // fraude aprovada
      else -> copy(fp = fp + 1) // legítima negada
    }

    override fun toString(): String = String.format(
      Locale.ROOT,
      "TP=%d TN=%d FP=%d FN=%d Err=%d | falhas=%.2f%% E=%d | score_det=%.2f",
      tp, tn, fp, fn, errors, failureRate * 100, weightedErrors, detectionScore(),
    )
  }
}
