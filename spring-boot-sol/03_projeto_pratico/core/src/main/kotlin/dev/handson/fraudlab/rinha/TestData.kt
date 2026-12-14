package dev.handson.fraudlab.rinha

import dev.handson.fraudlab.fraud.Transaction
import java.nio.file.Path
import tools.jackson.module.kotlin.treeToValue

/**
 * Uma entrada de `test/test-data.json`: o payload (objeto e JSON cru) e a resposta que o rotulador oficial calculou
 * (k-NN exato, k = 5, distância euclidiana, força bruta).
 *
 * Usar estas entradas para **medir** (acurácia, carga) é o que o teste oficial faz. Usá-las como referência ou
 * *lookup* dentro da API é proibido pelas regras (docs/br/REGRAS_DE_DETECCAO.md).
 */
class TestEntry(
  val request: Transaction,
  val requestJson: String,
  val expectedApproved: Boolean,
  val expectedFraudScore: Double,
)

class TestData(val entries: List<TestEntry>, val fraudCount: Int) {
  companion object {
    fun load(path: Path): TestData {
      val root = json.readTree(path.toFile())
      val nodes = root["entries"]
      val entries = (0 until nodes.size()).map { i ->
        val e = nodes[i]
        TestEntry(
          request = json.treeToValue<Transaction>(e["request"]),
          requestJson = e["request"].toString(),
          expectedApproved = e["expected_approved"].asBoolean(),
          expectedFraudScore = e["expected_fraud_score"].asDouble(),
        )
      }
      return TestData(entries, root["stats"]["fraud_count"].asInt())
    }
  }
}
