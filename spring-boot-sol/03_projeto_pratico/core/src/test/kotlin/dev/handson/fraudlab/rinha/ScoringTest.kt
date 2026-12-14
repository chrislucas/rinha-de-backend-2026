package dev.handson.fraudlab.rinha

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ScoringTest {
  // A tabela "Exemplos de pontuação" de docs/br/AVALIACAO.md, N = 5000.
  private fun row(fp: Long, fn: Long, err: Long, p99Ms: Double, p99: Double, det: Double) {
    val b = Scoring.Breakdown(tn = 5000 - fp - fn - err, fp = fp, fn = fn, errors = err)
    assertEquals(p99, Scoring.p99Score(p99Ms), 0.01, "p99 de $p99Ms ms")
    assertEquals(det, b.detectionScore(), 0.01, "detecção com $b")
  }

  @Test
  fun matchesTheTableOfTheOfficialDocs() {
    row(0, 0, 0, 1.0, 3000.0, 3000.0)
    row(5, 5, 0, 3.0, 2522.88, 2001.27)
    row(0, 0, 0, 100.0, 1000.0, 3000.0)
    row(30, 20, 0, 10.0, 2000.0, 1157.02)
    row(100, 50, 0, 300.0, 522.88, 581.13)
    row(500, 250, 0, 200.0, 698.97, -327.12)
    row(500, 300, 0, 10.0, 2000.0, -3000.0)
    row(0, 0, 5000, 60000.0, -3000.0, -3000.0)
  }

  @Test
  fun breakdownClassifiesEachAnswer() {
    val b = Scoring.Breakdown()
      .add(expectedApproved = false, approved = false) // fraude negada: TP
      .add(expectedApproved = true, approved = true) // legítima aprovada: TN
      .add(expectedApproved = true, approved = false) // legítima negada: FP
      .add(expectedApproved = false, approved = true) // fraude aprovada: FN
      .add(expectedApproved = true, approved = null) // erro HTTP
    assertEquals(Scoring.Breakdown(tp = 1, tn = 1, fp = 1, fn = 1, errors = 1), b)
    assertEquals(1 + 3 + 5, b.weightedErrors)
    assertTrue(b.cutTriggered) // 3 falhas em 5
  }
}
