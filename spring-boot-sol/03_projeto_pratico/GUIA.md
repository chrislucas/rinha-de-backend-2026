# GUIA — Detecção de fraude por busca vetorial (Rinha de Backend 2026), passo a passo

> Você vai escrever o código. O guia dá o caminho, o porquê e os trechos de referência.
> **💥 Quebre de propósito**: faça sempre; ver o bug acontecer é o que fixa o conceito.
> **✍️ Exercício**: tente antes de abrir a solução em `<details>`.
> Marque os checkboxes à medida que avança (edite `[ ]` → `[x]`).

**Convenções**
- O projeto tem três módulos Gradle: `core/` (a biblioteca e a CLI `lab`), `api/` (o servidor Spring Boot) e `loadtest/` (o gerador de carga). Caminhos de código são relativos a `<módulo>/src/main/kotlin/dev/handson/fraudlab/` (main) e `<módulo>/src/test/kotlin/dev/handson/fraudlab/` (test). Arquivos de infraestrutura (`infra/`, `api/Dockerfile`, `Makefile`) são relativos à raiz do projeto.
- `📚` aponta para [`../01_teoria.md`](../01_teoria.md); `🎤` para [`../02_perguntas_e_respostas.md`](../02_perguntas_e_respostas.md); arquitetura em [`ARQUITETURA.md`](ARQUITETURA.md).
- 🔬 = medido neste repositório num MacBook Pro M5 (10 núcleos, 32 GB), macOS, JDK 25 (Temurin 25.0.2) e Docker Desktop. Seus números serão outros; a **forma** do resultado (quem ganha, por quanto, onde quebra) é o que importa.
- Os dados da Rinha (`resources/references.json.gz`, `test/test-data.json`…) são lidos do repositório do desafio. O projeto os acha sozinho subindo as pastas a partir de onde roda; fora do repositório, exporte `RINHA_DIR=/caminho/da/rinha`.
- Instrumentos prontos: `Counters` (contadores por nome), `Tracer` (eventos indentados), `Rng` (SplitMix64, mesma semente → mesma execução), `measure` (benchmark com aquecimento), `forAll` (teste de propriedade com semente). Todo experimento imprime os contadores no fim.

## Progresso

- [ ] Passo 0 — Preparação
- [ ] Passo 1 — O vetor de 14 dimensões
- [ ] Passo 2 — 3 milhões de referências como objetos
- [ ] Passo 3 — O KNN ingênuo, que vira o oráculo
- [ ] Passo 4 — A API: `/ready`, `/fraud-score` e o fallback
- [ ] Passo 5 — Gerador de carga I: o modelo fechado
- [ ] Passo 6 — Gerador de carga II: o modelo aberto e o k6 oficial
- [ ] Passo 7 — O ambiente da Rinha: nginx + 2 APIs com limites
- [ ] Passo 8 — Força bruta de verdade: arrays planos e top-5
- [ ] Passo 9 — int16 sem perda e pré-processamento
- [ ] Passo 10 — Poda por partição
- [ ] Passo 11 — KD-tree exata
- [ ] Passo 12 — IVF: a busca aproximada
- [ ] Passo 13 — Ajuste fino dentro de 1 CPU e 350 MB
- [ ] Passo 14 — Bônus staff

## Sumário

| # | Passo | Conceito principal | Teoria | Perguntas |
|---|---|---|---|---|
| 0 | [Preparação](#passo-0) | módulos, instrumentos, dados da Rinha | §1 | — |
| 1 | [O vetor de 14 dimensões](#passo-1) | normalização, sentinela, data e hora | §2.1 | Q2 |
| 2 | [Referências como objetos](#passo-2) | custo de memória de objetos na JVM | §3.1 | Q4 |
| 3 | [KNN ingênuo = oráculo](#passo-3) | distância, desempate, acurácia × gabarito | §2.2 | Q1, Q3 |
| 4 | [A API](#passo-4) | readiness, carga assíncrona, fail open | §2.3 | Q5, Q6 |
| 5 | [Carga I: modelo fechado](#passo-5) | lei de Little, timeout não cancela trabalho | §2.4 | Q7, Q9 |
| 6 | [Carga II: modelo aberto + k6](#passo-6) | omissão coordenada, chegadas planejadas | §2.4 | Q8 |
| 7 | [nginx + 2 APIs com limites](#passo-7) | o ambiente real, OOMKilled | §3.6 | Q10 |
| 8 | [Arrays planos e top-5](#passo-8) | layout de memória, oráculo por propriedade | §3.1 | Q3, Q4 |
| 9 | [int16 sem perda](#passo-9) | quantização exata, ergonomia da JVM em contêiner | §3.2, §3.6 | Q10, Q11, Q12 |
| 10 | [Poda por partição](#passo-10) | limite inferior, desempate fora de ordem | §3.3 | Q13 |
| 11 | [KD-tree exata](#passo-11) | poda geométrica, `>` × `>=`, teste adversarial | §3.4 | Q14, Q15 |
| 12 | [IVF aproximado](#passo-12) | recall × métrica de negócio | §3.5 | Q16 |
| 13 | [Ajuste fino](#passo-13) | mmap, AOT cache, code cache, perfil, piso | §3.6, §3.7 | Q17–Q22 |
| 14 | [Bônus staff](#passo-14) | escala, nativo, produção | §7 | Q23–Q26 |

---

## Passo 0 — Preparação
<a id="passo-0"></a>

🎯 **Objetivo:** compilar, rodar os testes de fumaça e saber onde cada coisa vai morar.

🛠️ **Faça**
1. Confira o JDK: o Gradle baixa o JDK 25 sozinho (toolchain + foojay), mas o wrapper precisa de um JDK 17+ no `PATH` para começar (`java -version`).
2. Na pasta `03_projeto_pratico/`: `make test` (ou `./gradlew test`). A primeira vez baixa o Gradle 9.9.3, o Kotlin 2.5.0 e o Spring Boot 4.2.0; depois é rápido.
3. `make list`: a CLI `lab` lista os experimentos; cada um que ainda não existe diz em que passo nasce. `make run EXP=instrumentos ARGS="--trace"` mostra os instrumentos funcionando.
4. Leia [`ARQUITETURA.md`](ARQUITETURA.md) e a teoria §1 e §2.3 (a pontuação manda em todas as decisões deste lab).

```
03_projeto_pratico/
├── core/                         biblioteca + CLI `lab`
│   └── src/main/kotlin/dev/handson/fraudlab/
│       ├── lab/                  ✅ CLI, registro de experimentos, opções
│       ├── instrument/           ✅ Counters, Tracer, Rng, measure, forAll, memória
│       ├── rinha/                ✅ onde estão os arquivos, JSON, test-data, fórmulas da pontuação
│       ├── fraud/                ✅ Transaction (o payload) · passo 1 vetorização · passo 3 detector
│       ├── dataset/              passo 2 (objetos) · 8 (plano) · 9 (int16)
│       ├── knn/                  passo 3 (ingênuo) · 8 (plano) · 9 · 10 · 11 · 12 · 13 (mmap)
│       └── experiments/          ✅ registro · um experimento por passo
├── api/                          ✅ Spring Boot: /ready pronto, /fraud-score responde 501 "passo 4"
├── loadtest/                     passo 5 (fechado) · 6 (aberto)
└── infra/                        passo 6 (k6) · 7 (compose, nginx) · 13 (AOT)
```

- **Pronto (instrumentos):** CLI, contadores, trace, gerador, benchmark, `forAll`, as fórmulas da pontuação oficial (`rinha/Scoring.kt`, testadas com a tabela da documentação), o leitor do `test-data.json` e o payload (`fraud/Transaction.kt`).
- **Você escreve (o assunto):** vetorização, buscas KNN (da ingênua à KD-tree fora do heap), API, gerador de carga, infraestrutura e o ajuste.

☑️ **Checklist do passo 0**
- [ ] `make test` verde (12 testes de fumaça).
- [ ] `make list` mostra os experimentos com o passo de cada um.
- [ ] Li a ARQUITETURA, a teoria §1 e a §2.3.

---

## Passo 1 — O vetor de 14 dimensões
<a id="passo-1"></a>

🎯 **Objetivo:** transformar o payload da transação nos 14 números que a busca compara, exatamente como o gerador oficial faz.

📚 **Conceito:** cada dimensão é normalizada para [0, 1] com `clamp` (valores fora da faixa são cortados), as dimensões 5 e 6 valem **-1** quando não há transação anterior (sentinela, não "zero"), e o MCC vira um risco por tabela. Três detalhes não estão escritos em `docs/br/REGRAS_DE_DETECCAO.md`, só no código do gerador (`data-generator/main.c`): o vetor é **arredondado para 4 casas**, o dia da semana começa em **segunda = 0** e os minutos desde a última transação saem dos segundos ÷ 60. · Teoria [§2.1](../01_teoria.md#s2-1).

🛠️ **Implementação**

A normalização e a tabela de risco do MCC vêm de `resources/normalization.json` e `resources/mcc_risk.json`:

`fraud/Normalization.kt`:

```kotlin
package dev.handson.fraudlab.fraud

import com.fasterxml.jackson.annotation.JsonProperty
import dev.handson.fraudlab.rinha.json
import java.nio.file.Path
import tools.jackson.module.kotlin.readValue

/** As constantes de `resources/normalization.json` (docs/br/DATASET.md). */
data class Normalization(
  @param:JsonProperty("max_amount") val maxAmount: Double,
  @param:JsonProperty("max_installments") val maxInstallments: Double,
  @param:JsonProperty("amount_vs_avg_ratio") val amountVsAvgRatio: Double,
  @param:JsonProperty("max_minutes") val maxMinutes: Double,
  @param:JsonProperty("max_km") val maxKm: Double,
  @param:JsonProperty("max_tx_count_24h") val maxTxCount24h: Double,
  @param:JsonProperty("max_merchant_avg_amount") val maxMerchantAvgAmount: Double,
) {
  companion object {
    fun load(path: Path): Normalization = json.readValue(path.toFile())
  }
}

/** `resources/mcc_risk.json`: risco por MCC; MCC fora da tabela vale [default] (0.5). */
class MccRisk(private val risk: Map<String, Double>, private val default: Double = 0.5) {
  operator fun get(mcc: String): Double = risk[mcc] ?: default

  companion object {
    fun load(path: Path): MccRisk = MccRisk(json.readValue<Map<String, Double>>(path.toFile()))
  }
}
```

`fraud/Vectorizer.kt`:

```kotlin
package dev.handson.fraudlab.fraud

import java.time.Instant
import java.time.ZoneOffset

/** Número de dimensões do vetor (docs/br/REGRAS_DE_DETECCAO.md). */
const val DIMS = 14

/** Valor das dimensões 5 e 6 quando `last_transaction` é null. */
const val NO_LAST_TX = -1.0

/**
 * Transforma o payload no vetor de 14 dimensões. Puro: as constantes entram pelo construtor.
 *
 * Detalhes que a documentação não diz e o rotulador oficial (`data-generator/main.c`) faz:
 * - cada dimensão é arredondada para 4 casas ([round4]), como os vetores de referência;
 * - `day_of_week` usa segunda = 0 … domingo = 6 (o `DayOfWeek` do Java vai de 1 a 7);
 * - os minutos desde a última transação contam os segundos (diferença em segundos / 60).
 *
 * Tempo: O(|known_merchants|). Memória: um DoubleArray(14) por chamada.
 */
class Vectorizer(private val norm: Normalization, private val mcc: MccRisk) {

  fun vectorize(t: Transaction): DoubleArray {
    val v = DoubleArray(DIMS)
    val requestedAt = Instant.parse(t.transaction.requestedAt)
    val utc = requestedAt.atOffset(ZoneOffset.UTC)

    v[0] = clamp(t.transaction.amount / norm.maxAmount)
    v[1] = clamp(t.transaction.installments / norm.maxInstallments)
    v[2] = clamp((t.transaction.amount / t.customer.avgAmount) / norm.amountVsAvgRatio)
    v[3] = utc.hour / 23.0
    v[4] = (utc.dayOfWeek.value - 1) / 6.0 // segunda = 0 … domingo = 6

    val last = t.lastTransaction
    if (last == null) {
      v[5] = NO_LAST_TX
      v[6] = NO_LAST_TX
    } else {
      val minutes = (requestedAt.epochSecond - Instant.parse(last.timestamp).epochSecond) / 60.0
      v[5] = clamp(minutes / norm.maxMinutes)
      v[6] = clamp(last.kmFromCurrent / norm.maxKm)
    }

    v[7] = clamp(t.terminal.kmFromHome / norm.maxKm)
    v[8] = clamp(t.customer.txCount24h / norm.maxTxCount24h)
    v[9] = if (t.terminal.isOnline) 1.0 else 0.0
    v[10] = if (t.terminal.cardPresent) 1.0 else 0.0
    v[11] = if (t.merchant.id in t.customer.knownMerchants) 0.0 else 1.0 // 1 = desconhecido
    v[12] = mcc[t.merchant.mcc]
    v[13] = clamp(t.merchant.avgAmount / norm.maxMerchantAvgAmount)

    for (i in 0 until DIMS) v[i] = round4(v[i])
    return v
  }
}

/** O `limitar` da documentação: mantém em [0, 1]. */
fun clamp(x: Double): Double = if (x < 0.0) 0.0 else if (x > 1.0) 1.0 else x

/** Arredonda para 4 casas, metade para longe do zero nos positivos (o `round` do C). */
fun round4(x: Double): Double = Math.round(x * 10_000.0) / 10_000.0
```

O experimento imprime os vetores dos primeiros payloads de exemplo:

`experiments/VectorizeExperiment.kt`:

```kotlin
package dev.handson.fraudlab.experiments

import dev.handson.fraudlab.fraud.MccRisk
import dev.handson.fraudlab.fraud.Normalization
import dev.handson.fraudlab.fraud.Transaction
import dev.handson.fraudlab.fraud.Vectorizer
import dev.handson.fraudlab.lab.Env
import dev.handson.fraudlab.rinha.RinhaFiles
import dev.handson.fraudlab.rinha.json
import java.util.Locale
import tools.jackson.module.kotlin.readValue

private val DIM_NAMES = listOf(
  "amount", "installments", "amount_vs_avg", "hour_of_day", "day_of_week", "minutes_since_last_tx",
  "km_from_last_tx", "km_from_home", "tx_count_24h", "is_online", "card_present", "unknown_merchant", "mcc_risk",
  "merchant_avg_amount",
)

/** `lab vetorizar [N]`: vetoriza os N primeiros payloads de resources/example-payloads.json (padrão 3). */
internal fun vectorize(env: Env) {
  val n = env.args.firstOrNull()?.toInt() ?: 3
  val files = RinhaFiles.locate()
  val vectorizer = Vectorizer(Normalization.load(files.normalization), MccRisk.load(files.mccRisk))
  val payloads = json.readValue<List<Transaction>>(files.examplePayloads.toFile())
  env.out.println("${payloads.size} payloads em ${files.examplePayloads.fileName}; mostrando $n\n")
  for (t in payloads.take(n)) {
    val v = vectorizer.vectorize(t)
    env.counters.inc("vectors")
    env.out.println("${t.id}  (last_transaction ${if (t.lastTransaction == null) "null" else "presente"})")
    for (i in v.indices) {
      env.out.println(String.format(Locale.ROOT, "  %2d %-22s %8.4f", i, DIM_NAMES[i], v[i]))
      env.tracer.event(1) { "${t.id}[$i] = ${v[i]}" }
    }
    env.out.println()
  }
}
```

No registro (`experiments/Experiments.kt`), troque o placeholder pela função: `Experiment("vetorizar", 1, "…", ::vectorize)`.

Os testes usam os dois exemplos da documentação (vetores esperados em `REGRAS_DE_DETECCAO.md`), a última transação e os cortes:

`fraud/VectorizerTest.kt` (teste):

```kotlin
package dev.handson.fraudlab.fraud

import dev.handson.fraudlab.rinha.RinhaFiles
import dev.handson.fraudlab.rinha.json
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import tools.jackson.module.kotlin.readValue

class VectorizerTest {
  private val files = RinhaFiles.locate()
  private val vectorizer = Vectorizer(Normalization.load(files.normalization), MccRisk.load(files.mccRisk))

  private fun tx(jsonText: String): Transaction = json.readValue(jsonText)

  // Os dois exemplos de docs/br/REGRAS_DE_DETECCAO.md, com o vetor que a documentação mostra.
  @Test
  fun legitExampleFromTheDocs() {
    val t = tx(
      """{"id":"tx-1329056812",
        "transaction":{"amount":41.12,"installments":2,"requested_at":"2026-03-11T18:45:53Z"},
        "customer":{"avg_amount":82.24,"tx_count_24h":3,"known_merchants":["MERC-003","MERC-016"]},
        "merchant":{"id":"MERC-016","mcc":"5411","avg_amount":60.25},
        "terminal":{"is_online":false,"card_present":true,"km_from_home":29.23},
        "last_transaction":null}""",
    )
    assertContentEquals(
      doubleArrayOf(0.0041, 0.1667, 0.05, 0.7826, 0.3333, -1.0, -1.0, 0.0292, 0.15, 0.0, 1.0, 0.0, 0.15, 0.006),
      vectorizer.vectorize(t),
    )
  }

  @Test
  fun fraudExampleFromTheDocs() {
    val t = tx(
      """{"id":"tx-3330991687",
        "transaction":{"amount":9505.97,"installments":10,"requested_at":"2026-03-14T05:15:12Z"},
        "customer":{"avg_amount":81.28,"tx_count_24h":20,"known_merchants":["MERC-008","MERC-007","MERC-005"]},
        "merchant":{"id":"MERC-068","mcc":"7802","avg_amount":54.86},
        "terminal":{"is_online":false,"card_present":true,"km_from_home":952.27},
        "last_transaction":null}""",
    )
    assertContentEquals(
      doubleArrayOf(0.9506, 0.8333, 1.0, 0.2174, 0.8333, -1.0, -1.0, 0.9523, 1.0, 0.0, 1.0, 1.0, 0.75, 0.0055),
      vectorizer.vectorize(t),
    )
  }

  // Com transação anterior: 20:23:35 − 14:58:35 = 325 min → 325/1440 = 0.2257.
  @Test
  fun lastTransactionCountsMinutesAndKm() {
    val t = tx(
      """{"id":"tx-3576980410",
        "transaction":{"amount":384.88,"installments":3,"requested_at":"2026-03-11T20:23:35Z"},
        "customer":{"avg_amount":769.76,"tx_count_24h":3,"known_merchants":["MERC-009","MERC-001"]},
        "merchant":{"id":"MERC-001","mcc":"5912","avg_amount":298.95},
        "terminal":{"is_online":false,"card_present":true,"km_from_home":13.7090520965},
        "last_transaction":{"timestamp":"2026-03-11T14:58:35Z","km_from_current":18.8626479774}}""",
    )
    val v = vectorizer.vectorize(t)
    assertEquals(0.2257, v[5])
    assertEquals(0.0189, v[6])
    assertEquals(0.0, v[11]) // MERC-001 é conhecido
    assertEquals(0.2, v[12]) // MCC 5912
  }

  @Test
  fun unknownMccDefaultsToHalfAndValuesAreClamped() {
    val t = tx(
      """{"id":"x",
        "transaction":{"amount":25000.0,"installments":24,"requested_at":"2026-03-15T23:59:59Z"},
        "customer":{"avg_amount":10.0,"tx_count_24h":45,"known_merchants":[]},
        "merchant":{"id":"M","mcc":"0000","avg_amount":99999.0},
        "terminal":{"is_online":true,"card_present":false,"km_from_home":5000.0},
        "last_transaction":{"timestamp":"2026-03-13T23:59:59Z","km_from_current":2000.0}}""",
    )
    assertContentEquals(
      // domingo 15/03/2026 às 23h → dia 6/6 = 1.0, hora 23/23 = 1.0; 2 dias atrás → minutos limitados a 1.0
      doubleArrayOf(1.0, 1.0, 1.0, 1.0, 1.0, 1.0, 1.0, 1.0, 1.0, 1.0, 0.0, 1.0, 0.5, 1.0),
      vectorizer.vectorize(t),
    )
  }
}
```

✅ **Como verificar**
- `./gradlew :core:test --tests '*VectorizerTest*'` → 4 verdes (16 no total).
- `make bench EXP=vetorizar ARGS="-- 3"`: três vetores de 14 números com 4 casas; o primeiro payload não tem `last_transaction`, então as posições 5 e 6 valem `-1.0`.

💥 **Quebre de propósito**
1. Em `Vectorizer.kt`, troque `(dayOfWeek.value - 1) / 6.0` por `dayOfWeek.value / 6.0` (domingo = 0, como em muitas linguagens).
2. Rode `./gradlew :core:test --tests '*VectorizerTest*'`.
3. Resultado real 🔬: 3 dos 4 testes falham, com `Array elements differ at index 4. Expected 0.3333, actual 0.5`. Depois do passo 3, a mesma mudança derruba a acurácia: amostra de 200 → `TP=73 TN=124 FP=2 FN=1 E=5 score_det=1368.61` (com o certo: 3000).
4. Por que: o rótulo de cada referência foi calculado com segunda = 0; um deslocamento de 1/6 numa dimensão muda os vizinhos de transações perto da fronteira. Desfaça.

🎤 **Pergunta de entrevista:** "Que cuidados você tem ao transformar um payload em vetor de busca?" → [Q2](../02_perguntas_e_respostas.md#q2).

☑️ **Checklist do passo 1**
- [ ] Criei `Normalization.kt`, `Vectorizer.kt`, `VectorizeExperiment.kt` e o teste.
- [ ] `VectorizerTest` verde (16 no total).
- [ ] Fiz o 💥 do dia da semana e vi a mensagem de falha.
- [ ] Sei dizer os três detalhes que só o código do gerador mostra.

---

## Passo 2 — 3 milhões de referências como objetos
<a id="passo-2"></a>

🎯 **Objetivo:** carregar o `references.json.gz` do jeito mais natural (uma lista de objetos) e medir quanto isso custa.

📚 **Conceito:** na JVM, um objeto tem cabeçalho (12 bytes com *compressed oops*), alinhamento de 8 bytes e uma referência para cada campo que é objeto. Um `DoubleArray(14)` sozinho ocupa 16 + 112 bytes; somando o objeto `Reference`, a `String` do rótulo e a referência na lista, cada vetor custa mais de 200 bytes para guardar 14 números. · Teoria [§3.1](../01_teoria.md#s3-1).

🛠️ **Implementação**

`dataset/Reference.kt`:

```kotlin
package dev.handson.fraudlab.dataset

import com.fasterxml.jackson.annotation.JsonProperty
import dev.handson.fraudlab.rinha.json
import java.io.BufferedInputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.GZIPInputStream
import tools.jackson.module.kotlin.readValue

/** Um vetor rotulado de `references.json.gz`: `{"vector": [14 números], "label": "fraud" | "legit"}`. */
class Reference(
  @param:JsonProperty("vector") val vector: DoubleArray,
  @param:JsonProperty("label") val label: String,
) {
  val isFraud: Boolean get() = label == "fraud"
}

/**
 * Versão ingênua (passo 2): o arquivo inteiro vira uma `List<Reference>` com o databind do Jackson.
 * Simples e correta, mas cada vetor vira 3 objetos (Reference, DoubleArray, String): meça com `lab memoria`.
 */
object JsonReferences {
  fun load(path: Path): List<Reference> =
    GZIPInputStream(BufferedInputStream(Files.newInputStream(path), 1 shl 16), 1 shl 16).use { json.readValue(it) }
}
```

`experiments/MemoryExperiment.kt`:

```kotlin
package dev.handson.fraudlab.experiments

import dev.handson.fraudlab.dataset.JsonReferences
import dev.handson.fraudlab.instrument.formatBytes
import dev.handson.fraudlab.instrument.formatNanos
import dev.handson.fraudlab.instrument.usedHeapBytes
import dev.handson.fraudlab.lab.Env
import dev.handson.fraudlab.rinha.RinhaFiles

/** `lab memoria`: quanto heap e quanto tempo custam as 3M referências como objetos. */
internal fun memory(env: Env) {
  val files = RinhaFiles.locate()
  val before = usedHeapBytes()
  val start = System.nanoTime()
  val refs = JsonReferences.load(files.references)
  val elapsed = System.nanoTime() - start
  val used = usedHeapBytes() - before
  env.counters.add("references", refs.size.toLong())
  env.counters.add("frauds", refs.count { it.isFraud }.toLong())
  env.out.println("carregou ${refs.size} referências em ${formatNanos(elapsed)}")
  env.out.println("heap ocupado: ${formatBytes(used)} (${used / refs.size} bytes por vetor)")
  env.out.println("dados úteis:  ${formatBytes(refs.size * 14L * 8)} (14 doubles = 112 bytes por vetor)")
  env.out.println("heap máximo:  ${formatBytes(Runtime.getRuntime().maxMemory())}")
}
```

Registre `::memory` no lugar do `{ pending(2) }` de `"memoria"`. O teste lê o `example-references.json` (pequeno) da Rinha:

`dataset/ReferenceTest.kt` (teste):

```kotlin
package dev.handson.fraudlab.dataset

import dev.handson.fraudlab.rinha.RinhaFiles
import dev.handson.fraudlab.rinha.json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import tools.jackson.module.kotlin.readValue

class ReferenceTest {
  // resources/example-references.json: o mesmo formato, sem gzip e pequeno.
  @Test
  fun parsesTheExampleReferences() {
    val refs = json.readValue<List<Reference>>(RinhaFiles.locate().exampleReferences.toFile())
    assertTrue(refs.isNotEmpty())
    assertTrue(refs.all { it.vector.size == 14 && (it.label == "fraud" || it.label == "legit") })
    assertEquals(refs.count { it.label == "fraud" }, refs.count { it.isFraud })
  }
}
```

✅ **Como verificar**
- `./gradlew :core:test` → 17 verdes.
- `make bench EXP=memoria` 🔬: 3.000.000 referências em ~2,3 s, **heap ocupado 608,7 MB** (212 bytes por vetor; os dados úteis em `double` são 320 MB e em `float` seriam 168 MB).

💥 **Quebre de propósito**
1. Rode com o heap que uma API teria na Rinha: `JAVA_OPTS=-Xmx350m core/build/install/lab/bin/lab memoria` (depois de `make install`).
2. Resultado real 🔬: `java.lang.OutOfMemoryError: Java heap space`.
3. Por que: o limite da Rinha é **350 MB para tudo** (load balancer + 2 APIs, heap e não-heap). Esta representação não cabe nem sozinha, com uma API só. O resto do lab é, em boa parte, sobre fazer esses dados caberem.

🎤 **Pergunta de entrevista:** "Quanto ocupa um `List<Reference>` de 3 milhões de vetores na JVM? Como você reduziria?" → [Q4](../02_perguntas_e_respostas.md#q4).

☑️ **Checklist do passo 2**
- [ ] Criei `Reference.kt`, `MemoryExperiment.kt` e o teste.
- [ ] Medi o heap e sei explicar os ~212 bytes por vetor.
- [ ] Vi o `OutOfMemoryError` com `-Xmx350m`.

---

## Passo 3 — O KNN ingênuo, que vira o oráculo
<a id="passo-3"></a>

🎯 **Objetivo:** a busca mais simples possível (calcula todas as distâncias e ordena), o detector e o experimento que compara o resultado com o gabarito oficial. Essa versão lenta e óbvia será o **oráculo** de todas as outras.

📚 **Conceito:** distância euclidiana **ao quadrado** (a raiz não muda a ordem); `fraud_score` = fraudes entre os 5 vizinhos ÷ 5; aprovada se `fraud_score < 0.6`. Em empate de distância, vence o **menor índice**: o gerador varre as referências em ordem e só troca com `<` estrito. Sem essa regra, duas implementações certas podem discordar. · Teoria [§2.2](../01_teoria.md#s2-2).

🛠️ **Implementação**

O contrato que todas as variantes vão seguir:

`knn/Knn.kt`:

```kotlin
package dev.handson.fraudlab.knn

import dev.handson.fraudlab.instrument.Counters

/** Quantos vizinhos a decisão usa (docs/br/REGRAS_DE_DETECCAO.md). */
const val K = 5

/** Nome do contador de distâncias calculadas (o custo dominante de toda busca). */
const val DISTANCES = "distances"

/**
 * Busca dos k vizinhos mais próximos. Todas as variantes do lab têm este contrato, para o oráculo
 * ([NaiveKnn]) e as versões rápidas serem comparáveis índice a índice.
 */
interface Knn {
  /** Número de vetores de referência. */
  val size: Int

  /**
   * Os índices (posição em `references.json.gz`) dos [K] vizinhos mais próximos de [query], do mais perto ao mais
   * longe. Distância euclidiana ao quadrado; em empate, o menor índice vem primeiro (como o rotulador oficial, que
   * varre em ordem e só troca com `<` estrito).
   */
  fun nearest(query: DoubleArray, counters: Counters = Counters.OFF): IntArray

  fun isFraud(index: Int): Boolean
}

/** Distância euclidiana **ao quadrado**: a raiz não muda a ordem, então não é calculada. */
fun squaredDistance(a: DoubleArray, b: DoubleArray): Double {
  var sum = 0.0
  for (i in a.indices) {
    val d = a[i] - b[i]
    sum += d * d
  }
  return sum
}
```

`knn/NaiveKnn.kt`:

```kotlin
package dev.handson.fraudlab.knn

import dev.handson.fraudlab.dataset.Reference
import dev.handson.fraudlab.instrument.Counters

/**
 * Força bruta ingênua: calcula a distância para todos, ordena tudo e pega os [K] primeiros.
 * É o **oráculo** do lab: lenta, óbvia e certa. Toda variante esperta é comparada com ela.
 *
 * Tempo: O(N log N) por consulta (a ordenação domina). Memória: O(N) por consulta (um par por referência).
 */
class NaiveKnn(private val refs: List<Reference>) : Knn {
  override val size: Int get() = refs.size

  override fun nearest(query: DoubleArray, counters: Counters): IntArray {
    counters.add(DISTANCES, refs.size.toLong())
    return refs.indices
      .map { i -> i to squaredDistance(query, refs[i].vector) }
      .sortedWith(compareBy({ it.second }, { it.first })) // distância; em empate, o menor índice
      .take(K)
      .map { it.first }
      .toIntArray()
  }

  override fun isFraud(index: Int): Boolean = refs[index].isFraud
}
```

As variantes têm um nome (usado na CLI e em `FRAUDLAB_VARIANT`) e o passo em que nascem; `Engines` é o único lugar que sabe montar cada uma:

`knn/KnnVariant.kt`:

```kotlin
package dev.handson.fraudlab.knn

/** As buscas do lab, na ordem em que nascem no GUIA ([step]). [id] é o nome na CLI e em `FRAUDLAB_VARIANT`. */
enum class KnnVariant(val id: String, val step: Int) {
  NAIVE("naive", 3),
  FLAT("flat", 8),
  INT16("int16", 9),
  PARTITION("partition", 10),
  KDTREE("kdtree", 11),
  IVF("ivf", 12),
  ;

  companion object {
    fun of(id: String): KnnVariant =
      entries.firstOrNull { it.id == id }
        ?: throw IllegalArgumentException("variante desconhecida: \"$id\" (use ${entries.joinToString { it.id }})")
  }
}
```

`knn/Engines.kt`:

```kotlin
package dev.handson.fraudlab.knn

import dev.handson.fraudlab.dataset.JsonReferences
import dev.handson.fraudlab.fraud.FraudDetector
import dev.handson.fraudlab.fraud.MccRisk
import dev.handson.fraudlab.fraud.Normalization
import dev.handson.fraudlab.fraud.Vectorizer
import dev.handson.fraudlab.lab.pending
import dev.handson.fraudlab.rinha.RinhaFiles

/** Monta a busca de cada variante a partir dos arquivos. É o único lugar que conhece todas. */
object Engines {
  fun load(variant: KnnVariant, files: RinhaFiles): Knn = when (variant) {
    KnnVariant.NAIVE -> NaiveKnn(JsonReferences.load(files.references))
    else -> pending(variant.step)
  }

  fun vectorizer(files: RinhaFiles): Vectorizer =
    Vectorizer(Normalization.load(files.normalization), MccRisk.load(files.mccRisk))

  fun detector(variant: KnnVariant, files: RinhaFiles): FraudDetector =
    FraudDetector(vectorizer(files), load(variant, files))
}
```

`fraud/FraudDetector.kt`:

```kotlin
package dev.handson.fraudlab.fraud

import dev.handson.fraudlab.instrument.Counters
import dev.handson.fraudlab.knn.K
import dev.handson.fraudlab.knn.Knn

/** Limiar fixo: aprova quando fraud_score < 0.6 (menos de 3 fraudes entre os 5 vizinhos). */
const val APPROVAL_THRESHOLD = 0.6

/** O módulo de detecção inteiro: payload → vetor → 5 vizinhos → fração de fraudes → decisão. */
class FraudDetector(val vectorizer: Vectorizer, val knn: Knn) {
  fun score(t: Transaction, counters: Counters = Counters.OFF): FraudResponse {
    val neighbors = knn.nearest(vectorizer.vectorize(t), counters)
    val score = neighbors.count { knn.isFraud(it) } / K.toDouble()
    return FraudResponse(approved = score < APPROVAL_THRESHOLD, fraudScore = score)
  }
}
```

`experiments/AccuracyExperiment.kt`:

```kotlin
package dev.handson.fraudlab.experiments

import dev.handson.fraudlab.instrument.Counters
import dev.handson.fraudlab.instrument.formatNanos
import dev.handson.fraudlab.knn.DISTANCES
import dev.handson.fraudlab.knn.Engines
import dev.handson.fraudlab.knn.KnnVariant
import dev.handson.fraudlab.lab.Env
import dev.handson.fraudlab.lab.intOption
import dev.handson.fraudlab.lab.option
import dev.handson.fraudlab.rinha.RinhaFiles
import dev.handson.fraudlab.rinha.Scoring
import dev.handson.fraudlab.rinha.TestData
import java.util.concurrent.atomic.AtomicLong
import java.util.stream.IntStream

/**
 * `lab acuracia [--variante V] [--amostra N]`: roda a detecção sobre as entradas de test/test-data.json e compara
 * com o gabarito (o que o teste oficial faz, sem HTTP). Amostra: N entradas sorteadas com a semente da CLI.
 * As consultas rodam em paralelo (todos os núcleos): aqui medimos acerto, não latência.
 */
internal fun accuracy(env: Env) {
  val files = RinhaFiles.locate()
  val variant = KnnVariant.of(env.option("variante") ?: "naive")
  val data = TestData.load(files.testData)
  val sample = env.intOption("amostra", if (variant == KnnVariant.NAIVE) 200 else data.entries.size)
  val order = IntArray(data.entries.size) { it }.also { env.rng.shuffle(it) }
  val entries = order.take(sample.coerceAtMost(order.size)).sorted().map { data.entries[it] }

  var start = System.nanoTime()
  val detector = Engines.detector(variant, files)
  env.out.println("${variant.id}: ${detector.knn.size} referências carregadas em ${formatNanos(System.nanoTime() - start)}")

  val distances = AtomicLong()
  start = System.nanoTime()
  val answers = IntStream.range(0, entries.size).parallel().mapToObj { i ->
    val c = Counters()
    val r = detector.score(entries[i].request, c)
    distances.addAndGet(c[DISTANCES])
    r
  }.toList()
  val elapsed = System.nanoTime() - start

  var breakdown = Scoring.Breakdown()
  var scoreMismatches = 0
  for ((e, r) in entries.zip(answers)) {
    breakdown = breakdown.add(e.expectedApproved, r.approved)
    if (r.fraudScore != e.expectedFraudScore) {
      scoreMismatches++
      if (scoreMismatches <= 5) {
        env.out.println("  ≠ ${e.request.id}: fraud_score ${r.fraudScore}, gabarito ${e.expectedFraudScore}")
      }
    }
  }
  env.counters.add("queries", entries.size.toLong())
  env.counters.add(DISTANCES, distances.get())
  env.counters.add("score_mismatches", scoreMismatches.toLong())
  env.out.println("${entries.size} consultas em ${formatNanos(elapsed)} (${formatNanos(elapsed / entries.size)} por consulta, em paralelo)")
  env.out.println(breakdown)
}
```

Registre `::accuracy` em `"acuracia"`. Os testes: o exemplo 3-D de `BUSCA_VETORIAL.md`, um empate, e os dois exemplos da documentação contra o dataset real (que carrega os 3M uma vez para todos os testes):

`knn/NaiveKnnTest.kt` (teste):

```kotlin
package dev.handson.fraudlab.knn

import dev.handson.fraudlab.dataset.Reference
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class NaiveKnnTest {
  // O exemplo de docs/br/BUSCA_VETORIAL.md (3 dimensões, 6 referências), feito à mão na teoria §3.
  private val docRefs = listOf(
    Reference(doubleArrayOf(0.0100, 0.0833, 0.05), "legit"),
    Reference(doubleArrayOf(0.5796, 0.9167, 1.00), "fraud"),
    Reference(doubleArrayOf(0.0035, 0.1667, 0.05), "legit"),
    Reference(doubleArrayOf(0.9708, 1.0000, 1.00), "fraud"),
    Reference(doubleArrayOf(0.4082, 1.0000, 1.00), "fraud"),
    Reference(doubleArrayOf(0.0092, 0.0833, 0.05), "legit"),
  )

  @Test
  fun handExampleFromTheDocs() {
    val query = doubleArrayOf(1.0, 0.96, 0.96)
    val knn = NaiveKnn(docRefs)
    val nearest = knn.nearest(query)
    assertContentEquals(intArrayOf(3, 1, 4, 2, 0), nearest) // refs 4, 2, 5, 3, 1 da tabela (base 1)
    val distances = nearest.map { sqrt(squaredDistance(query, docRefs[it].vector)) }
    // A tabela da documentação diz 0.595 para a ref 5; a conta dá √0.35343 = 0.59450 → 0.594.
    assertEquals(listOf(0.064, 0.425, 0.594, 1.565, 1.605), distances.map { Math.round(it * 1000) / 1000.0 })
    assertEquals(3, nearest.take(3).count { knn.isFraud(it) })
  }

  @Test
  fun tiesGoToTheSmallestIndex() {
    // 0.25 e 0.75 estão à mesma distância exata (0.0625) de 0.5: todos empatam.
    val refs = (0 until 8).map { Reference(doubleArrayOf(if (it % 2 == 0) 0.75 else 0.25), "legit") }
    assertContentEquals(intArrayOf(0, 1, 2, 3, 4), NaiveKnn(refs).nearest(doubleArrayOf(0.5)))
  }
}
```

`knn/RealData.kt` (teste):

```kotlin
package dev.handson.fraudlab.knn

import dev.handson.fraudlab.dataset.JsonReferences
import dev.handson.fraudlab.rinha.RinhaFiles

/** O dataset real, carregado uma vez por JVM de teste (os testes que usam as 3M referências compartilham). */
object RealData {
  val files: RinhaFiles = RinhaFiles.locate()
  val references by lazy { JsonReferences.load(files.references) }
  val vectorizer by lazy { Engines.vectorizer(files) }
}
```

`knn/DocExamplesTest.kt` (teste):

```kotlin
package dev.handson.fraudlab.knn

import dev.handson.fraudlab.fraud.Transaction
import dev.handson.fraudlab.rinha.json
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import tools.jackson.module.kotlin.readValue

/**
 * Os dois fluxos completos de docs/br/REGRAS_DE_DETECCAO.md, contra as 3M referências reais.
 * A decisão bate com a documentação (0 e 5 fraudes), mas as distâncias impressas lá (0.0340…, 0.2315…) não são as do
 * `references.json.gz` atual: os valores abaixo foram conferidos com um oráculo independente em Python.
 */
class DocExamplesTest {
  private val legit = """{"id":"tx-1329056812",
    "transaction":{"amount":41.12,"installments":2,"requested_at":"2026-03-11T18:45:53Z"},
    "customer":{"avg_amount":82.24,"tx_count_24h":3,"known_merchants":["MERC-003","MERC-016"]},
    "merchant":{"id":"MERC-016","mcc":"5411","avg_amount":60.25},
    "terminal":{"is_online":false,"card_present":true,"km_from_home":29.23},"last_transaction":null}"""
  private val fraud = """{"id":"tx-3330991687",
    "transaction":{"amount":9505.97,"installments":10,"requested_at":"2026-03-14T05:15:12Z"},
    "customer":{"avg_amount":81.28,"tx_count_24h":20,"known_merchants":["MERC-008","MERC-007","MERC-005"]},
    "merchant":{"id":"MERC-068","mcc":"7802","avg_amount":54.86},
    "terminal":{"is_online":false,"card_present":true,"km_from_home":952.27},"last_transaction":null}"""

  private fun check(knn: Knn, payload: String, indices: IntArray, distances: List<Double>, frauds: Int) {
    val query = RealData.vectorizer.vectorize(json.readValue<Transaction>(payload))
    val nearest = knn.nearest(query)
    assertContentEquals(indices, nearest)
    val refs = RealData.references
    assertEquals(distances, nearest.map { Math.round(sqrt(squaredDistance(query, refs[it].vector)) * 10_000) / 10_000.0 })
    assertEquals(frauds, nearest.count { knn.isFraud(it) })
  }

  @Test
  fun naiveFindsTheNeighborsOfTheDocs() {
    val knn = NaiveKnn(RealData.references)
    check(knn, legit, LEGIT_NEIGHBORS, listOf(0.0058, 0.0067, 0.0114, 0.0147, 0.0154), frauds = 0)
    check(knn, fraud, FRAUD_NEIGHBORS, listOf(0.0498, 0.0971, 0.1145, 0.1226, 0.1377), frauds = 5)
  }
}

val LEGIT_NEIGHBORS = intArrayOf(2120963, 1028864, 570415, 452589, 2728265)
val FRAUD_NEIGHBORS = intArrayOf(687501, 731246, 2430750, 1350975, 2641800)
```

✅ **Como verificar**
- `./gradlew :core:test` → 20 verdes (o `DocExamplesTest` leva alguns segundos: lê o `json.gz`).
- `make bench EXP=acuracia ARGS="--variante naive"` 🔬: amostra de 200 entradas do `test-data.json` em ~91 s (454 ms por consulta, com 10 threads), `TP=74 TN=126`, **0 divergências de `fraud_score`**, `score_det=3000`.

✍️ **Exercício:** quanto tempo a versão ingênua levaria para as 54.100 entradas do teste oficial, numa thread? E dentro dos 2 s de *timeout* do k6? Dica: são 3M distâncias de 14 dimensões e uma ordenação de 3M por consulta.

<details><summary>Solução</summary>

~4,5 s de CPU por consulta (454 ms × 10 threads): 54.100 × 4,5 s ≈ 68 horas numa thread. Cada consulta passa sozinha do *timeout* de 2 s, então toda requisição vira erro HTTP (peso 5). O custo é O(N·d + N log N) por consulta, com alocação de 3M pares; o passo 8 elimina a ordenação e as alocações e o passo 11, a maior parte das distâncias.

</details>

💥 **Quebre de propósito**
1. No `NaiveKnnTest`, o exemplo 3-D da documentação: a tabela de `BUSCA_VETORIAL.md` dá **0,595** para a 5ª referência, mas a conta dá √0,35343 = 0,59450 → **0,594**. Ponha 0,595 na lista esperada e rode: o teste falha com a lista `[0.064, 0.425, 0.594, 1.565, 1.605]`.
2. Em `DocExamplesTest`, as distâncias que a documentação lista para os dois exemplos **não batem com o dataset atual**; os vizinhos e o resultado (0 e 5 fraudes) batem. O teste usa os valores reais, conferidos com um oráculo independente em Python.
3. Por que importa: a fonte é um ponto de partida, não um gabarito. Quem copia o número da doc para o teste "descobre" um bug que não existe. Veja a tabela da teoria §8.

🎤 **Pergunta de entrevista:** "Por que distância ao quadrado? E por que o desempate por índice importa?" → [Q1](../02_perguntas_e_respostas.md#q1), [Q3](../02_perguntas_e_respostas.md#q3).

☑️ **Checklist do passo 3**
- [ ] Criei `Knn.kt`, `NaiveKnn.kt`, `KnnVariant.kt`, `Engines.kt`, `FraudDetector.kt`, `AccuracyExperiment.kt` e os 3 arquivos de teste.
- [ ] 20 testes verdes.
- [ ] Rodei a acurácia na amostra: 0 divergências.
- [ ] Sei por que esta versão é o oráculo e por que não serve como solução.

---

## Passo 4 — A API: `/ready`, `/fraud-score` e o fallback
<a id="passo-4"></a>

🎯 **Objetivo:** o servidor que o teste oficial chama, com o motor carregado em segundo plano e uma política explícita para erros.

📚 **Conceito:** o processo pode estar **vivo** (aceita conexões) sem estar **pronto** (dados na memória). O teste oficial espera `GET /ready` responder 2xx antes de começar, então a carga dos dados vai para uma thread própria e `/ready` diz 503 até ela terminar. Na pontuação, um erro HTTP pesa **5** e uma fraude aprovada pesa **3**: diante de uma falha interna, responder "aprovada" (*fail open*) custa menos que um 500. Em produção, essa decisão é do negócio. · Teoria [§2.3](../01_teoria.md#s2-3).

🛠️ **Implementação**

Apague `Pending.kt` (o 501 provisório) e crie:

`EngineHolder.kt`:

```kotlin
package dev.handson.fraudlab.api

import dev.handson.fraudlab.fraud.FraudDetector
import org.slf4j.LoggerFactory

/**
 * Guarda o detector e o carrega numa thread própria: o servidor sobe na hora e `/ready` diz 503 até os dados
 * estarem na memória. É a diferença entre *liveness* (o processo vive) e *readiness* (pode receber tráfego).
 */
class EngineHolder(private val loader: () -> FraudDetector) {
  private val log = LoggerFactory.getLogger(EngineHolder::class.java)

  @Volatile
  var detector: FraudDetector? = null
    private set

  val isReady: Boolean get() = detector != null

  /** Carrega em segundo plano. Falha ao carregar derruba o processo: melhor reiniciar do que ficar "vivo e inútil". */
  fun startLoading(): Thread = Thread.ofPlatform().name("engine-loader").start {
    val start = System.nanoTime()
    try {
      detector = loader()
      log.info("motor pronto: {} referências em {} ms", detector?.knn?.size, (System.nanoTime() - start) / 1_000_000)
    } catch (e: Throwable) {
      log.error("falha ao carregar o motor", e)
      Runtime.getRuntime().halt(1)
    }
  }

  /** Para testes: carrega na thread atual. */
  fun loadNow(): EngineHolder = apply { detector = loader() }
}
```

`EngineConfig.kt`:

```kotlin
package dev.handson.fraudlab.api

import dev.handson.fraudlab.knn.Engines
import dev.handson.fraudlab.knn.KnnVariant
import dev.handson.fraudlab.rinha.RinhaFiles
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration(proxyBeanMethods = false)
class EngineConfig {
  /** A variante vem de `fraudlab.variant` (variável `FRAUDLAB_VARIANT`): trocar a busca não exige recompilar. */
  @Bean
  fun engineHolder(@Value("\${fraudlab.variant}") variant: String): EngineHolder {
    val v = KnnVariant.of(variant)
    return EngineHolder { Engines.detector(v, RinhaFiles.locate()) }.also { it.startLoading() }
  }
}
```

`FraudController.kt`:

```kotlin
package dev.handson.fraudlab.api

import dev.handson.fraudlab.fraud.FraudResponse
import dev.handson.fraudlab.fraud.Transaction
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

@RestController
class FraudController(private val engine: EngineHolder) {
  private val log = LoggerFactory.getLogger(FraudController::class.java)

  @GetMapping("/ready")
  fun ready(): ResponseEntity<Void> =
    if (engine.isReady) ResponseEntity.ok().build() else ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build()

  /**
   * Erro interno vira "aprovada, score 0" em vez de HTTP 500: na pontuação, um erro HTTP pesa 5 e uma fraude
   * aprovada pesa 3 (docs/br/AVALIACAO.md). Desvio consciente: em produção, a decisão de *fail open* × *fail closed*
   * é do negócio, e o erro iria para métricas e alertas.
   */
  @PostMapping("/fraud-score")
  fun fraudScore(@RequestBody transaction: Transaction): ResponseEntity<FraudResponse> {
    val detector = engine.detector ?: return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build()
    return try {
      ResponseEntity.ok(detector.score(transaction))
    } catch (e: RuntimeException) {
      log.warn("falha ao pontuar {}: {}", transaction.id, e.toString())
      ResponseEntity.ok(FALLBACK)
    }
  }

  companion object {
    val FALLBACK = FraudResponse(approved = true, fraudScore = 0.0)
  }
}
```

O teste de borda usa `@WebMvcTest` com um detector pequeno (10 referências) e confere o JSON exato; o teste unitário cobre o 503 e o fallback:

`FraudControllerTest.kt`:

```kotlin
package dev.handson.fraudlab.api

import dev.handson.fraudlab.dataset.Reference
import dev.handson.fraudlab.fraud.FraudDetector
import dev.handson.fraudlab.fraud.Transaction
import dev.handson.fraudlab.instrument.Counters
import dev.handson.fraudlab.knn.Engines
import dev.handson.fraudlab.knn.Knn
import dev.handson.fraudlab.knn.NaiveKnn
import dev.handson.fraudlab.rinha.RinhaFiles
import dev.handson.fraudlab.rinha.json
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.test.json.JsonCompareMode
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import kotlin.test.Test
import kotlin.test.assertEquals
import tools.jackson.module.kotlin.readValue

// Os dois payloads de docs/br/REGRAS_DE_DETECCAO.md: o contrato da API.
const val LEGIT_PAYLOAD = """{"id":"tx-1329056812",
  "transaction":{"amount":41.12,"installments":2,"requested_at":"2026-03-11T18:45:53Z"},
  "customer":{"avg_amount":82.24,"tx_count_24h":3,"known_merchants":["MERC-003","MERC-016"]},
  "merchant":{"id":"MERC-016","mcc":"5411","avg_amount":60.25},
  "terminal":{"is_online":false,"card_present":true,"km_from_home":29.23},"last_transaction":null}"""
const val FRAUD_PAYLOAD = """{"id":"tx-3330991687",
  "transaction":{"amount":9505.97,"installments":10,"requested_at":"2026-03-14T05:15:12Z"},
  "customer":{"avg_amount":81.28,"tx_count_24h":20,"known_merchants":["MERC-008","MERC-007","MERC-005"]},
  "merchant":{"id":"MERC-068","mcc":"7802","avg_amount":54.86},
  "terminal":{"is_online":false,"card_present":true,"km_from_home":952.27},"last_transaction":null}"""

/** Um dataset de 10 vetores: 5 legítimos perto do exemplo legítimo, 5 fraudes perto do exemplo de fraude. */
fun tinyDetector(): FraudDetector {
  val legit = doubleArrayOf(0.0041, 0.1667, 0.05, 0.7826, 0.3333, -1.0, -1.0, 0.0292, 0.15, 0.0, 1.0, 0.0, 0.15, 0.006)
  val fraud = doubleArrayOf(0.9506, 0.8333, 1.0, 0.2174, 0.8333, -1.0, -1.0, 0.9523, 1.0, 0.0, 1.0, 1.0, 0.75, 0.0055)
  val refs = (1..5).flatMap { i ->
    listOf(
      Reference(legit.copyOf().also { it[0] += i / 1000.0 }, "legit"),
      Reference(fraud.copyOf().also { it[0] -= i / 1000.0 }, "fraud"),
    )
  }
  return FraudDetector(Engines.vectorizer(RinhaFiles.locate()), NaiveKnn(refs))
}

@WebMvcTest(FraudController::class)
@Import(FraudControllerTest.Config::class)
class FraudControllerTest(@param:Autowired val mvc: MockMvc) {

  @TestConfiguration
  class Config {
    @Bean
    fun engineHolder(): EngineHolder = EngineHolder(::tinyDetector).loadNow()
  }

  private fun score(body: String) = mvc.post("/fraud-score") {
    contentType = MediaType.APPLICATION_JSON
    content = body
  }

  @Test
  fun readyAfterLoading() {
    mvc.get("/ready").andExpect { status { isOk() } }
  }

  @Test
  fun legitIsApproved() {
    score(LEGIT_PAYLOAD).andExpect {
      status { isOk() }
      content { json("""{"approved":true,"fraud_score":0.0}""", JsonCompareMode.STRICT) }
    }
  }

  @Test
  fun fraudIsDenied() {
    score(FRAUD_PAYLOAD).andExpect {
      status { isOk() }
      content { json("""{"approved":false,"fraud_score":1.0}""", JsonCompareMode.STRICT) }
    }
  }

  @Test
  fun malformedBodyIsAProblemDetail() {
    score("""{"id": 1""").andExpect {
      status { isBadRequest() }
      content { contentType(MediaType.APPLICATION_PROBLEM_JSON) }
    }
  }
}

/** Sem o controller fatiado: o holder ainda carregando e um detector que explode. */
class FraudControllerUnitTest {
  @Test
  fun notReadyAnswers503() {
    val controller = FraudController(EngineHolder(::tinyDetector)) // nunca carregou
    assertEquals(503, controller.ready().statusCode.value())
  }

  @Test
  fun internalErrorFallsBackToApproved() {
    val broken = object : Knn {
      override val size = 1
      override fun nearest(query: DoubleArray, counters: Counters): IntArray = error("índice corrompido")
      override fun isFraud(index: Int) = false
    }
    val holder = EngineHolder { FraudDetector(Engines.vectorizer(RinhaFiles.locate()), broken) }.loadNow()
    val tx = json.readValue<Transaction>(LEGIT_PAYLOAD)
    val response = FraudController(holder).fraudScore(tx)
    assertEquals(FraudController.FALLBACK, response.body)
  }
}
```

✅ **Como verificar**
- `./gradlew test` → 24 verdes.
- `make api VARIANT=naive` e, em outro terminal:
  - `curl -i localhost:9999/ready` → 503 nos primeiros ~2 s, depois 200 (log: `motor pronto: 3000000 referências em 1948 ms` 🔬).
  - `curl -s -X POST localhost:9999/fraud-score -H 'content-type: application/json' -d "$(jq -c '.[0]' ../../resources/example-payloads.json)"` → `{"approved":true,"fraud_score":0.0}` em ~1 s 🔬.
  - Um JSON quebrado → 400 `application/problem+json`.
- Memória do processo (`ps -o rss= -p <pid>`): ~1,6 GB 🔬 com o naive.

💥 **Quebre de propósito**
1. No `FraudController`, troque o `catch` que devolve `FALLBACK` por um `throw` (deixe a exceção subir).
2. Rode `./gradlew :api:test`.
3. Resultado real 🔬: `6 tests completed, 1 failed`, com `java.lang.IllegalStateException: índice corrompido` subindo do `internalErrorFallsBackToApproved`.
4. Por que: com o erro subindo, o Spring responde 500. Num teste de 54 mil requisições, cada falha interna custaria 5 em vez de 0 ou 3. Desfaça.

🎤 **Pergunta de entrevista:** "Readiness × liveness: o que muda quando o startup carrega 100 MB de dados?" → [Q5](../02_perguntas_e_respostas.md#q5). "*Fail open* ou *fail closed* num antifraude?" → [Q6](../02_perguntas_e_respostas.md#q6).

☑️ **Checklist do passo 4**
- [ ] Apaguei `Pending.kt`; criei `EngineHolder.kt` e `EngineConfig.kt`; reescrevi `FraudController.kt` e o teste.
- [ ] 24 testes verdes.
- [ ] Vi `/ready` passar de 503 a 200 e uma resposta de `/fraud-score` com `curl`.

---

## Passo 5 — Gerador de carga I: o modelo fechado
<a id="passo-5"></a>

🎯 **Objetivo:** um gerador de carga próprio, que reaproveita as fórmulas da pontuação oficial, começando pelo modelo mais comum (e mais enganoso): N usuários virtuais em laço.

📚 **Conceito:** no **modelo fechado**, cada VU só manda a próxima requisição quando a anterior volta. A taxa se ajusta ao servidor: com 1 VU e 1 s por requisição, a vazão é 1 req/s e a latência parece "estável". Lei de Little: concorrência = vazão × latência. O teste oficial **não** é assim (passo 6). Outra coisa que esse modelo esconde: o *timeout* do cliente **não cancela** o trabalho no servidor. · Teoria [§2.4](../01_teoria.md#s2-4).

🛠️ **Implementação**

`HttpTarget.kt`:

```kotlin
package dev.handson.fraudlab.loadtest

import dev.handson.fraudlab.rinha.json
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors

/**
 * O alvo do teste: `POST {baseUrl}/fraud-score`. Resposta = o `approved` devolvido, ou `null` se não for HTTP 200
 * (erro, timeout, conexão recusada): é o que o test.js oficial conta como erro.
 * Timeout de 2001 ms por requisição, como o k6 oficial.
 */
class HttpTarget(baseUrl: String, private val timeout: Duration = Duration.ofMillis(2001)) {
  private val uri = URI.create("${baseUrl.trimEnd('/')}/fraud-score")
  private val client: HttpClient = HttpClient.newBuilder()
    .version(HttpClient.Version.HTTP_1_1)
    .connectTimeout(Duration.ofSeconds(2))
    .executor(Executors.newVirtualThreadPerTaskExecutor())
    .build()

  private fun request(body: String): HttpRequest = HttpRequest.newBuilder(uri)
    .timeout(timeout)
    .header("Content-Type", "application/json")
    .POST(HttpRequest.BodyPublishers.ofString(body))
    .build()

  /** Bloqueia até a resposta (modelo fechado). */
  fun send(body: String): Boolean? = try {
    parse(client.send(request(body), HttpResponse.BodyHandlers.ofString()))
  } catch (e: java.io.IOException) {
    null
  }

  /** Não bloqueia (modelo aberto): o futuro completa com o `approved` ou `null`. */
  fun sendAsync(body: String): CompletableFuture<Boolean?> =
    client.sendAsync(request(body), HttpResponse.BodyHandlers.ofString())
      .handle { r, e -> if (e != null) null else parse(r) }

  private fun parse(r: HttpResponse<String>): Boolean? =
    if (r.statusCode() != 200) null else json.readTree(r.body())["approved"]?.asBoolean()
}
```

`LoadStats.kt`:

```kotlin
package dev.handson.fraudlab.loadtest

import dev.handson.fraudlab.rinha.Scoring
import java.util.concurrent.atomic.LongAdder
import org.HdrHistogram.ConcurrentHistogram

/**
 * O que uma rodada mede, thread-safe: latências num histograma HdrHistogram (µs, 3 dígitos significativos: guarda
 * de 1 µs a 1 h com erro < 0,1% e memória fixa, sem guardar cada amostra) e a matriz de confusão.
 */
class LoadStats {
  val latency = ConcurrentHistogram(3_600_000_000L, 3)
  private val tp = LongAdder()
  private val tn = LongAdder()
  private val fp = LongAdder()
  private val fn = LongAdder()
  private val errors = LongAdder()
  val dropped = LongAdder()

  fun record(expectedApproved: Boolean, approved: Boolean?, micros: Long) {
    latency.recordValue(micros.coerceAtLeast(1))
    when {
      approved == null -> errors.increment()
      approved == expectedApproved -> if (approved) tn.increment() else tp.increment()
      approved -> fn.increment()
      else -> fp.increment()
    }
  }

  fun breakdown() = Scoring.Breakdown(tp.sum(), tn.sum(), fp.sum(), fn.sum(), errors.sum())

  /** Percentil em ms (ex.: 99.0 → p99). */
  fun percentileMs(p: Double): Double = latency.getValueAtPercentile(p) / 1000.0
}
```

`ClosedLoop.kt`:

```kotlin
package dev.handson.fraudlab.loadtest

import dev.handson.fraudlab.rinha.TestEntry
import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger

/**
 * Modelo **fechado**: [vus] usuários virtuais, cada um manda uma requisição, espera a resposta e manda a próxima.
 * A vazão é consequência da latência (lei de Little: X = N / R). Se o servidor trava, os usuários travam junto e
 * param de mandar: o teste "não vê" a fila que um tráfego real formaria (*coordinated omission*, passo 6).
 */
class ClosedLoop(private val target: HttpTarget, private val vus: Int, private val duration: Duration) {
  fun run(entries: List<TestEntry>): LoadStats {
    val stats = LoadStats()
    val next = AtomicInteger()
    val deadline = System.nanoTime() + duration.toNanos()
    val users = (1..vus).map {
      Thread.ofVirtual().name("vu-$it").start {
        while (System.nanoTime() < deadline) {
          val i = next.getAndIncrement()
          if (i >= entries.size) break
          val e = entries[i]
          val start = System.nanoTime()
          val approved = target.send(e.requestJson)
          stats.record(e.expectedApproved, approved, (System.nanoTime() - start) / 1000)
        }
      }
    }
    users.forEach { it.join() }
    return stats
  }
}
```

`Main.kt`:

```kotlin
package dev.handson.fraudlab.loadtest

import dev.handson.fraudlab.rinha.RinhaFiles
import dev.handson.fraudlab.rinha.Scoring
import dev.handson.fraudlab.rinha.TestData
import java.time.Duration
import java.util.Locale
import kotlin.system.exitProcess

/**
 * `loadtest [--url U] [--vus N] [--duracao S] [--amostra N]`
 * Passo 5: só o modelo fechado. O modelo aberto (o do k6 oficial) nasce no passo 6.
 */
fun main(args: Array<String>) {
  val opts = args.toList().chunked(2).associate { it[0].removePrefix("--") to it.getOrElse(1) { "" } }
  val url = opts["url"] ?: "http://localhost:9999"
  val data = TestData.load(RinhaFiles.locate().testData)
  val entries = data.entries.take(opts["amostra"]?.toInt() ?: data.entries.size)
  val vus = opts["vus"]?.toInt() ?: 10
  val duration = Duration.ofSeconds(opts["duracao"]?.toLong() ?: 30)

  println("modelo fechado: $vus VUs por ${duration.seconds}s contra $url (${entries.size} payloads disponíveis)")
  val start = System.nanoTime()
  val stats = ClosedLoop(HttpTarget(url), vus, duration).run(entries)
  val seconds = (System.nanoTime() - start) / 1e9
  report(stats, seconds)
  exitProcess(0)
}

internal fun report(stats: LoadStats, seconds: Double) {
  val n = stats.latency.totalCount
  val b = stats.breakdown()
  val p99 = stats.percentileMs(99.0)
  println(
    String.format(
      Locale.ROOT,
      "%d requisições em %.1fs (%.1f req/s) | p50=%.2fms p99=%.2fms max=%.2fms",
      n, seconds, n / seconds, stats.percentileMs(50.0), p99, stats.latency.maxValue / 1000.0,
    ),
  )
  println(b)
  println(String.format(Locale.ROOT, "score_p99=%.2f  final=%.2f", Scoring.p99Score(p99), Scoring.p99Score(p99) + b.detectionScore()))
}
```

Os testes rodam contra um servidor HTTP falso (JDK `HttpServer`) com tempo de serviço controlado:

`FakeServer.kt`:

```kotlin
package dev.handson.fraudlab.loadtest

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.Executors

/**
 * Um servidor HTTP de verdade (o do JDK) que responde `approved: true` depois de [serviceMillis], e que pode
 * "congelar" uma vez (como uma pausa de GC ou um vizinho barulhento): quem chegar entre [stallAtMillis] e
 * [stallAtMillis] + [stallMillis] desde o start espera o congelamento acabar.
 */
class FakeServer(
  private val serviceMillis: Long = 1,
  private val stallAtMillis: Long = -1,
  private val stallMillis: Long = 0,
) : AutoCloseable {
  private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 1024)
  private val t0 = System.nanoTime()
  val url: String get() = "http://127.0.0.1:${server.address.port}"

  init {
    server.executor = Executors.newVirtualThreadPerTaskExecutor()
    server.createContext("/fraud-score") { ex ->
      ex.requestBody.readAllBytes()
      val now = (System.nanoTime() - t0) / 1_000_000
      val stallEnd = stallAtMillis + stallMillis
      if (stallAtMillis >= 0 && now in stallAtMillis until stallEnd) Thread.sleep(stallEnd - now)
      Thread.sleep(serviceMillis)
      val body = """{"approved":true,"fraud_score":0.0}""".toByteArray()
      ex.responseHeaders.add("Content-Type", "application/json")
      ex.sendResponseHeaders(200, body.size.toLong())
      ex.responseBody.use { it.write(body) }
    }
    server.start()
  }

  override fun close() = server.stop(0)
}
```

`ClosedLoopTest.kt`:

```kotlin
package dev.handson.fraudlab.loadtest

import dev.handson.fraudlab.fraud.Customer
import dev.handson.fraudlab.fraud.Merchant
import dev.handson.fraudlab.fraud.Terminal
import dev.handson.fraudlab.fraud.Transaction
import dev.handson.fraudlab.fraud.TxInfo
import dev.handson.fraudlab.rinha.Scoring
import dev.handson.fraudlab.rinha.TestEntry
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Entradas sintéticas (o servidor falso não lê o corpo): metade legítima, metade fraude. */
fun fakeEntries(n: Int): List<TestEntry> = List(n) { i ->
  val t = Transaction(
    "tx-$i", TxInfo(1.0, 1, "2026-03-11T18:45:53Z"), Customer(1.0, 1, emptyList()),
    Merchant("M", "5411", 1.0), Terminal(isOnline = false, cardPresent = true, kmFromHome = 1.0), null,
  )
  TestEntry(t, "{}", expectedApproved = i % 2 == 0, expectedFraudScore = 0.0)
}

class ClosedLoopTest {
  @Test
  fun throughputIsBoundedByLittlesLaw() {
    FakeServer(serviceMillis = 10).use { server ->
      val vus = 4
      val stats = ClosedLoop(HttpTarget(server.url), vus, Duration.ofSeconds(1)).run(fakeEntries(100_000))
      // X = N / R: 4 usuários / ~10 ms = no máximo ~400 req/s, por mais rápido que o servidor pudesse ir.
      val n = stats.latency.totalCount
      assertTrue(n in 200..400, "vazão fora da lei de Little: $n requisições em 1 s")
      assertTrue(stats.percentileMs(50.0) >= 10.0)
    }
  }

  @Test
  fun scoresEachAnswerAgainstTheExpectedLabel() {
    FakeServer().use { server ->
      val stats = ClosedLoop(HttpTarget(server.url), 2, Duration.ofSeconds(5)).run(fakeEntries(10))
      // O servidor falso aprova tudo: as 5 legítimas são TN e as 5 fraudes viram FN.
      assertEquals(Scoring.Breakdown(tn = 5, fn = 5), stats.breakdown())
    }
  }
}
```

✅ **Como verificar**
- `./gradlew test` → 26 verdes. O `ClosedLoopTest` confere a lei de Little: 4 VUs × 10 ms de serviço por 1 s → entre 200 e 400 requisições.
- Com a API naive **recém-iniciada** (`make api VARIANT=naive`): `make load ARGS="--modelo fechado --vus 1 --duracao 15"` 🔬 → 12 requisições, p50 1296 ms, p99 1811 ms, 0 erros, `final=2741.97`. Parece "aceitável".

💥 **Quebre de propósito**
1. Mesma API, agora `make load ARGS="--modelo fechado --vus 10 --duracao 20"`.
2. Resultado real 🔬: 100 requisições, **todas com erro** (p99 2025 ms = o *timeout* de 2 s), `final=-6000`. Depois que o teste termina, a API continua com **300–850% de CPU por minutos** e o RSS chega a 8,5 GB; um `curl` feito depois esperou 77 s.
3. Por que: o cliente desiste em 2 s, mas o Tomcat continua processando cada requisição abandonada (o servidor não sabe que o cliente foi embora até tentar escrever a resposta). A fila só cresce: uma espiral da morte. Mate a API (`Ctrl+C`) e sempre comece medições com um processo novo.

🎤 **Pergunta de entrevista:** "Seu teste com 1 usuário deu p99 de 1,8 s e zero erros. Está pronto para produção?" → [Q7](../02_perguntas_e_respostas.md#q7), [Q9](../02_perguntas_e_respostas.md#q9).

☑️ **Checklist do passo 5**
- [ ] Criei `HttpTarget.kt`, `LoadStats.kt`, `ClosedLoop.kt`, o novo `Main.kt` e os testes.
- [ ] 26 testes verdes.
- [ ] Vi a diferença entre 1 VU e 10 VUs contra a versão ingênua, e o backlog depois do teste.

---

## Passo 6 — Gerador de carga II: o modelo aberto e o k6 oficial
<a id="passo-6"></a>

🎯 **Objetivo:** reproduzir o perfil do teste oficial (chegadas de 1 → 900 req/s em 120 s, até 250 em voo) e rodar o próprio k6 da Rinha num contêiner.

📚 **Conceito:** no **modelo aberto**, as requisições chegam num horário planejado, quer o servidor responda ou não (o `ramping-arrival-rate` do k6). Se o servidor para 500 ms, as requisições planejadas para esse intervalo esperam; medir a latência a partir do horário **planejado** revela a pausa. O modelo fechado a esconde: os VUs simplesmente deixam de mandar. Esse viés se chama **omissão coordenada**. A rampa linear de 1 a 900 em 120 s tem ⌊(1 + 900)/2 × 120⌋ = 54.060 chegadas. · Teoria [§2.4](../01_teoria.md#s2-4).

🛠️ **Implementação**

`ArrivalSchedule.kt`:

```kotlin
package dev.handson.fraudlab.loadtest

import kotlin.math.floor
import kotlin.math.sqrt

/**
 * Chegadas de uma rampa linear de taxa, como o `ramping-arrival-rate` do k6 oficial (1 → 900 req/s em 120 s).
 * A taxa no instante t é r(t) = from + a·t, com a = (to − from) / duração. O número de chegadas até t é a área sob a
 * reta: N(t) = from·t + a·t²/2. A chegada i acontece quando N(t) = i: é a raiz positiva dessa equação do 2º grau.
 * Puro e determinístico: o mesmo cronograma em toda rodada.
 */
class ArrivalSchedule(private val from: Double, private val to: Double, private val durationSeconds: Double) {
  init {
    require(from > 0 && to > 0 && durationSeconds > 0) { "taxas e duração devem ser positivas" }
  }

  private val a = (to - from) / durationSeconds

  /** Total de chegadas da rampa: a área do trapézio. 1 → 900 em 120 s = 54.060 (o `estimated-requests.sh` oficial). */
  val total: Long = floor((from + to) / 2 * durationSeconds).toLong()

  /** Instante da chegada [i] (0, 1, 2…), em segundos desde o início. */
  fun at(i: Long): Double = if (a == 0.0) i / from else (-from + sqrt(from * from + 2 * a * i)) / a
}
```

`OpenLoop.kt`:

```kotlin
package dev.handson.fraudlab.loadtest

import dev.handson.fraudlab.rinha.TestEntry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Semaphore
import java.util.concurrent.locks.LockSupport

/**
 * Modelo **aberto**: as requisições saem no horário do [schedule], responda o servidor ou não. Se ele trava, a fila
 * cresce e cada requisição atrasada mede a espera: é o que um tráfego real (e o k6 oficial) vê.
 *
 * [maxInFlight] imita o `maxVUs` do k6 (250): sem usuário livre, a chegada é descartada e contada em `dropped`
 * (o k6 chama de `dropped_iterations`; não vira erro na pontuação, mas avisa que o gerador saturou).
 */
class OpenLoop(private val target: HttpTarget, private val schedule: ArrivalSchedule, private val maxInFlight: Int) {

  /** [service]: latência do envio à resposta (o `http_req_duration` do k6, que vai para a pontuação).
   *  [fromIntended]: do horário em que a requisição **deveria** ter saído à resposta (corrige *coordinated omission*). */
  class Result(val service: LoadStats, val fromIntended: LoadStats)

  fun run(entries: List<TestEntry>): Result {
    val service = LoadStats()
    val fromIntended = LoadStats()
    val n = minOf(schedule.total, entries.size.toLong()).toInt()
    val done = CountDownLatch(n)
    val slots = Semaphore(maxInFlight)
    val start = System.nanoTime()
    for (i in 0 until n) {
      val intended = start + (schedule.at(i.toLong()) * 1e9).toLong()
      val wait = intended - System.nanoTime()
      if (wait > 0) LockSupport.parkNanos(wait)
      if (!slots.tryAcquire()) {
        service.dropped.increment()
        done.countDown()
        continue
      }
      val e = entries[i]
      val sent = System.nanoTime()
      target.sendAsync(e.requestJson).whenComplete { approved, _ ->
        val now = System.nanoTime()
        service.record(e.expectedApproved, approved, (now - sent) / 1000)
        fromIntended.record(e.expectedApproved, approved, (now - intended) / 1000)
        slots.release()
        done.countDown()
      }
    }
    done.await()
    return Result(service, fromIntended)
  }
}
```

O resultado sai no mesmo formato do `results.json` oficial, com campos extras:

`ResultsJson.kt`:

```kotlin
package dev.handson.fraudlab.loadtest

import dev.handson.fraudlab.rinha.Scoring
import dev.handson.fraudlab.rinha.json
import java.nio.file.Files
import java.nio.file.Path
import kotlin.math.round

private fun r2(x: Double) = round(x * 100) / 100

/** Escreve o mesmo `results.json` do test.js oficial (mais `extra`, que o oficial não tem). */
fun writeResults(path: Path, stats: LoadStats, expectedTotal: Int, expectedFrauds: Int, extra: Map<String, Any>) {
  val b = stats.breakdown()
  val p99 = stats.percentileMs(99.0)
  val p99Score = Scoring.p99Score(p99)
  val det = b.detectionScore()
  val result = linkedMapOf(
    "expected" to mapOf("total" to expectedTotal, "fraud_count" to expectedFrauds),
    "p99" to "%.2fms".format(java.util.Locale.ROOT, p99),
    "scoring" to linkedMapOf(
      "breakdown" to linkedMapOf(
        "false_positive_detections" to b.fp,
        "false_negative_detections" to b.fn,
        "true_positive_detections" to b.tp,
        "true_negative_detections" to b.tn,
        "http_errors" to b.errors,
      ),
      "failure_rate" to "${r2(b.failureRate * 100)}%",
      "weighted_errors_E" to b.weightedErrors,
      "error_rate_epsilon" to round(b.epsilon * 1e6) / 1e6,
      "p99_score" to mapOf("value" to r2(p99Score), "cut_triggered" to (p99 > 2000)),
      "detection_score" to mapOf("value" to r2(det), "cut_triggered" to b.cutTriggered),
      "final_score" to r2(p99Score + det),
    ),
    "extra" to extra,
  )
  Files.createDirectories(path.toAbsolutePath().parent)
  json.writerWithDefaultPrettyPrinter().writeValue(path.toFile(), result)
}
```

`Main.kt`:

```kotlin
package dev.handson.fraudlab.loadtest

import dev.handson.fraudlab.rinha.RinhaFiles
import dev.handson.fraudlab.rinha.Scoring
import dev.handson.fraudlab.rinha.TestData
import java.nio.file.Paths
import java.time.Duration
import java.util.Locale
import kotlin.system.exitProcess

/**
 * `loadtest [--modelo aberto|fechado] [--url U] [--amostra N]`
 *  - aberto (padrão, o do k6 oficial): `--de 1 --ate 900 --duracao 120 --max-vus 250 --saida results/results.json`
 *  - fechado (passo 5): `--vus 10 --duracao 30`
 */
fun main(args: Array<String>) {
  val opts = args.toList().chunked(2).associate { it[0].removePrefix("--") to it.getOrElse(1) { "" } }
  val url = opts["url"] ?: "http://localhost:9999"
  val data = TestData.load(RinhaFiles.locate().testData)
  val entries = data.entries.take(opts["amostra"]?.toInt() ?: data.entries.size)
  val target = HttpTarget(url)

  if (opts["modelo"] == "fechado") {
    val vus = opts["vus"]?.toInt() ?: 10
    val duration = Duration.ofSeconds(opts["duracao"]?.toLong() ?: 30)
    println("modelo fechado: $vus VUs por ${duration.seconds}s contra $url (${entries.size} payloads disponíveis)")
    val start = System.nanoTime()
    val stats = ClosedLoop(target, vus, duration).run(entries)
    report(stats, (System.nanoTime() - start) / 1e9)
    exitProcess(0)
  }

  val from = opts["de"]?.toDouble() ?: 1.0
  val to = opts["ate"]?.toDouble() ?: 900.0
  val seconds = opts["duracao"]?.toDouble() ?: 120.0
  val maxVus = opts["max-vus"]?.toInt() ?: 250
  val schedule = ArrivalSchedule(from, to, seconds)
  println("modelo aberto: $from → $to req/s em ${seconds}s (${schedule.total} chegadas), max $maxVus em voo, contra $url")
  val start = System.nanoTime()
  val result = OpenLoop(target, schedule, maxVus).run(entries)
  val elapsed = (System.nanoTime() - start) / 1e9
  report(result.service, elapsed)
  println(
    String.format(
      Locale.ROOT,
      "descartadas (sem VU livre): %d | p99 desde o horário planejado: %.2fms",
      result.service.dropped.sum(), result.fromIntended.percentileMs(99.0),
    ),
  )
  val out = Paths.get(opts["saida"] ?: "results/results.json")
  writeResults(
    out, result.service, data.entries.size, data.fraudCount,
    mapOf(
      "dropped_iterations" to result.service.dropped.sum(),
      "p99_from_intended_ms" to result.fromIntended.percentileMs(99.0),
      "p50_ms" to result.service.percentileMs(50.0),
    ),
  )
  println("resultado em ${out.toAbsolutePath()}")
  exitProcess(0)
}

internal fun report(stats: LoadStats, seconds: Double) {
  val n = stats.latency.totalCount
  val b = stats.breakdown()
  val p99 = stats.percentileMs(99.0)
  println(
    String.format(
      Locale.ROOT,
      "%d requisições em %.1fs (%.1f req/s) | p50=%.2fms p99=%.2fms max=%.2fms",
      n, seconds, n / seconds, stats.percentileMs(50.0), p99, stats.latency.maxValue / 1000.0,
    ),
  )
  println(b)
  println(String.format(Locale.ROOT, "score_p99=%.2f  final=%.2f", Scoring.p99Score(p99), Scoring.p99Score(p99) + b.detectionScore()))
}
```

`ArrivalScheduleTest.kt`:

```kotlin
package dev.handson.fraudlab.loadtest

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ArrivalScheduleTest {
  @Test
  fun officialRampHasTheEstimatedNumberOfRequests() {
    // estimated-requests.sh: (1 + 900) × 120 / 2 = 54.060 requisições.
    val s = ArrivalSchedule(1.0, 900.0, 120.0)
    assertEquals(54_060, s.total)
    assertEquals(0.0, s.at(0))
    assertEquals(120.0, s.at(s.total), 0.01)
  }

  @Test
  fun arrivalsAreIncreasingAndGetDenser() {
    val s = ArrivalSchedule(1.0, 900.0, 120.0)
    val gaps = (1L..s.total).map { s.at(it) - s.at(it - 1) }
    assertTrue(gaps.all { it > 0 }, "chegadas fora de ordem")
    assertTrue(gaps.first() > 0.1 && gaps.last() < 0.0012, "intervalos: ${gaps.first()} … ${gaps.last()}")
  }

  @Test
  fun constantRateIsEvenlySpaced() {
    val s = ArrivalSchedule(200.0, 200.0, 2.0)
    assertEquals(400, s.total)
    assertEquals(0.5, s.at(100), 1e-12)
  }
}
```

O teste de omissão coordenada põe uma pausa de 500 ms no servidor falso e mede os dois modelos:

`CoordinatedOmissionTest.kt`:

```kotlin
package dev.handson.fraudlab.loadtest

import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * O servidor congela 500 ms no meio do teste. O modelo fechado registra a pausa uma vez por usuário e o p99 nem
 * percebe; o modelo aberto continua mandando no horário e mede a fila inteira. Mesmo servidor, mesmo defeito.
 */
class CoordinatedOmissionTest {
  @Test
  fun openModelSeesTheStallThatTheClosedModelHides() {
    val closedP99 = FakeServer(serviceMillis = 1, stallAtMillis = 400, stallMillis = 500).use { server ->
      ClosedLoop(HttpTarget(server.url), 2, Duration.ofMillis(1500)).run(fakeEntries(100_000)).percentileMs(99.0)
    }
    val openP99 = FakeServer(serviceMillis = 1, stallAtMillis = 400, stallMillis = 500).use { server ->
      OpenLoop(HttpTarget(server.url), ArrivalSchedule(200.0, 200.0, 1.5), 1000)
        .run(fakeEntries(300)).service.percentileMs(99.0)
    }
    assertTrue(closedP99 < 100, "fechado deveria esconder a pausa: p99=$closedP99 ms")
    assertTrue(openP99 > 250, "aberto deveria ver a pausa: p99=$openP99 ms")
  }
}
```

O k6 oficial, sem instalar nada (o `test.js` da Rinha é copiado e só o host e a rampa são ajustados):

`infra/k6.sh`:

```bash
#!/usr/bin/env bash
# Roda o teste oficial da Rinha (test/test.js) com o k6 num contêiner, contra a porta 9999 do host.
# Não instala nada na máquina: só precisa do Docker.
#
#   infra/k6.sh                       # perfil oficial: 1 → 900 req/s em 120 s
#   TARGET=50 DURATION=20 infra/k6.sh # rampa mais curta (para a versão ingênua não derreter a máquina)
#
# O resultado (mesmo formato da avaliação oficial) fica em results/k6/test/results.json.
set -euo pipefail
HERE=$(cd "$(dirname "$0")/.." && pwd)
RINHA_DIR=${RINHA_DIR:-$(cd "$HERE/../.." && pwd)}
OUT="${K6_OUT:-$HERE/results/k6}"   # K6_OUT: outra pasta (precisa estar compartilhada com o Docker)
TARGET=${TARGET:-900}
DURATION=${DURATION:-120}

mkdir -p "$OUT/test"
cp "$RINHA_DIR/test/test.js" "$RINHA_DIR/test/test-data.json" "$OUT/"
# Dentro do contêiner, "localhost" é o próprio contêiner: o host é host.docker.internal (Docker Desktop).
sed -i.bak \
  -e 's#http://localhost:9999#http://host.docker.internal:9999#' \
  -e "s#{ duration: '120s', target: 900 }#{ duration: '${DURATION}s', target: ${TARGET} }#" \
  "$OUT/test.js"
grep -q "target: ${TARGET} }" "$OUT/test.js" || { echo "não consegui ajustar o perfil do test.js" >&2; exit 1; }

docker run --rm --add-host=host.docker.internal:host-gateway -e K6_NO_USAGE_REPORT=true -v "$OUT:/work" -w /work grafana/k6:2.4.0 run --quiet test.js
jq . "$OUT/test/results.json"
```

✅ **Como verificar**
- `./gradlew test` → 30 verdes.
- API naive nova + `make load ARGS="--de 1 --ate 50 --duracao 20"` 🔬: 510 chegadas, **todas com erro**, p99 2028 ms, `final=-6000`.
- Mesma rampa no k6 (`TARGET=50 DURATION=20 make k6`) 🔬: 509 erros, p99 2008 ms, `final_score: -6000`. Os dois geradores concordam.

💥 **Quebre de propósito**
1. Em `OpenLoop.kt`, troque o `target.sendAsync(...)` por uma chamada bloqueante (`target.send(...)` dentro do laço do agendador).
2. Rode `./gradlew :loadtest:test --tests '*CoordinatedOmission*'`.
3. Resultado real 🔬: `aberto deveria ver a pausa: p99=3.147 ms`. O agendador passou a esperar cada resposta: virou um modelo fechado com 1 VU e a pausa sumiu da medição.
4. Outro 💥, de ambiente: rode o `docker run` do `k6.sh` sem `--add-host=host.docker.internal:host-gateway` num Docker que não resolve esse nome. Todas as requisições falham na resolução de DNS e o resultado traz `"p99": "0.00ms"` e `p99_score` 0 em vez de -3000: um teste que falha **parece melhor** que um lento. Sempre confira `http_errors`.

🎤 **Pergunta de entrevista:** "O que é omissão coordenada e como seu gerador de carga a evita?" → [Q8](../02_perguntas_e_respostas.md#q8).

☑️ **Checklist do passo 6**
- [ ] Criei `ArrivalSchedule.kt`, `OpenLoop.kt`, `ResultsJson.kt`, o `Main.kt` novo, `infra/k6.sh` e os testes.
- [ ] 30 testes verdes.
- [ ] Rodei o k6 oficial e o meu gerador na mesma rampa: os números concordam.
- [ ] Fiz o 💥 do `send` bloqueante e entendi por que a pausa sumiu.

---

## Passo 7 — O ambiente da Rinha: nginx + 2 APIs com limites
<a id="passo-7"></a>

🎯 **Objetivo:** subir o ambiente como o avaliador sobe: um load balancer na porta 9999 e duas APIs, rede `bridge`, e a soma dos limites em **1 CPU e 350 MB**.

📚 **Conceito:** num contêiner, a JVM lê os limites do cgroup e escolhe sozinha o GC e o tamanho do heap (ergonomia). Quando o processo passa do limite de memória, o kernel o mata (`OOMKilled`, código 137): não há `OutOfMemoryError` para tratar. O load balancer só distribui (round-robin); quem decide é a API. · Teoria [§3.6](../01_teoria.md#s3-6).

🛠️ **Implementação**

A imagem usa o jar já construído e recebe os JSONs da Rinha por um contexto adicional de build (`rinha`, declarado no compose):

`api/Dockerfile`:

```
# syntax=docker/dockerfile:1
# A imagem da API. O jar vem pronto (`make images` roda ./gradlew :api:bootJar antes) e os arquivos da Rinha
# entram pelo contexto adicional "rinha" (o repositório do desafio), declarado no docker-compose.yml.
FROM eclipse-temurin:25.0.5.1_2-jre-alpine
WORKDIR /app
ENV RINHA_DIR=/rinha FRAUDLAB_DATA=/data
COPY --from=rinha resources/normalization.json resources/mcc_risk.json resources/references.json.gz /rinha/resources/
COPY api/build/libs/api.jar app.jar
EXPOSE 9999
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar app.jar"]
```

`infra/docker-compose.yml`:

```yaml
# O ambiente da Rinha: 1 load balancer + 2 APIs em round-robin, rede bridge, porta 9999,
# e a soma dos limites = 1 CPU e 350 MB (docs/br/ARQUITETURA.md).
#   VARIANT=kdtree make up      → escolhe a busca vetorial das APIs
name: fraudlab

x-api: &api
  image: fraudlab-api:dev
  environment:
    FRAUDLAB_VARIANT: ${VARIANT:-naive}
    JAVA_OPTS: ${JAVA_OPTS:--XX:MaxRAMPercentage=75}
  networks: [rinha]
  deploy:
    resources:
      limits:
        cpus: "0.45"
        memory: "160MB"

services:
  api1:
    <<: *api
    build:
      context: ..
      dockerfile: api/Dockerfile
      additional_contexts:
        rinha: ${RINHA_DIR:-../../..}
  api2:
    <<: *api
    pull_policy: never # a imagem é a mesma que o api1 constrói
  lb:
    image: nginx:1.30.9-alpine
    volumes:
      - ./nginx.conf:/etc/nginx/nginx.conf:ro
    ports:
      - "9999:9999"
    depends_on: [api1, api2]
    networks: [rinha]
    deploy:
      resources:
        limits:
          cpus: "0.10"
          memory: "30MB"

networks:
  rinha:
    driver: bridge
```

`infra/nginx.conf`:

```
# O load balancer só distribui (round-robin): não lê o corpo nem decide nada (docs/br/ARQUITETURA.md).
worker_processes 1;

events {
  worker_connections 1024;
}

http {
  access_log off;

  upstream api {
    server api1:9999;
    server api2:9999;
  }

  server {
    listen 9999;
    location / {
      proxy_pass http://api;
    }
  }
}
```

✅ **Como verificar**
- `VARIANT=naive make up` (o alvo constrói o jar e a imagem) e `docker compose -f infra/docker-compose.yml ps -a`.
- `make stats` durante a subida.

💥 **Quebre de propósito** (este passo **é** o 💥)
1. Suba com a versão ingênua: `VARIANT=naive make up` (o padrão do compose neste passo já é `naive`).
2. Resultado real 🔬: `api1` e `api2` saem com `Exited (137)`, `docker inspect` mostra `OOMKilled=true`. O nginx responde **502** em `/ready`. O Spring subiu em 3,99 s com 0,45 CPU (no host: 0,57 s).
3. Por que: o naive precisa de ~600 MB de heap (passo 2) e o contêiner tem 160 MB. `make down` para limpar.

🎤 **Pergunta de entrevista:** "Sua API Java morre no contêiner sem stack trace nenhum. Por onde começa?" → [Q10](../02_perguntas_e_respostas.md#q10).

☑️ **Checklist do passo 7**
- [ ] Criei `api/Dockerfile`, `infra/docker-compose.yml` e `infra/nginx.conf`.
- [ ] Os limites somam 1 CPU (0,45 + 0,45 + 0,10) e 350 MB (160 + 160 + 30).
- [ ] Vi o `OOMKilled=true` e o 502 do nginx.

---

## Passo 8 — Força bruta de verdade: arrays planos e top-5
<a id="passo-8"></a>

🎯 **Objetivo:** a mesma busca exata do oráculo, sem objetos, sem ordenar 3 milhões de pares e sem alocar nada por consulta. E um teste de propriedade que compara qualquer variante com o oráculo.

📚 **Conceito:** um `FloatArray` com os 3M × 14 valores um depois do outro ocupa 168 MB, contíguos: o processador lê em sequência e o *prefetcher* ajuda. Para os 5 vizinhos, não é preciso ordenar tudo: um top-k por inserção custa O(k) por candidato. O JSON é lido em *streaming* (token a token), sem montar a árvore inteira. · Teoria [§3.1](../01_teoria.md#s3-1).

🛠️ **Implementação**

`dataset/ReferenceStream.kt`:

```kotlin
package dev.handson.fraudlab.dataset

import dev.handson.fraudlab.fraud.DIMS
import dev.handson.fraudlab.rinha.json
import java.io.BufferedInputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.GZIPInputStream
import tools.jackson.core.JsonToken

/**
 * Lê `references.json.gz` em *streaming*: um token por vez, sem montar objetos. Para cada registro chama
 * [onReference] com o índice, o vetor (o MESMO array, reaproveitado: copie se for guardar) e se é fraude.
 * Memória: O(1) além do que o chamador guarda. Tempo: O(tamanho do arquivo).
 */
fun streamReferences(path: Path, onReference: (index: Int, vector: DoubleArray, fraud: Boolean) -> Unit): Int {
  val vector = DoubleArray(DIMS)
  var count = 0
  GZIPInputStream(BufferedInputStream(Files.newInputStream(path), 1 shl 16), 1 shl 16).use { input ->
    json.createParser(input).use { p ->
      check(p.nextToken() == JsonToken.START_ARRAY) { "esperava um array de referências" }
      while (p.nextToken() == JsonToken.START_OBJECT) {
        var fraud = false
        var dims = 0
        while (p.nextToken() == JsonToken.PROPERTY_NAME) {
          when (p.currentName()) {
            "vector" -> {
              p.nextToken() // START_ARRAY
              while (p.nextToken() != JsonToken.END_ARRAY) vector[dims++] = p.doubleValue
            }
            "label" -> fraud = p.nextStringValue() == "fraud"
            else -> {
              p.nextToken()
              p.skipChildren()
            }
          }
        }
        check(dims == DIMS) { "referência $count com $dims dimensões" }
        onReference(count++, vector, fraud)
      }
    }
  }
  return count
}
```

`dataset/FlatDataset.kt`:

```kotlin
package dev.handson.fraudlab.dataset

import dev.handson.fraudlab.fraud.DIMS
import java.nio.file.Path

/**
 * As referências como **arrays primitivos planos**: o vetor i ocupa `vectors[i*14 until i*14+14]` (AoS, um vetor
 * depois do outro) e `fraud[i]` é o rótulo. 14 floats + 1 boolean = 57 bytes por vetor, contra ~212 dos objetos,
 * e os dados ficam contíguos na memória (o processador lê em sequência, o *prefetcher* ajuda).
 */
class FlatDataset(val size: Int, val vectors: FloatArray, val fraud: BooleanArray) {
  companion object {
    /** Para testes e experimentos com datasets pequenos montados à mão. */
    fun of(refs: List<Reference>): FlatDataset = FlatDataset(
      refs.size,
      FloatArray(refs.size * DIMS) { refs[it / DIMS].vector[it % DIMS].toFloat() },
      BooleanArray(refs.size) { refs[it].isFraud },
    )

    fun load(path: Path, expected: Int = 3_000_000): FlatDataset {
      var vectors = FloatArray(expected * DIMS)
      var fraud = BooleanArray(expected)
      val n = streamReferences(path) { i, v, isFraud ->
        if (i == fraud.size) { // arquivo maior que o esperado: dobra
          vectors = vectors.copyOf(vectors.size * 2)
          fraud = fraud.copyOf(fraud.size * 2)
        }
        for (d in 0 until DIMS) vectors[i * DIMS + d] = v[d].toFloat()
        fraud[i] = isFraud
      }
      return FlatDataset(n, if (n * DIMS == vectors.size) vectors else vectors.copyOf(n * DIMS), fraud.copyOf(n))
    }
  }
}
```

O top-k ordena por **(distância, índice)**, não só por distância. Hoje a varredura é em ordem e tanto faz, mas os passos 10 e 11 varrem fora de ordem:

`knn/TopK.kt`:

```kotlin
package dev.handson.fraudlab.knn

/**
 * Os [k] melhores vistos até agora, em ordem: menor distância primeiro; em empate, menor índice. A ordem completa
 * (distância, índice) torna o resultado independente da ordem de varredura: buscas que pulam e voltam (partições,
 * árvores) dão o mesmo resultado que a varredura em ordem. Inserção O(k), sem alocar.
 */
class TopK(private val k: Int = K) {
  private val dist = DoubleArray(k) { Double.POSITIVE_INFINITY }
  private val idx = IntArray(k) { Int.MAX_VALUE }
  private var filled = 0

  /** A distância do k-ésimo: o "raio" atual da busca. Quem estiver mais longe não entra. */
  val worst: Double get() = dist[k - 1]

  /** `true` se (d, i) vem antes do k-ésimo na ordem (distância, índice). */
  fun accepts(d: Double, i: Int): Boolean = d < dist[k - 1] || (d == dist[k - 1] && i < idx[k - 1])

  fun offer(d: Double, i: Int) {
    if (!accepts(d, i)) return
    var j = k - 1
    while (j > 0 && (dist[j - 1] > d || (dist[j - 1] == d && idx[j - 1] > i))) {
      dist[j] = dist[j - 1]
      idx[j] = idx[j - 1]
      j--
    }
    dist[j] = d
    idx[j] = i
    if (filled < k) filled++
  }

  /** Os índices em ordem. Com menos de k referências no dataset, só os que existem. */
  fun indices(): IntArray = idx.copyOf(filled)
}
```

`knn/FlatKnn.kt`:

```kotlin
package dev.handson.fraudlab.knn

import dev.handson.fraudlab.dataset.FlatDataset
import dev.handson.fraudlab.fraud.DIMS
import dev.handson.fraudlab.instrument.Counters

/**
 * Força bruta "de verdade": uma passada pelo array plano, distância em float, top-5 por inserção (sem ordenar N).
 * Tempo: O(N·d) por consulta, sem alocação. Memória: os dados (≈ 168 MB para 3M × 14 floats).
 */
class FlatKnn(private val data: FlatDataset) : Knn {
  override val size: Int get() = data.size

  override fun nearest(query: DoubleArray, counters: Counters): IntArray {
    val q = FloatArray(DIMS) { query[it].toFloat() }
    val v = data.vectors
    val top = TopK()
    var base = 0
    for (i in 0 until data.size) {
      var sum = 0f
      for (d in 0 until DIMS) {
        val x = q[d] - v[base + d]
        sum += x * x
      }
      top.offer(sum.toDouble(), i)
      base += DIMS
    }
    counters.add(DISTANCES, data.size.toLong())
    return top.indices()
  }

  override fun isFraud(index: Int): Boolean = data.fraud[index]
}
```

`Engines` ganha o ramo `FLAT` (arquivo completo):

<details><summary><code>knn/Engines.kt</code> (passo 8)</summary>

`knn/Engines.kt`:

```kotlin
package dev.handson.fraudlab.knn

import dev.handson.fraudlab.dataset.FlatDataset
import dev.handson.fraudlab.dataset.JsonReferences
import dev.handson.fraudlab.fraud.FraudDetector
import dev.handson.fraudlab.fraud.MccRisk
import dev.handson.fraudlab.fraud.Normalization
import dev.handson.fraudlab.fraud.Vectorizer
import dev.handson.fraudlab.lab.pending
import dev.handson.fraudlab.rinha.RinhaFiles

/** Monta a busca de cada variante a partir dos arquivos. É o único lugar que conhece todas. */
object Engines {
  fun load(variant: KnnVariant, files: RinhaFiles): Knn = when (variant) {
    KnnVariant.NAIVE -> NaiveKnn(JsonReferences.load(files.references))
    KnnVariant.FLAT -> FlatKnn(FlatDataset.load(files.references))
    else -> pending(variant.step)
  }

  fun vectorizer(files: RinhaFiles): Vectorizer =
    Vectorizer(Normalization.load(files.normalization), MccRisk.load(files.mccRisk))

  fun detector(variant: KnnVariant, files: RinhaFiles): FraudDetector =
    FraudDetector(vectorizer(files), load(variant, files))
}
```

</details>

O experimento `bench` mede cada variante numa thread, depois do aquecimento do JIT, com as mesmas consultas:

`experiments/BenchExperiment.kt`:

```kotlin
package dev.handson.fraudlab.experiments

import dev.handson.fraudlab.instrument.Counters
import dev.handson.fraudlab.instrument.formatBytes
import dev.handson.fraudlab.instrument.formatNanos
import dev.handson.fraudlab.instrument.usedHeapBytes
import dev.handson.fraudlab.knn.DISTANCES
import dev.handson.fraudlab.knn.Engines
import dev.handson.fraudlab.knn.KnnVariant
import dev.handson.fraudlab.lab.Env
import dev.handson.fraudlab.lab.intOption
import dev.handson.fraudlab.lab.option
import dev.handson.fraudlab.rinha.RinhaFiles
import dev.handson.fraudlab.rinha.TestData
import java.util.Locale

/**
 * `lab bench [--variantes a,b] [--consultas N] [--aquecimento W]`: latência de uma consulta (uma thread, depois do
 * aquecimento do JIT), distâncias calculadas por consulta e heap ocupado por variante. Mesmas consultas para todas.
 */
internal fun bench(env: Env) {
  val files = RinhaFiles.locate()
  val variants = (env.option("variantes") ?: "flat").split(",").map { KnnVariant.of(it.trim()) }
  val n = env.intOption("consultas", 200)
  val warmup = env.intOption("aquecimento", 20)
  val vectorizer = Engines.vectorizer(files)
  val queries = TestData.load(files.testData).entries.take(n + warmup).map { vectorizer.vectorize(it.request) }

  env.out.println(String.format(Locale.ROOT, "%-10s %10s %12s %12s %12s %14s", "variante", "carga", "heap", "mediana", "p99", "dist/consulta"))
  for (v in variants) {
    val before = usedHeapBytes()
    val start = System.nanoTime()
    val knn = Engines.load(v, files)
    val load = System.nanoTime() - start
    val heap = usedHeapBytes() - before

    for (q in queries.take(warmup)) knn.nearest(q)
    val c = Counters()
    val times = LongArray(n)
    for (i in 0 until n) {
      val t0 = System.nanoTime()
      knn.nearest(queries[warmup + i], c)
      times[i] = System.nanoTime() - t0
    }
    times.sort()
    val perQuery = c[DISTANCES] / n
    env.counters.add("${v.id}.$DISTANCES", c[DISTANCES])
    env.out.println(
      String.format(
        Locale.ROOT, "%-10s %10s %12s %12s %12s %14d",
        v.id, formatNanos(load), formatBytes(heap), formatNanos(times[n / 2]), formatNanos(times[(n * 99) / 100]), perQuery,
      ),
    )
  }
}
```

Registre `::bench` em `"bench"`. Nos testes, o gerador de datasets pequenos usa valores numa grade de 1/8 (exatos em `float`, `double` e int16) e cria empates de propósito; `assertSameAsOracle` é a propriedade que todas as variantes vão cumprir:

`knn/Oracle.kt` (teste):

```kotlin
package dev.handson.fraudlab.knn

import dev.handson.fraudlab.dataset.Reference
import dev.handson.fraudlab.fraud.DIMS
import dev.handson.fraudlab.instrument.Rng
import dev.handson.fraudlab.instrument.forAll
import kotlin.test.assertContentEquals

/**
 * Datasets pequenos com valores numa grade de 1/8 (exatos em float, double e int16: a comparação com o oráculo é
 * exata) e muitos empates de propósito. Dimensões 5 e 6 valem -1 juntas em ~20% dos vetores, como no dataset real.
 */
fun randomVector(rng: Rng): DoubleArray {
  val v = DoubleArray(DIMS) { rng.nextInt(9) / 8.0 }
  if (rng.nextInt(5) == 0) {
    v[5] = -1.0
    v[6] = -1.0
  }
  return v
}

fun randomReferences(rng: Rng, n: Int): List<Reference> =
  List(n) { Reference(randomVector(rng), if (rng.nextInt(3) == 0) "fraud" else "legit") }

/** Propriedade: para datasets e consultas aleatórias, [build] devolve exatamente os vizinhos do oráculo. */
fun assertSameAsOracle(seed: Long, cases: Int, build: (List<Reference>) -> Knn) {
  forAll(seed, cases, { rng -> randomReferences(rng, 1 + rng.nextInt(300)) to List(3) { randomVector(rng) } }) { (refs, queries) ->
    val oracle = NaiveKnn(refs)
    val knn = build(refs)
    for (q in queries) {
      assertContentEquals(oracle.nearest(q), knn.nearest(q), "consulta ${q.contentToString()} em ${refs.size} refs")
    }
  }
}
```

`knn/TopKTest.kt` (teste):

```kotlin
package dev.handson.fraudlab.knn

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class TopKTest {
  @Test
  fun keepsTheFiveSmallestInOrder() {
    val top = TopK()
    listOf(9.0, 1.0, 8.0, 2.0, 7.0, 3.0, 6.0, 4.0).forEachIndexed { i, d -> top.offer(d, i) }
    assertContentEquals(intArrayOf(1, 3, 5, 7, 6), top.indices()) // distâncias 1, 2, 3, 4, 6
    assertEquals(6.0, top.worst)
  }

  @Test
  fun tieBreakDoesNotDependOnTheOrderOfOffers() {
    val forward = TopK()
    val backward = TopK()
    for (i in 0 until 10) forward.offer(1.0, i)
    for (i in 9 downTo 0) backward.offer(1.0, i)
    assertContentEquals(intArrayOf(0, 1, 2, 3, 4), forward.indices())
    assertContentEquals(intArrayOf(0, 1, 2, 3, 4), backward.indices())
  }

  // Achado pelo oráculo (FlatKnnTest, caso 57 da semente 8): com 2 referências, saíam 3 índices sentinela.
  @Test
  fun fewerReferencesThanKReturnsOnlyWhatExists() {
    val top = TopK()
    top.offer(2.0, 0)
    top.offer(1.0, 1)
    assertContentEquals(intArrayOf(1, 0), top.indices())
  }
}
```

`knn/FlatKnnTest.kt` (teste):

```kotlin
package dev.handson.fraudlab.knn

import dev.handson.fraudlab.dataset.FlatDataset
import kotlin.test.Test

class FlatKnnTest {
  @Test
  fun agreesWithTheOracle() = assertSameAsOracle(seed = 8, cases = 500) { FlatKnn(FlatDataset.of(it)) }
}
```

`RealData` ganha o dataset plano e `DocExamplesTest`, o caso `flatFindsTheSameNeighbors`:

<details><summary><code>knn/RealData.kt</code> e <code>knn/DocExamplesTest.kt</code> (passo 8)</summary>

`knn/RealData.kt` (teste):

```kotlin
package dev.handson.fraudlab.knn

import dev.handson.fraudlab.dataset.FlatDataset
import dev.handson.fraudlab.dataset.JsonReferences
import dev.handson.fraudlab.rinha.RinhaFiles

/** O dataset real, carregado uma vez por JVM de teste (os testes que usam as 3M referências compartilham). */
object RealData {
  val files: RinhaFiles = RinhaFiles.locate()
  val references by lazy { JsonReferences.load(files.references) }
  val vectorizer by lazy { Engines.vectorizer(files) }
  val flat by lazy { FlatDataset.load(files.references) }
}
```

`knn/DocExamplesTest.kt` (teste):

```kotlin
package dev.handson.fraudlab.knn

import dev.handson.fraudlab.fraud.Transaction
import dev.handson.fraudlab.rinha.json
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import tools.jackson.module.kotlin.readValue

/**
 * Os dois fluxos completos de docs/br/REGRAS_DE_DETECCAO.md, contra as 3M referências reais.
 * A decisão bate com a documentação (0 e 5 fraudes), mas as distâncias impressas lá (0.0340…, 0.2315…) não são as do
 * `references.json.gz` atual: os valores abaixo foram conferidos com um oráculo independente em Python.
 */
class DocExamplesTest {
  private val legit = """{"id":"tx-1329056812",
    "transaction":{"amount":41.12,"installments":2,"requested_at":"2026-03-11T18:45:53Z"},
    "customer":{"avg_amount":82.24,"tx_count_24h":3,"known_merchants":["MERC-003","MERC-016"]},
    "merchant":{"id":"MERC-016","mcc":"5411","avg_amount":60.25},
    "terminal":{"is_online":false,"card_present":true,"km_from_home":29.23},"last_transaction":null}"""
  private val fraud = """{"id":"tx-3330991687",
    "transaction":{"amount":9505.97,"installments":10,"requested_at":"2026-03-14T05:15:12Z"},
    "customer":{"avg_amount":81.28,"tx_count_24h":20,"known_merchants":["MERC-008","MERC-007","MERC-005"]},
    "merchant":{"id":"MERC-068","mcc":"7802","avg_amount":54.86},
    "terminal":{"is_online":false,"card_present":true,"km_from_home":952.27},"last_transaction":null}"""

  private fun check(knn: Knn, payload: String, indices: IntArray, distances: List<Double>, frauds: Int) {
    val query = RealData.vectorizer.vectorize(json.readValue<Transaction>(payload))
    val nearest = knn.nearest(query)
    assertContentEquals(indices, nearest)
    val refs = RealData.references
    assertEquals(distances, nearest.map { Math.round(sqrt(squaredDistance(query, refs[it].vector)) * 10_000) / 10_000.0 })
    assertEquals(frauds, nearest.count { knn.isFraud(it) })
  }

  @Test
  fun naiveFindsTheNeighborsOfTheDocs() {
    val knn = NaiveKnn(RealData.references)
    check(knn, legit, LEGIT_NEIGHBORS, listOf(0.0058, 0.0067, 0.0114, 0.0147, 0.0154), frauds = 0)
    check(knn, fraud, FRAUD_NEIGHBORS, listOf(0.0498, 0.0971, 0.1145, 0.1226, 0.1377), frauds = 5)
  }

  @Test
  fun flatFindsTheSameNeighbors() {
    val knn = FlatKnn(RealData.flat)
    check(knn, legit, LEGIT_NEIGHBORS, listOf(0.0058, 0.0067, 0.0114, 0.0147, 0.0154), frauds = 0)
    check(knn, fraud, FRAUD_NEIGHBORS, listOf(0.0498, 0.0971, 0.1145, 0.1226, 0.1377), frauds = 5)
  }
}

val LEGIT_NEIGHBORS = intArrayOf(2120963, 1028864, 570415, 452589, 2728265)
val FRAUD_NEIGHBORS = intArrayOf(687501, 731246, 2430750, 1350975, 2641800)
```

</details>

✅ **Como verificar**
- `./gradlew :core:test` → 35 verdes.
- `make bench EXP=bench ARGS="--variantes naive,flat --consultas 30 --aquecimento 5"` 🔬:

  | variante | carga | heap | mediana | p99 |
  |---|---|---|---|---|
  | naive | 1,94 s | 599,5 MB | 809,6 ms | 859,6 ms |
  | flat | 1,32 s | 163,0 MB | **8,4 ms** | 11,8 ms |

  As duas calculam 3M distâncias por consulta: os ~100× vêm só de layout de memória e de não ordenar nem alocar.
- `make bench EXP=acuracia ARGS="--variante flat"` 🔬: as **54.100** entradas, 0 divergências, `score_det=3000`, 2,6 ms por consulta com 10 threads.

💥 **Quebre de propósito**
1. O oráculo já quebrou algo de verdade durante a escrita deste lab: a primeira versão do `TopK` devolvia sempre 5 índices. Com menos de 5 referências, saíam `Int.MAX_VALUE` como "vizinhos". O `FlatKnnTest` achou: `propriedade falhou no caso 57 (seed=8): … em 2 refs. Expected <[1, 0]>, actual <[1, 0, 2147483647, 2147483647, 2147483647]>`. O teste `fewerReferencesThanKReturnsOnlyWhatExists` ficou como regressão.
2. Agora quebre você: em `Vectorizer.kt`, comente o arredondamento final (`for (i in 0 until DIMS) v[i] = round4(v[i])`) e rode `make bench EXP=acuracia ARGS="--variante flat"`.
3. Resultado real 🔬: `≠ tx-17443033: fraud_score 0.6, gabarito 0.8` e mais duas; `FN=1, E=3, score_det=2819.38`. Três consultas em 54 mil mudaram de vizinhos por diferenças na 5ª casa decimal, e uma virou fraude aprovada.
4. Por que: as referências foram geradas a partir de vetores arredondados; a consulta precisa estar no mesmo espaço. Desfaça.

🎤 **Pergunta de entrevista:** "Como você garante que a versão otimizada dá exatamente o mesmo resultado que a simples?" → [Q3](../02_perguntas_e_respostas.md#q3), [Q4](../02_perguntas_e_respostas.md#q4).

☑️ **Checklist do passo 8**
- [ ] Criei `ReferenceStream.kt`, `FlatDataset.kt`, `TopK.kt`, `FlatKnn.kt`, `BenchExperiment.kt`, `Oracle.kt` e os testes; atualizei `Engines`, `RealData` e `DocExamplesTest`.
- [ ] 35 testes verdes.
- [ ] Medi naive × flat e rodei a acurácia completa (0 divergências).
- [ ] Fiz o 💥 do `round4`.

---

## Passo 9 — int16 sem perda e pré-processamento
<a id="passo-9"></a>

🎯 **Objetivo:** metade da memória do `float`, distância em inteiros **exata**, e um arquivo binário que carrega em milissegundos em vez de segundos de parse de JSON.

📚 **Conceito:** todos os valores do dataset têm 4 casas decimais e ficam em [-1, 1]: multiplicados por 10.000, viram inteiros que cabem em `Short`, **sem perda nenhuma** (o carregador confere). A soma dos quadrados cabe em `Int`: só as dimensões 5 e 6 podem ser negativas, então o máximo é 2 × 20.000² + 12 × 10.000² = 2,0 × 10⁹ < 2³¹. Pré-processar (JSON → binário) no build da imagem tira o parse do startup. · Teoria [§3.2](../01_teoria.md#s3-2).

🛠️ **Implementação**

`dataset/Int16Dataset.kt`:

```kotlin
package dev.handson.fraudlab.dataset

import dev.handson.fraudlab.fraud.DIMS
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.READ
import java.nio.file.StandardOpenOption.TRUNCATE_EXISTING
import java.nio.file.StandardOpenOption.WRITE
import kotlin.math.abs

/** Fator da quantização: as referências têm 4 casas decimais, então v × 10.000 é inteiro (sem perda). */
const val SCALE = 10_000

/** Converte um valor do vetor (4 casas, em [-1, 1]) para o inteiro da escala. */
fun quantize(x: Double): Int = Math.round(x * SCALE).toInt()

/**
 * As referências em **int16 sem perda**: 14 × 2 bytes + 1 byte de rótulo = 29 bytes por vetor (≈ 87 MB para 3M),
 * metade do float e exato. A distância vira aritmética inteira: empates exatos, nada de arredondamento de ponto
 * flutuante. Cabe em `Int`: só as dimensões 5 e 6 podem ser negativas (-1), então a maior soma possível é
 * 2 × 20.000² + 12 × 10.000² = 2,0 × 10⁹ < 2³¹ − 1.
 */
class Int16Dataset(val size: Int, val vectors: ShortArray, val fraud: BooleanArray) {

  /** Grava no formato binário do lab: cabeçalho (magia, versão, n, dims) + vetores + rótulos, little-endian. */
  fun write(path: Path): Path {
    Files.createDirectories(path.toAbsolutePath().parent)
    FileChannel.open(path, CREATE, WRITE, TRUNCATE_EXISTING).use { ch ->
      val bytes = HEADER + size.toLong() * DIMS * 2 + size
      val buf = java.nio.ByteBuffer.allocate(bytes.toInt()).order(ByteOrder.LITTLE_ENDIAN)
      buf.putInt(MAGIC).putInt(VERSION).putInt(size).putInt(DIMS)
      buf.asShortBuffer().put(vectors)
      buf.position(HEADER + size * DIMS * 2)
      for (f in fraud) buf.put(if (f) 1 else 0)
      buf.flip()
      while (buf.hasRemaining()) ch.write(buf)
    }
    return path
  }

  companion object {
    const val FILE = "references.i16"
    private const val MAGIC = 0x464B4E4E // "FKNN"
    private const val VERSION = 1
    private const val HEADER = 16

    fun of(refs: List<Reference>): Int16Dataset = Int16Dataset(
      refs.size,
      ShortArray(refs.size * DIMS) { quantize(refs[it / DIMS].vector[it % DIMS]).toShort() },
      BooleanArray(refs.size) { refs[it].isFraud },
    )

    /** Do json.gz, conferindo que nenhum valor perde informação na conversão. */
    fun fromJson(path: Path, expected: Int = 3_000_000): Int16Dataset {
      var vectors = ShortArray(expected * DIMS)
      var fraud = BooleanArray(expected)
      val n = streamReferences(path) { i, v, isFraud ->
        if (i == fraud.size) {
          vectors = vectors.copyOf(vectors.size * 2)
          fraud = fraud.copyOf(fraud.size * 2)
        }
        for (d in 0 until DIMS) {
          val q = quantize(v[d])
          check(abs(v[d] * SCALE - q) < 1e-6) { "referência $i, dimensão $d: ${v[d]} tem mais de 4 casas" }
          vectors[i * DIMS + d] = q.toShort()
        }
        fraud[i] = isFraud
      }
      return Int16Dataset(n, vectors.copyOf(n * DIMS), fraud.copyOf(n))
    }

    /** Lê o binário: uma cópia de ~87 MB do arquivo para o heap, em milissegundos (sem parse). */
    fun read(path: Path): Int16Dataset = FileChannel.open(path, READ).use { ch ->
      val map = ch.map(FileChannel.MapMode.READ_ONLY, 0, ch.size()).order(ByteOrder.LITTLE_ENDIAN)
      check(map.getInt() == MAGIC && map.getInt() == VERSION) { "$path não é um ${FILE} desta versão" }
      val n = map.getInt()
      check(map.getInt() == DIMS)
      val vectors = ShortArray(n * DIMS)
      map.asShortBuffer().get(vectors)
      map.position(HEADER + n * DIMS * 2)
      val fraud = BooleanArray(n) { map.get() != 0.toByte() }
      Int16Dataset(n, vectors, fraud)
    }
  }
}
```

`knn/Int16Knn.kt`:

```kotlin
package dev.handson.fraudlab.knn

import dev.handson.fraudlab.dataset.Int16Dataset
import dev.handson.fraudlab.dataset.quantize
import dev.handson.fraudlab.fraud.DIMS
import dev.handson.fraudlab.instrument.Counters

/**
 * Força bruta sobre int16: mesmo laço do [FlatKnn], mas com inteiros exatos e metade dos bytes a ler da memória.
 * Tempo: O(N·d). Memória: ≈ 87 MB.
 */
class Int16Knn(private val data: Int16Dataset) : Knn {
  override val size: Int get() = data.size

  override fun nearest(query: DoubleArray, counters: Counters): IntArray {
    val q = IntArray(DIMS) { quantize(query[it]) }
    val v = data.vectors
    val top = TopK()
    var base = 0
    for (i in 0 until data.size) {
      var sum = 0
      for (d in 0 until DIMS) {
        val x = q[d] - v[base + d]
        sum += x * x
      }
      top.offer(sum.toDouble(), i)
      base += DIMS
    }
    counters.add(DISTANCES, data.size.toLong())
    return top.indices()
  }

  override fun isFraud(index: Int): Boolean = data.fraud[index]
}
```

`experiments/PreprocessExperiment.kt`:

```kotlin
package dev.handson.fraudlab.experiments

import dev.handson.fraudlab.instrument.formatBytes
import dev.handson.fraudlab.instrument.formatNanos
import dev.handson.fraudlab.knn.Engines
import dev.handson.fraudlab.knn.KnnVariant
import dev.handson.fraudlab.lab.Env
import dev.handson.fraudlab.lab.option
import dev.handson.fraudlab.rinha.RinhaFiles
import java.nio.file.Files

/** `lab preprocessar [--variantes int16,…]`: grava em data/ os arquivos que cada variante lê no startup. */
internal fun preprocess(env: Env) {
  val files = RinhaFiles.locate()
  val variants = (env.option("variantes") ?: "int16").split(",").map { KnnVariant.of(it.trim()) }
  for (v in variants) {
    val start = System.nanoTime()
    val path = Engines.prepare(v, files)
    if (path == null) {
      env.out.println("${v.id}: nada a pré-processar (lê o json.gz)")
      continue
    }
    env.out.println("${v.id}: ${path} (${formatBytes(Files.size(path))}) em ${formatNanos(System.nanoTime() - start)}")
  }
}
```

Registre `::preprocess` em `"preprocessar"`. `Engines` ganha o ramo `INT16` e a função `prepare`:

<details><summary><code>knn/Engines.kt</code> (passo 9)</summary>

`knn/Engines.kt`:

```kotlin
package dev.handson.fraudlab.knn

import dev.handson.fraudlab.dataset.FlatDataset
import dev.handson.fraudlab.dataset.Int16Dataset
import dev.handson.fraudlab.dataset.JsonReferences
import dev.handson.fraudlab.fraud.FraudDetector
import dev.handson.fraudlab.fraud.MccRisk
import dev.handson.fraudlab.fraud.Normalization
import dev.handson.fraudlab.fraud.Vectorizer
import dev.handson.fraudlab.lab.pending
import dev.handson.fraudlab.rinha.RinhaFiles
import java.nio.file.Path

/** Monta a busca de cada variante a partir dos arquivos. É o único lugar que conhece todas. */
object Engines {
  fun load(variant: KnnVariant, files: RinhaFiles): Knn = when (variant) {
    KnnVariant.NAIVE -> NaiveKnn(JsonReferences.load(files.references))
    KnnVariant.FLAT -> FlatKnn(FlatDataset.load(files.references))
    KnnVariant.INT16 -> Int16Knn(Int16Dataset.read(files.data(Int16Dataset.FILE)))
    else -> pending(variant.step)
  }

  /** Pré-processamento (`lab preprocessar`, no build da imagem): grava o que a variante lê no startup. */
  fun prepare(variant: KnnVariant, files: RinhaFiles): Path? = when (variant) {
    KnnVariant.INT16 -> Int16Dataset.fromJson(files.references).write(files.data(Int16Dataset.FILE))
    else -> null
  }

  fun vectorizer(files: RinhaFiles): Vectorizer =
    Vectorizer(Normalization.load(files.normalization), MccRisk.load(files.mccRisk))

  fun detector(variant: KnnVariant, files: RinhaFiles): FraudDetector =
    FraudDetector(vectorizer(files), load(variant, files))
}
```

</details>

`knn/Int16KnnTest.kt` (teste):

```kotlin
package dev.handson.fraudlab.knn

import dev.handson.fraudlab.dataset.Int16Dataset
import dev.handson.fraudlab.instrument.Rng
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class Int16KnnTest {
  @Test
  fun agreesWithTheOracle() = assertSameAsOracle(seed = 9, cases = 500) { Int16Knn(Int16Dataset.of(it)) }

  @Test
  fun binaryFileRoundTrips() {
    val original = Int16Dataset.of(randomReferences(Rng(9), 1000))
    val file = Files.createTempFile("refs", ".i16")
    try {
      val back = Int16Dataset.read(original.write(file))
      assertEquals(original.size, back.size)
      assertContentEquals(original.vectors, back.vectors)
      assertContentEquals(original.fraud, back.fraud)
    } finally {
      Files.deleteIfExists(file)
    }
  }
}
```

<details><summary><code>knn/RealData.kt</code> e <code>knn/DocExamplesTest.kt</code> (passo 9: <code>int16FindsTheSameNeighbors</code>)</summary>

`knn/RealData.kt` (teste):

```kotlin
package dev.handson.fraudlab.knn

import dev.handson.fraudlab.dataset.FlatDataset
import dev.handson.fraudlab.dataset.Int16Dataset
import dev.handson.fraudlab.dataset.JsonReferences
import dev.handson.fraudlab.rinha.RinhaFiles

/** O dataset real, carregado uma vez por JVM de teste (os testes que usam as 3M referências compartilham). */
object RealData {
  val files: RinhaFiles = RinhaFiles.locate()
  val references by lazy { JsonReferences.load(files.references) }
  val vectorizer by lazy { Engines.vectorizer(files) }
  val flat by lazy { FlatDataset.load(files.references) }
  val int16 by lazy { Int16Dataset.fromJson(files.references) }
}
```

`knn/DocExamplesTest.kt` (teste):

```kotlin
package dev.handson.fraudlab.knn

import dev.handson.fraudlab.fraud.Transaction
import dev.handson.fraudlab.rinha.json
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import tools.jackson.module.kotlin.readValue

/**
 * Os dois fluxos completos de docs/br/REGRAS_DE_DETECCAO.md, contra as 3M referências reais.
 * A decisão bate com a documentação (0 e 5 fraudes), mas as distâncias impressas lá (0.0340…, 0.2315…) não são as do
 * `references.json.gz` atual: os valores abaixo foram conferidos com um oráculo independente em Python.
 */
class DocExamplesTest {
  private val legit = """{"id":"tx-1329056812",
    "transaction":{"amount":41.12,"installments":2,"requested_at":"2026-03-11T18:45:53Z"},
    "customer":{"avg_amount":82.24,"tx_count_24h":3,"known_merchants":["MERC-003","MERC-016"]},
    "merchant":{"id":"MERC-016","mcc":"5411","avg_amount":60.25},
    "terminal":{"is_online":false,"card_present":true,"km_from_home":29.23},"last_transaction":null}"""
  private val fraud = """{"id":"tx-3330991687",
    "transaction":{"amount":9505.97,"installments":10,"requested_at":"2026-03-14T05:15:12Z"},
    "customer":{"avg_amount":81.28,"tx_count_24h":20,"known_merchants":["MERC-008","MERC-007","MERC-005"]},
    "merchant":{"id":"MERC-068","mcc":"7802","avg_amount":54.86},
    "terminal":{"is_online":false,"card_present":true,"km_from_home":952.27},"last_transaction":null}"""

  private fun check(knn: Knn, payload: String, indices: IntArray, distances: List<Double>, frauds: Int) {
    val query = RealData.vectorizer.vectorize(json.readValue<Transaction>(payload))
    val nearest = knn.nearest(query)
    assertContentEquals(indices, nearest)
    val refs = RealData.references
    assertEquals(distances, nearest.map { Math.round(sqrt(squaredDistance(query, refs[it].vector)) * 10_000) / 10_000.0 })
    assertEquals(frauds, nearest.count { knn.isFraud(it) })
  }

  @Test
  fun naiveFindsTheNeighborsOfTheDocs() {
    val knn = NaiveKnn(RealData.references)
    check(knn, legit, LEGIT_NEIGHBORS, listOf(0.0058, 0.0067, 0.0114, 0.0147, 0.0154), frauds = 0)
    check(knn, fraud, FRAUD_NEIGHBORS, listOf(0.0498, 0.0971, 0.1145, 0.1226, 0.1377), frauds = 5)
  }

  @Test
  fun flatFindsTheSameNeighbors() {
    val knn = FlatKnn(RealData.flat)
    check(knn, legit, LEGIT_NEIGHBORS, listOf(0.0058, 0.0067, 0.0114, 0.0147, 0.0154), frauds = 0)
    check(knn, fraud, FRAUD_NEIGHBORS, listOf(0.0498, 0.0971, 0.1145, 0.1226, 0.1377), frauds = 5)
  }

  @Test
  fun int16FindsTheSameNeighbors() {
    val knn = Int16Knn(RealData.int16)
    check(knn, legit, LEGIT_NEIGHBORS, listOf(0.0058, 0.0067, 0.0114, 0.0147, 0.0154), frauds = 0)
    check(knn, fraud, FRAUD_NEIGHBORS, listOf(0.0498, 0.0971, 0.1145, 0.1226, 0.1377), frauds = 5)
  }
}

val LEGIT_NEIGHBORS = intArrayOf(2120963, 1028864, 570415, 452589, 2728265)
val FRAUD_NEIGHBORS = intArrayOf(687501, 731246, 2430750, 1350975, 2641800)
```

</details>

A imagem passa a levar os binários de `data/` (e não mais o `json.gz`):

`api/Dockerfile`:

```
# syntax=docker/dockerfile:1
# A imagem da API. O jar vem pronto (`make images` roda ./gradlew :api:bootJar antes), os binários de data/
# também (`make data`), e os JSONs de normalização entram pelo contexto adicional "rinha" (docker-compose.yml).
# Sem o references.json.gz: as variantes naive e flat não rodam nesta imagem (e nem caberiam na memória).
FROM eclipse-temurin:25.0.5.1_2-jre-alpine
WORKDIR /app
ENV RINHA_DIR=/rinha FRAUDLAB_DATA=/data
COPY --from=rinha resources/normalization.json resources/mcc_risk.json /rinha/resources/
COPY data/ /data/
COPY api/build/libs/api.jar app.jar
EXPOSE 9999
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar app.jar"]
```

✅ **Como verificar**
- `./gradlew :core:test` → 38 verdes.
- `make data` 🔬: `data/references.i16`, 83,0 MB, em 1,36 s.
- `make bench EXP=bench ARGS="--variantes flat,int16 --consultas 200"` 🔬: flat carga 1,36 s, heap 163 MB, mediana 8,4 ms; **int16 carga 30 ms**, heap 83 MB, mediana 10,1 ms. No M5, o int16 é ~20% mais lento por consulta (a conversão `Short`→`Int` no laço), mas é exato, ocupa metade e sobe 45× mais rápido.
- `make bench EXP=acuracia ARGS="--variante int16"` 🔬: 54.100 entradas, 0 divergências.

💥 **Quebre de propósito**
1. Suba o int16 no ambiente da Rinha: `make data && VARIANT=int16 make up`.
2. Resultado real 🔬: `OutOfMemoryError: Java heap space` no log e o processo cai. Os dados são 83 MB e o contêiner tem 160 MB… então onde está o heap?
3. Investigue como no 🔬: `docker run --rm -m 160m --cpus 0.45 --entrypoint java fraudlab-api:dev -XX:MaxRAMPercentage=75 -XX:+PrintFlagsFinal -version | grep -E 'MaxHeapSize|UseSerialGC|MaxNewSize'` → `MaxHeapSize = 83886080` (80 MiB), `UseSerialGC = true`, `MaxNewSize ≈ 27 MB`. Com pouca memória, a JVM usa o **`MinRAMPercentage`** (50%) como teto do heap e ignora o `MaxRAMPercentage`. E com SerialGC a geração velha tem ~2/3 do heap (~53 MB): um único array de 83 MB não cabe.
4. Mesmo com `-Xmx120m -Xmn12m`, o contêiner é `OOMKilled`. Medindo com NMT num contêiner de 400 MB (`-XX:NativeMemoryTracking=summary -XX:+UnlockDiagnosticVMOptions -XX:+PrintNMTStatistics`) 🔬: heap 119 MB + metaspace 35 + CDS 13 + code cache 12 + símbolos 9 + arenas 7,5 + classes 6 → **~89 MB fora do heap**. Com 160 MB, sobram ~70 MB de heap para 83 MB de dados. `make down`. A saída vem no passo 13.

🎤 **Pergunta de entrevista:** "Quantizar para int16 perde informação? Prove." → [Q11](../02_perguntas_e_respostas.md#q11). "Por que `-XX:MaxRAMPercentage=75` não deu 75%?" → [Q10](../02_perguntas_e_respostas.md#q10). "Pré-processar no build ou no startup?" → [Q12](../02_perguntas_e_respostas.md#q12).

☑️ **Checklist do passo 9**
- [ ] Criei `Int16Dataset.kt`, `Int16Knn.kt`, `PreprocessExperiment.kt` e o teste; atualizei `Engines`, `RealData`, `DocExamplesTest` e o `Dockerfile`.
- [ ] 38 testes verdes; acurácia completa com 0 divergências.
- [ ] Vi o `MaxHeapSize` real com `PrintFlagsFinal` e sei explicar o `MinRAMPercentage`.

---

## Passo 10 — Poda por partição
<a id="passo-10"></a>

🎯 **Objetivo:** a primeira busca exata que **não** olha todas as referências, usando a estrutura do próprio dado.

📚 **Conceito:** 5 dimensões são discretas (sem última transação, online, cartão presente, comerciante desconhecido, risco do MCC) e dividem as referências em ~120 partições. Para cada partição guarda-se a caixa (mínimo e máximo por dimensão); a distância da consulta até a caixa é um **limite inferior** da distância a qualquer vetor dela. Partições cuja caixa já está mais longe que o 5º vizinho são puladas inteiras. Dentro da varredura, o *early abandon* para a soma assim que ela passa do 5º. · Teoria [§3.3](../01_teoria.md#s3-3).

🛠️ **Implementação**

`knn/PartitionedKnn.kt`:

```kotlin
package dev.handson.fraudlab.knn

import dev.handson.fraudlab.dataset.Int16Dataset
import dev.handson.fraudlab.dataset.SCALE
import dev.handson.fraudlab.dataset.quantize
import dev.handson.fraudlab.fraud.DIMS
import dev.handson.fraudlab.instrument.Counters

/** Nome do contador de partições varridas por consulta. */
const val BUCKETS = "buckets"

/** Nome do contador de vetores abandonados na metade (a soma parcial já passou do k-ésimo). */
const val ABANDONED = "abandoned"

/**
 * Busca exata com **poda por partição**. As dimensões discretas (sem última transação, online, cartão presente,
 * comerciante desconhecido, risco do MCC) separam as referências em ~120 partições; cada uma guarda a sua caixa
 * (mínimo e máximo de cada dimensão). A distância da consulta até a caixa é um **limite inferior** da distância
 * a qualquer vetor dela: partições cuja caixa já está mais longe que o k-ésimo vizinho são puladas inteiras.
 *
 * Exata: só pula o que comprovadamente não entra. Para o desempate continuar certo, a poda é `>` (estrito) e a
 * ordem do [TopK] inclui o índice: as partições são varridas fora da ordem original.
 */
class PartitionedKnn private constructor(
  private val vectors: ShortArray, // permutados: as partições ficam contíguas
  private val ids: IntArray, // posição permutada → índice original
  private val fraud: BooleanArray, // pelo índice original
  private val starts: IntArray, // partição b = [starts[b], starts[b + 1])
  private val lo: IntArray, // lo[b * DIMS + d]: mínimo da dimensão d na partição b
  private val hi: IntArray,
) : Knn {
  override val size: Int get() = ids.size
  val partitions: Int get() = starts.size - 1

  override fun nearest(query: DoubleArray, counters: Counters): IntArray {
    val q = IntArray(DIMS) { quantize(query[it]) }
    val n = partitions
    val bound = LongArray(n) // (limite << 32) | partição: ordenar os longs ordena pelo limite
    for (b in 0 until n) bound[b] = (boxDistance(q, b).toLong() shl 32) or b.toLong()
    bound.sort()

    val top = TopK()
    val v = vectors
    var visited = 0L
    var scanned = 0L
    var abandoned = 0L
    for (entry in bound) {
      if ((entry ushr 32).toDouble() > top.worst) break // ordenado: as seguintes estão ainda mais longe
      val b = (entry and 0xFFFF_FFFFL).toInt()
      visited++
      for (p in starts[b] until starts[b + 1]) {
        val base = p * DIMS
        var sum = 0
        for (d in 0 until HALF) {
          val x = q[d] - v[base + d]
          sum += x * x
        }
        if (sum > top.worst) { // a soma só cresce: este já não entra
          abandoned++
          continue
        }
        for (d in HALF until DIMS) {
          val x = q[d] - v[base + d]
          sum += x * x
        }
        top.offer(sum.toDouble(), ids[p])
      }
      scanned += starts[b + 1] - starts[b]
    }
    counters.add(DISTANCES, scanned)
    counters.add(BUCKETS, visited)
    counters.add(ABANDONED, abandoned)
    return top.indices()
  }

  /** Distância (ao quadrado) da consulta até a caixa da partição: 0 nas dimensões em que a consulta está dentro. */
  private fun boxDistance(q: IntArray, b: Int): Int {
    var sum = 0
    for (d in 0 until DIMS) {
      val x = q[d]
      val l = lo[b * DIMS + d]
      val h = hi[b * DIMS + d]
      val gap = if (x < l) l - x else if (x > h) x - h else 0
      sum += gap * gap
    }
    return sum
  }

  override fun isFraud(index: Int): Boolean = fraud[index]

  companion object {
    private const val HALF = DIMS / 2
    private const val NO_LAST = -SCALE

    /** A chave da partição: as dimensões discretas do vetor (vetores com a mesma chave caem juntos). */
    private fun key(v: ShortArray, base: Int): Long {
      var k = if (v[base + 5].toInt() == NO_LAST) 1L else 0L
      for (d in 9..12) k = k * 65_536 + (v[base + d].toInt() and 0xFFFF)
      return k
    }

    /** O(N): conta por partição, acumula e espalha (*counting sort* estável). */
    fun build(data: Int16Dataset): PartitionedKnn {
      val n = data.size
      val src = data.vectors
      val bucketOf = IntArray(n)
      val byKey = HashMap<Long, Int>()
      for (i in 0 until n) bucketOf[i] = byKey.getOrPut(key(src, i * DIMS)) { byKey.size }
      val nb = byKey.size

      val starts = IntArray(nb + 1)
      for (b in bucketOf) starts[b + 1]++
      for (b in 0 until nb) starts[b + 1] += starts[b]

      val next = starts.copyOf(nb)
      val vectors = ShortArray(n * DIMS)
      val ids = IntArray(n)
      val lo = IntArray(nb * DIMS) { Int.MAX_VALUE }
      val hi = IntArray(nb * DIMS) { Int.MIN_VALUE }
      for (i in 0 until n) {
        val b = bucketOf[i]
        val p = next[b]++
        ids[p] = i
        System.arraycopy(src, i * DIMS, vectors, p * DIMS, DIMS)
        for (d in 0 until DIMS) {
          val x = src[i * DIMS + d].toInt()
          if (x < lo[b * DIMS + d]) lo[b * DIMS + d] = x
          if (x > hi[b * DIMS + d]) hi[b * DIMS + d] = x
        }
      }
      return PartitionedKnn(vectors, ids, data.fraud, starts, lo, hi)
    }
  }
}
```

`Int16Dataset` ganha `prefix(n)` (para medir crescimento), `Engines` ganha `build(variant, data)` e o ramo `PARTITION`:

<details><summary><code>dataset/Int16Dataset.kt</code> e <code>knn/Engines.kt</code> (passo 10)</summary>

`dataset/Int16Dataset.kt`:

```kotlin
package dev.handson.fraudlab.dataset

import dev.handson.fraudlab.fraud.DIMS
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.READ
import java.nio.file.StandardOpenOption.TRUNCATE_EXISTING
import java.nio.file.StandardOpenOption.WRITE
import kotlin.math.abs

/** Fator da quantização: as referências têm 4 casas decimais, então v × 10.000 é inteiro (sem perda). */
const val SCALE = 10_000

/** Converte um valor do vetor (4 casas, em [-1, 1]) para o inteiro da escala. */
fun quantize(x: Double): Int = Math.round(x * SCALE).toInt()

/**
 * As referências em **int16 sem perda**: 14 × 2 bytes + 1 byte de rótulo = 29 bytes por vetor (≈ 87 MB para 3M),
 * metade do float e exato. A distância vira aritmética inteira: empates exatos, nada de arredondamento de ponto
 * flutuante. Cabe em `Int`: só as dimensões 5 e 6 podem ser negativas (-1), então a maior soma possível é
 * 2 × 20.000² + 12 × 10.000² = 2,0 × 10⁹ < 2³¹ − 1.
 */
class Int16Dataset(val size: Int, val vectors: ShortArray, val fraud: BooleanArray) {

  /** As primeiras [n] referências (para medir como o custo cresce com N). */
  fun prefix(n: Int): Int16Dataset =
    if (n >= size) this else Int16Dataset(n, vectors.copyOf(n * DIMS), fraud.copyOf(n))

  /** Grava no formato binário do lab: cabeçalho (magia, versão, n, dims) + vetores + rótulos, little-endian. */
  fun write(path: Path): Path {
    Files.createDirectories(path.toAbsolutePath().parent)
    FileChannel.open(path, CREATE, WRITE, TRUNCATE_EXISTING).use { ch ->
      val bytes = HEADER + size.toLong() * DIMS * 2 + size
      val buf = java.nio.ByteBuffer.allocate(bytes.toInt()).order(ByteOrder.LITTLE_ENDIAN)
      buf.putInt(MAGIC).putInt(VERSION).putInt(size).putInt(DIMS)
      buf.asShortBuffer().put(vectors)
      buf.position(HEADER + size * DIMS * 2)
      for (f in fraud) buf.put(if (f) 1 else 0)
      buf.flip()
      while (buf.hasRemaining()) ch.write(buf)
    }
    return path
  }

  companion object {
    const val FILE = "references.i16"
    private const val MAGIC = 0x464B4E4E // "FKNN"
    private const val VERSION = 1
    private const val HEADER = 16

    fun of(refs: List<Reference>): Int16Dataset = Int16Dataset(
      refs.size,
      ShortArray(refs.size * DIMS) { quantize(refs[it / DIMS].vector[it % DIMS]).toShort() },
      BooleanArray(refs.size) { refs[it].isFraud },
    )

    /** Do json.gz, conferindo que nenhum valor perde informação na conversão. */
    fun fromJson(path: Path, expected: Int = 3_000_000): Int16Dataset {
      var vectors = ShortArray(expected * DIMS)
      var fraud = BooleanArray(expected)
      val n = streamReferences(path) { i, v, isFraud ->
        if (i == fraud.size) {
          vectors = vectors.copyOf(vectors.size * 2)
          fraud = fraud.copyOf(fraud.size * 2)
        }
        for (d in 0 until DIMS) {
          val q = quantize(v[d])
          check(abs(v[d] * SCALE - q) < 1e-6) { "referência $i, dimensão $d: ${v[d]} tem mais de 4 casas" }
          vectors[i * DIMS + d] = q.toShort()
        }
        fraud[i] = isFraud
      }
      return Int16Dataset(n, vectors.copyOf(n * DIMS), fraud.copyOf(n))
    }

    /** Lê o binário: uma cópia de ~87 MB do arquivo para o heap, em milissegundos (sem parse). */
    fun read(path: Path): Int16Dataset = FileChannel.open(path, READ).use { ch ->
      val map = ch.map(FileChannel.MapMode.READ_ONLY, 0, ch.size()).order(ByteOrder.LITTLE_ENDIAN)
      check(map.getInt() == MAGIC && map.getInt() == VERSION) { "$path não é um ${FILE} desta versão" }
      val n = map.getInt()
      check(map.getInt() == DIMS)
      val vectors = ShortArray(n * DIMS)
      map.asShortBuffer().get(vectors)
      map.position(HEADER + n * DIMS * 2)
      val fraud = BooleanArray(n) { map.get() != 0.toByte() }
      Int16Dataset(n, vectors, fraud)
    }
  }
}
```

`knn/Engines.kt`:

```kotlin
package dev.handson.fraudlab.knn

import dev.handson.fraudlab.dataset.FlatDataset
import dev.handson.fraudlab.dataset.Int16Dataset
import dev.handson.fraudlab.dataset.JsonReferences
import dev.handson.fraudlab.fraud.FraudDetector
import dev.handson.fraudlab.fraud.MccRisk
import dev.handson.fraudlab.fraud.Normalization
import dev.handson.fraudlab.fraud.Vectorizer
import dev.handson.fraudlab.lab.pending
import dev.handson.fraudlab.rinha.RinhaFiles
import java.nio.file.Path

/** Monta a busca de cada variante a partir dos arquivos. É o único lugar que conhece todas. */
object Engines {
  fun load(variant: KnnVariant, files: RinhaFiles): Knn = when (variant) {
    KnnVariant.NAIVE -> NaiveKnn(JsonReferences.load(files.references))
    KnnVariant.FLAT -> FlatKnn(FlatDataset.load(files.references))
    else -> build(variant, Int16Dataset.read(files.data(Int16Dataset.FILE)))
  }

  /** Monta a variante sobre referências já em int16 (o `crescimento` usa com recortes do dataset). */
  fun build(variant: KnnVariant, data: Int16Dataset): Knn = when (variant) {
    KnnVariant.INT16 -> Int16Knn(data)
    KnnVariant.PARTITION -> PartitionedKnn.build(data)
    else -> pending(variant.step)
  }

  /** Pré-processamento (`lab preprocessar`, no build da imagem): grava o que a variante lê no startup. */
  fun prepare(variant: KnnVariant, files: RinhaFiles): Path? = when (variant) {
    KnnVariant.INT16 -> Int16Dataset.fromJson(files.references).write(files.data(Int16Dataset.FILE))
    else -> null
  }

  fun vectorizer(files: RinhaFiles): Vectorizer =
    Vectorizer(Normalization.load(files.normalization), MccRisk.load(files.mccRisk))

  fun detector(variant: KnnVariant, files: RinhaFiles): FraudDetector =
    FraudDetector(vectorizer(files), load(variant, files))
}
```

</details>

`experiments/GrowthExperiment.kt`:

```kotlin
package dev.handson.fraudlab.experiments

import dev.handson.fraudlab.dataset.Int16Dataset
import dev.handson.fraudlab.instrument.Counters
import dev.handson.fraudlab.instrument.formatNanos
import dev.handson.fraudlab.knn.DISTANCES
import dev.handson.fraudlab.knn.Engines
import dev.handson.fraudlab.knn.KnnVariant
import dev.handson.fraudlab.lab.Env
import dev.handson.fraudlab.lab.intOption
import dev.handson.fraudlab.lab.option
import dev.handson.fraudlab.rinha.RinhaFiles
import dev.handson.fraudlab.rinha.TestData
import java.util.Locale

/**
 * `lab crescimento [--variantes int16,partition] [--tamanhos 100000,…] [--consultas N]`: como o custo por consulta
 * cresce com o número de referências. Força bruta cresce linear (N × 10 → custo × 10); um índice que poda bem, menos.
 */
internal fun growth(env: Env) {
  val files = RinhaFiles.locate()
  val variants = (env.option("variantes") ?: "int16,partition").split(",").map { KnnVariant.of(it.trim()) }
  val sizes = (env.option("tamanhos") ?: "30000,100000,300000,1000000,3000000").split(",").map { it.trim().toInt() }
  val n = env.intOption("consultas", 200)
  val vectorizer = Engines.vectorizer(files)
  val queries = TestData.load(files.testData).entries.take(n).map { vectorizer.vectorize(it.request) }
  val all = Int16Dataset.read(files.data(Int16Dataset.FILE))

  env.out.println(String.format(Locale.ROOT, "%-10s %10s %12s %14s %10s", "variante", "N", "mediana", "dist/consulta", "% de N"))
  for (v in variants) {
    for (size in sizes) {
      val knn = Engines.build(v, all.prefix(size))
      for (q in queries.take(20)) knn.nearest(q) // aquecimento
      val c = Counters()
      val times = LongArray(n)
      for (i in 0 until n) {
        val t0 = System.nanoTime()
        knn.nearest(queries[i], c)
        times[i] = System.nanoTime() - t0
      }
      times.sort()
      val perQuery = c[DISTANCES] / n
      env.out.println(
        String.format(
          Locale.ROOT, "%-10s %10d %12s %14d %9.2f%%",
          v.id, knn.size, formatNanos(times[n / 2]), perQuery, 100.0 * perQuery / knn.size,
        ),
      )
    }
  }
}
```

Registre `::growth` em `"crescimento"`.

`knn/PartitionedKnnTest.kt` (teste):

```kotlin
package dev.handson.fraudlab.knn

import dev.handson.fraudlab.dataset.Int16Dataset
import kotlin.test.Test

class PartitionedKnnTest {
  @Test
  fun agreesWithTheOracle() = assertSameAsOracle(seed = 10, cases = 500) { PartitionedKnn.build(Int16Dataset.of(it)) }
}
```

<details><summary><code>knn/DocExamplesTest.kt</code> (passo 10: <code>partitionFindsTheSameNeighbors</code>)</summary>

`knn/DocExamplesTest.kt` (teste):

```kotlin
package dev.handson.fraudlab.knn

import dev.handson.fraudlab.fraud.Transaction
import dev.handson.fraudlab.rinha.json
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import tools.jackson.module.kotlin.readValue

/**
 * Os dois fluxos completos de docs/br/REGRAS_DE_DETECCAO.md, contra as 3M referências reais.
 * A decisão bate com a documentação (0 e 5 fraudes), mas as distâncias impressas lá (0.0340…, 0.2315…) não são as do
 * `references.json.gz` atual: os valores abaixo foram conferidos com um oráculo independente em Python.
 */
class DocExamplesTest {
  private val legit = """{"id":"tx-1329056812",
    "transaction":{"amount":41.12,"installments":2,"requested_at":"2026-03-11T18:45:53Z"},
    "customer":{"avg_amount":82.24,"tx_count_24h":3,"known_merchants":["MERC-003","MERC-016"]},
    "merchant":{"id":"MERC-016","mcc":"5411","avg_amount":60.25},
    "terminal":{"is_online":false,"card_present":true,"km_from_home":29.23},"last_transaction":null}"""
  private val fraud = """{"id":"tx-3330991687",
    "transaction":{"amount":9505.97,"installments":10,"requested_at":"2026-03-14T05:15:12Z"},
    "customer":{"avg_amount":81.28,"tx_count_24h":20,"known_merchants":["MERC-008","MERC-007","MERC-005"]},
    "merchant":{"id":"MERC-068","mcc":"7802","avg_amount":54.86},
    "terminal":{"is_online":false,"card_present":true,"km_from_home":952.27},"last_transaction":null}"""

  private fun check(knn: Knn, payload: String, indices: IntArray, distances: List<Double>, frauds: Int) {
    val query = RealData.vectorizer.vectorize(json.readValue<Transaction>(payload))
    val nearest = knn.nearest(query)
    assertContentEquals(indices, nearest)
    val refs = RealData.references
    assertEquals(distances, nearest.map { Math.round(sqrt(squaredDistance(query, refs[it].vector)) * 10_000) / 10_000.0 })
    assertEquals(frauds, nearest.count { knn.isFraud(it) })
  }

  @Test
  fun naiveFindsTheNeighborsOfTheDocs() {
    val knn = NaiveKnn(RealData.references)
    check(knn, legit, LEGIT_NEIGHBORS, listOf(0.0058, 0.0067, 0.0114, 0.0147, 0.0154), frauds = 0)
    check(knn, fraud, FRAUD_NEIGHBORS, listOf(0.0498, 0.0971, 0.1145, 0.1226, 0.1377), frauds = 5)
  }

  @Test
  fun flatFindsTheSameNeighbors() {
    val knn = FlatKnn(RealData.flat)
    check(knn, legit, LEGIT_NEIGHBORS, listOf(0.0058, 0.0067, 0.0114, 0.0147, 0.0154), frauds = 0)
    check(knn, fraud, FRAUD_NEIGHBORS, listOf(0.0498, 0.0971, 0.1145, 0.1226, 0.1377), frauds = 5)
  }

  @Test
  fun partitionFindsTheSameNeighbors() {
    val knn = PartitionedKnn.build(RealData.int16)
    check(knn, legit, LEGIT_NEIGHBORS, listOf(0.0058, 0.0067, 0.0114, 0.0147, 0.0154), frauds = 0)
    check(knn, fraud, FRAUD_NEIGHBORS, listOf(0.0498, 0.0971, 0.1145, 0.1226, 0.1377), frauds = 5)
  }

  @Test
  fun int16FindsTheSameNeighbors() {
    val knn = Int16Knn(RealData.int16)
    check(knn, legit, LEGIT_NEIGHBORS, listOf(0.0058, 0.0067, 0.0114, 0.0147, 0.0154), frauds = 0)
    check(knn, fraud, FRAUD_NEIGHBORS, listOf(0.0498, 0.0971, 0.1145, 0.1226, 0.1377), frauds = 5)
  }
}

val LEGIT_NEIGHBORS = intArrayOf(2120963, 1028864, 570415, 452589, 2728265)
val FRAUD_NEIGHBORS = intArrayOf(687501, 731246, 2430750, 1350975, 2641800)
```

</details>

✅ **Como verificar**
- `./gradlew :core:test` → 40 verdes.
- `make bench EXP=bench ARGS="--variantes int16,partition --consultas 300"` 🔬: partition com mediana **469 µs** (int16: 10,1 ms) e 399.556 distâncias por consulta (13% de N).
- `make bench EXP=crescimento` 🔬:

  | N | int16 | partition | % de N visitado |
  |---|---|---|---|
  | 30.000 | 101 µs | 78 µs | 21,8% |
  | 300.000 | 1,01 ms | 124 µs | 18,9% |
  | 3.000.000 | 10,1 ms | 606 µs | 13,3% |

  A força bruta cresce linear; a partição cresce mais devagar, mas ainda cresce (cada partição grande é varrida inteira).
- `make bench EXP=acuracia ARGS="--variante partition"` 🔬: 0 divergências, 130 µs por consulta com 10 threads.

💥 **Quebre de propósito**
1. Em `TopK.kt`, tire o índice da ordem: `accepts` vira só `d < dist[k - 1]` e o laço de inserção, `while (j > 0 && dist[j - 1] > d)`.
2. Rode `./gradlew :core:test`.
3. Resultado real 🔬: `TopKTest` falha (`Expected <[0, 1, 2, 3, 4]>, actual <[9, 8, 7, 6, 5]>`) e o `PartitionedKnnTest` também: `propriedade falhou no caso 140 (seed=10)`. O `FlatKnnTest` **continua verde**: ele varre em ordem, então "o primeiro que chega fica" coincide com "o menor índice vence". Na acurácia real: `≠ tx-3853582248: fraud_score 0.8, gabarito 0.6`.
4. Por que: a partição visita as referências fora da ordem original; sem o índice na comparação, o vencedor de um empate passa a depender da ordem de visita. Desfaça.

🎤 **Pergunta de entrevista:** "Como podar a busca sem perder exatidão?" → [Q13](../02_perguntas_e_respostas.md#q13).

☑️ **Checklist do passo 10**
- [ ] Criei `PartitionedKnn.kt`, `GrowthExperiment.kt` e o teste; atualizei `Int16Dataset`, `Engines` e `DocExamplesTest`.
- [ ] 40 testes verdes.
- [ ] Rodei o `crescimento` e sei explicar por que a partição ainda cresce com N.
- [ ] Fiz o 💥 do desempate e entendi por que o `FlatKnnTest` não pegou.

---

## Passo 11 — KD-tree exata
<a id="passo-11"></a>

🎯 **Objetivo:** uma árvore que divide o espaço pela mediana e poda geometricamente: a busca exata que torna a Rinha viável.

📚 **Conceito:** cada nó corta os seus vetores ao meio na dimensão de maior amplitude; as folhas (32 vetores) ficam contíguas. A busca desce pelo lado da consulta e só visita o outro lado se a caixa dele ainda pode ter alguém tão perto quanto o 5º. O limite é **incremental** (Arya e Mount): soma os afastamentos de todas as dimensões cortadas no caminho, não só do último corte. Em 14 dimensões a KD-tree costuma degradar, mas aqui a dimensão intrínseca é baixa (dimensões discretas, muitas binárias) e ela funciona muito bem. · Teoria [§3.4](../01_teoria.md#s3-4).

🛠️ **Implementação**

`knn/KdTreeKnn.kt`:

```kotlin
package dev.handson.fraudlab.knn

import dev.handson.fraudlab.dataset.Int16Dataset
import dev.handson.fraudlab.dataset.quantize
import dev.handson.fraudlab.fraud.DIMS
import dev.handson.fraudlab.instrument.Counters
import dev.handson.fraudlab.instrument.Tracer

/** Nome do contador de nós da árvore visitados por consulta. */
const val NODES = "nodes"

/**
 * **KD-tree exata**. Cada nó divide os seus vetores ao meio pela mediana da dimensão de maior amplitude; as folhas
 * (até [leafSize] vetores) ficam contíguas na memória. A árvore é implícita (filhos de i em 2i+1 e 2i+2): sem
 * ponteiros, só dois arrays pequenos.
 *
 * Busca: desce primeiro pelo lado da consulta e só visita o outro lado se a caixa dele ainda pode ter alguém tão
 * perto quanto o k-ésimo. O limite inferior é incremental (Arya e Mount): a soma dos afastamentos da consulta nas
 * dimensões já cortadas no caminho, mais justa que olhar só o último corte. A poda é `>` estrito: com `>=`, um
 * vizinho empatado de índice menor do outro lado se perde.
 */
class KdTreeKnn private constructor(
  private val vectors: ShortArray, // na ordem das folhas
  private val ids: IntArray, // posição → índice original
  private val fraud: BooleanArray,
  private val splitDim: ByteArray, // por nó; -1 = folha
  private val splitValue: ShortArray,
  private val leafSize: Int,
) : Knn {
  override val size: Int get() = ids.size

  override fun nearest(query: DoubleArray, counters: Counters): IntArray = nearest(query, counters, Tracer.OFF)

  fun nearest(query: DoubleArray, counters: Counters, tracer: Tracer): IntArray {
    val search = Search(IntArray(DIMS) { quantize(query[it]) }, tracer)
    search.visit(0, 0, size, 0, 0)
    counters.add(DISTANCES, search.scanned)
    counters.add(NODES, search.nodes)
    return search.top.indices()
  }

  override fun isFraud(index: Int): Boolean = fraud[index]

  private inner class Search(val q: IntArray, val tracer: Tracer) {
    val top = TopK()
    val offset = IntArray(DIMS) // afastamento da consulta até a caixa do nó atual, por dimensão
    var scanned = 0L
    var nodes = 0L

    /** [bound]: soma dos quadrados de [offset] = distância da consulta até a caixa deste nó. */
    fun visit(node: Int, lo: Int, hi: Int, bound: Int, depth: Int) {
      nodes++
      val d = splitDim[node].toInt()
      if (d < 0) {
        tracer.event(depth) { "folha [$lo, $hi): ${hi - lo} vetores" }
        scan(lo, hi)
        return
      }
      val mid = (lo + hi) ushr 1
      val diff = q[d] - splitValue[node]
      tracer.event(depth) { "nó $node: dim $d corta em ${splitValue[node]}, consulta ${q[d]} → ${if (diff < 0) "esquerda" else "direita"} primeiro" }
      if (diff < 0) visit(2 * node + 1, lo, mid, bound, depth + 1) else visit(2 * node + 2, mid, hi, bound, depth + 1)

      val old = offset[d]
      val farBound = bound - old * old + diff * diff
      if (farBound > top.worst) {
        tracer.event(depth) { "  poda o outro lado: limite $farBound > k-ésimo ${top.worst.toLong()}" }
        return
      }
      offset[d] = diff
      if (diff < 0) visit(2 * node + 2, mid, hi, farBound, depth + 1) else visit(2 * node + 1, lo, mid, farBound, depth + 1)
      offset[d] = old
    }

    fun scan(lo: Int, hi: Int) {
      val v = vectors
      for (p in lo until hi) {
        val base = p * DIMS
        var sum = 0
        for (d in 0 until DIMS) {
          val x = q[d] - v[base + d]
          sum += x * x
        }
        top.offer(sum.toDouble(), ids[p])
      }
      scanned += hi - lo
    }
  }

  companion object {
    const val LEAF_SIZE = 32

    /** O(N log N): em cada nível, a mediana por *quickselect* (O(n)) e a amplitude de cada dimensão (O(n·d)). */
    fun build(data: Int16Dataset, leafSize: Int = LEAF_SIZE): KdTreeKnn {
      val n = data.size
      val src = data.vectors
      var depth = 0
      var s = n
      while (s > leafSize) {
        s = (s + 1) / 2
        depth++
      }
      val nodes = (1 shl (depth + 1)) - 1
      val splitDim = ByteArray(nodes) { -1 }
      val splitValue = ShortArray(nodes)
      val perm = IntArray(n) { it }

      fun split(node: Int, lo: Int, hi: Int) {
        if (hi - lo <= leafSize) return
        val d = widestDimension(src, perm, lo, hi)
        val mid = (lo + hi) ushr 1
        select(src, perm, lo, hi - 1, mid, d)
        splitDim[node] = d.toByte()
        splitValue[node] = src[perm[mid] * DIMS + d]
        split(2 * node + 1, lo, mid)
        split(2 * node + 2, mid, hi)
      }
      split(0, 0, n)

      val vectors = ShortArray(n * DIMS)
      for (p in 0 until n) System.arraycopy(src, perm[p] * DIMS, vectors, p * DIMS, DIMS)
      return KdTreeKnn(vectors, perm, data.fraud, splitDim, splitValue, leafSize)
    }

    private fun widestDimension(v: ShortArray, perm: IntArray, lo: Int, hi: Int): Int {
      val min = IntArray(DIMS) { Int.MAX_VALUE }
      val max = IntArray(DIMS) { Int.MIN_VALUE }
      for (p in lo until hi) {
        val base = perm[p] * DIMS
        for (d in 0 until DIMS) {
          val x = v[base + d].toInt()
          if (x < min[d]) min[d] = x
          if (x > max[d]) max[d] = x
        }
      }
      var best = 0
      for (d in 1 until DIMS) if (max[d] - min[d] > max[best] - min[best]) best = d
      return best
    }

    /** *Quickselect* (Hoare): reordena perm[lo..hi] para que perm[k] tenha o valor da posição k ordenada em [d]. */
    private fun select(v: ShortArray, perm: IntArray, lo0: Int, hi0: Int, k: Int, d: Int) {
      var lo = lo0
      var hi = hi0
      while (lo < hi) {
        val pivot = v[perm[(lo + hi) ushr 1] * DIMS + d]
        var i = lo
        var j = hi
        while (i <= j) {
          while (v[perm[i] * DIMS + d] < pivot) i++
          while (v[perm[j] * DIMS + d] > pivot) j--
          if (i <= j) {
            val t = perm[i]
            perm[i] = perm[j]
            perm[j] = t
            i++
            j--
          }
        }
        if (k <= j) hi = j else if (k >= i) lo = i else return
      }
    }
  }
}
```

<details><summary><code>knn/Engines.kt</code> e <code>knn/DocExamplesTest.kt</code> (passo 11: ramo <code>KDTREE</code> e <code>kdTreeFindsTheSameNeighbors</code>)</summary>

`knn/Engines.kt`:

```kotlin
package dev.handson.fraudlab.knn

import dev.handson.fraudlab.dataset.FlatDataset
import dev.handson.fraudlab.dataset.Int16Dataset
import dev.handson.fraudlab.dataset.JsonReferences
import dev.handson.fraudlab.fraud.FraudDetector
import dev.handson.fraudlab.fraud.MccRisk
import dev.handson.fraudlab.fraud.Normalization
import dev.handson.fraudlab.fraud.Vectorizer
import dev.handson.fraudlab.lab.pending
import dev.handson.fraudlab.rinha.RinhaFiles
import java.nio.file.Path

/** Monta a busca de cada variante a partir dos arquivos. É o único lugar que conhece todas. */
object Engines {
  fun load(variant: KnnVariant, files: RinhaFiles): Knn = when (variant) {
    KnnVariant.NAIVE -> NaiveKnn(JsonReferences.load(files.references))
    KnnVariant.FLAT -> FlatKnn(FlatDataset.load(files.references))
    else -> build(variant, Int16Dataset.read(files.data(Int16Dataset.FILE)))
  }

  /** Monta a variante sobre referências já em int16 (o `crescimento` usa com recortes do dataset). */
  fun build(variant: KnnVariant, data: Int16Dataset): Knn = when (variant) {
    KnnVariant.INT16 -> Int16Knn(data)
    KnnVariant.PARTITION -> PartitionedKnn.build(data)
    KnnVariant.KDTREE -> KdTreeKnn.build(data)
    else -> pending(variant.step)
  }

  /** Pré-processamento (`lab preprocessar`, no build da imagem): grava o que a variante lê no startup. */
  fun prepare(variant: KnnVariant, files: RinhaFiles): Path? = when (variant) {
    KnnVariant.INT16 -> Int16Dataset.fromJson(files.references).write(files.data(Int16Dataset.FILE))
    else -> null
  }

  fun vectorizer(files: RinhaFiles): Vectorizer =
    Vectorizer(Normalization.load(files.normalization), MccRisk.load(files.mccRisk))

  fun detector(variant: KnnVariant, files: RinhaFiles): FraudDetector =
    FraudDetector(vectorizer(files), load(variant, files))
}
```

`knn/DocExamplesTest.kt` (teste):

```kotlin
package dev.handson.fraudlab.knn

import dev.handson.fraudlab.fraud.Transaction
import dev.handson.fraudlab.rinha.json
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import tools.jackson.module.kotlin.readValue

/**
 * Os dois fluxos completos de docs/br/REGRAS_DE_DETECCAO.md, contra as 3M referências reais.
 * A decisão bate com a documentação (0 e 5 fraudes), mas as distâncias impressas lá (0.0340…, 0.2315…) não são as do
 * `references.json.gz` atual: os valores abaixo foram conferidos com um oráculo independente em Python.
 */
class DocExamplesTest {
  private val legit = """{"id":"tx-1329056812",
    "transaction":{"amount":41.12,"installments":2,"requested_at":"2026-03-11T18:45:53Z"},
    "customer":{"avg_amount":82.24,"tx_count_24h":3,"known_merchants":["MERC-003","MERC-016"]},
    "merchant":{"id":"MERC-016","mcc":"5411","avg_amount":60.25},
    "terminal":{"is_online":false,"card_present":true,"km_from_home":29.23},"last_transaction":null}"""
  private val fraud = """{"id":"tx-3330991687",
    "transaction":{"amount":9505.97,"installments":10,"requested_at":"2026-03-14T05:15:12Z"},
    "customer":{"avg_amount":81.28,"tx_count_24h":20,"known_merchants":["MERC-008","MERC-007","MERC-005"]},
    "merchant":{"id":"MERC-068","mcc":"7802","avg_amount":54.86},
    "terminal":{"is_online":false,"card_present":true,"km_from_home":952.27},"last_transaction":null}"""

  private fun check(knn: Knn, payload: String, indices: IntArray, distances: List<Double>, frauds: Int) {
    val query = RealData.vectorizer.vectorize(json.readValue<Transaction>(payload))
    val nearest = knn.nearest(query)
    assertContentEquals(indices, nearest)
    val refs = RealData.references
    assertEquals(distances, nearest.map { Math.round(sqrt(squaredDistance(query, refs[it].vector)) * 10_000) / 10_000.0 })
    assertEquals(frauds, nearest.count { knn.isFraud(it) })
  }

  @Test
  fun naiveFindsTheNeighborsOfTheDocs() {
    val knn = NaiveKnn(RealData.references)
    check(knn, legit, LEGIT_NEIGHBORS, listOf(0.0058, 0.0067, 0.0114, 0.0147, 0.0154), frauds = 0)
    check(knn, fraud, FRAUD_NEIGHBORS, listOf(0.0498, 0.0971, 0.1145, 0.1226, 0.1377), frauds = 5)
  }

  @Test
  fun flatFindsTheSameNeighbors() {
    val knn = FlatKnn(RealData.flat)
    check(knn, legit, LEGIT_NEIGHBORS, listOf(0.0058, 0.0067, 0.0114, 0.0147, 0.0154), frauds = 0)
    check(knn, fraud, FRAUD_NEIGHBORS, listOf(0.0498, 0.0971, 0.1145, 0.1226, 0.1377), frauds = 5)
  }

  @Test
  fun partitionFindsTheSameNeighbors() {
    val knn = PartitionedKnn.build(RealData.int16)
    check(knn, legit, LEGIT_NEIGHBORS, listOf(0.0058, 0.0067, 0.0114, 0.0147, 0.0154), frauds = 0)
    check(knn, fraud, FRAUD_NEIGHBORS, listOf(0.0498, 0.0971, 0.1145, 0.1226, 0.1377), frauds = 5)
  }

  @Test
  fun kdTreeFindsTheSameNeighbors() {
    val knn = KdTreeKnn.build(RealData.int16)
    check(knn, legit, LEGIT_NEIGHBORS, listOf(0.0058, 0.0067, 0.0114, 0.0147, 0.0154), frauds = 0)
    check(knn, fraud, FRAUD_NEIGHBORS, listOf(0.0498, 0.0971, 0.1145, 0.1226, 0.1377), frauds = 5)
  }

  @Test
  fun int16FindsTheSameNeighbors() {
    val knn = Int16Knn(RealData.int16)
    check(knn, legit, LEGIT_NEIGHBORS, listOf(0.0058, 0.0067, 0.0114, 0.0147, 0.0154), frauds = 0)
    check(knn, fraud, FRAUD_NEIGHBORS, listOf(0.0498, 0.0971, 0.1145, 0.1226, 0.1377), frauds = 5)
  }
}

val LEGIT_NEIGHBORS = intArrayOf(2120963, 1028864, 570415, 452589, 2728265)
val FRAUD_NEIGHBORS = intArrayOf(687501, 731246, 2430750, 1350975, 2641800)
```

</details>

O experimento `arvore` mostra a busca passo a passo numa árvore pequena:

`experiments/TreeExperiment.kt`:

```kotlin
package dev.handson.fraudlab.experiments

import dev.handson.fraudlab.dataset.Int16Dataset
import dev.handson.fraudlab.instrument.Counters
import dev.handson.fraudlab.instrument.Tracer
import dev.handson.fraudlab.knn.KdTreeKnn
import dev.handson.fraudlab.knn.Engines
import dev.handson.fraudlab.lab.Env
import dev.handson.fraudlab.lab.intOption
import dev.handson.fraudlab.rinha.RinhaFiles
import dev.handson.fraudlab.rinha.TestData

/**
 * `lab arvore [--n 64] [--folha 4] [--consulta i]`: monta a KD-tree sobre as primeiras n referências e mostra a
 * busca de uma transação do test-data passo a passo (que lado desce primeiro, o que é podado e por quê).
 */
internal fun tree(env: Env) {
  val files = RinhaFiles.locate()
  val n = env.intOption("n", 64)
  val leaf = env.intOption("folha", 4)
  val entry = TestData.load(files.testData).entries[env.intOption("consulta", 0)]
  val query = Engines.vectorizer(files).vectorize(entry.request)
  val knn = KdTreeKnn.build(Int16Dataset.read(files.data(Int16Dataset.FILE)).prefix(n), leaf)
  val tracer = Tracer(limit = 400)
  val c = Counters()
  val nearest = knn.nearest(query, c, tracer)
  tracer.events().forEach(env.out::println)
  if (tracer.dropped > 0) env.out.println("… mais ${tracer.dropped} eventos")
  env.out.println("vizinhos: ${nearest.joinToString()} (fraudes: ${nearest.count(knn::isFraud)})")
  c.names().forEach { env.counters.add(it, c[it]) }
}
```

Registre `::tree` em `"arvore"`. Os testes: a propriedade contra o oráculo com folhas pequenas e grandes, e um **caso adversarial** (o motivo está no 💥):

`knn/KdTreeKnnTest.kt` (teste):

```kotlin
package dev.handson.fraudlab.knn

import dev.handson.fraudlab.dataset.Int16Dataset
import dev.handson.fraudlab.dataset.Reference
import dev.handson.fraudlab.fraud.DIMS
import dev.handson.fraudlab.instrument.forAll
import kotlin.test.Test
import kotlin.test.assertContentEquals

class KdTreeKnnTest {
  @Test
  fun agreesWithTheOracle() = assertSameAsOracle(seed = 11, cases = 500) { KdTreeKnn.build(Int16Dataset.of(it), leafSize = 4) }

  @Test
  fun agreesWithTheOracleWithBigLeaves() = assertSameAsOracle(seed = 111, cases = 200) { KdTreeKnn.build(Int16Dataset.of(it)) }

  /**
   * O caso que dados aleatórios quase nunca geram (e o dataset real não tem): cópias do mesmo vetor, que a mediana
   * espalha pelos dois lados de um corte, e uma consulta que difere delas só na dimensão do corte. O limite do
   * outro lado fica exatamente igual ao k-ésimo; quem poda com `>=` perde as cópias de índice menor.
   */
  @Test
  fun keepsTiesThatSitExactlyOnTheBound() {
    forAll(seed = 1111, n = 300, generator = { rng ->
      val p = randomVector(rng)
      val copies = 6 + rng.nextInt(40)
      val refs = List(copies) { Reference(p.copyOf(), if (it % 2 == 0) "fraud" else "legit") }
      val q = p.copyOf()
      val d = rng.nextInt(DIMS)
      q[d] = if (q[d] > 0.5) q[d] - 0.25 else q[d] + 0.25
      refs to q
    }) { (refs, q) ->
      val knn = KdTreeKnn.build(Int16Dataset.of(refs), leafSize = 1 + refs.size % 4)
      assertContentEquals(NaiveKnn(refs).nearest(q), knn.nearest(q), "${refs.size} cópias")
    }
  }
}
```

✅ **Como verificar**
- `./gradlew :core:test` → 44 verdes.
- `make bench EXP=bench ARGS="--variantes partition,kdtree --consultas 300"` 🔬: kdtree com mediana **90 µs**, p99 911 µs, 13.042 distâncias por consulta (**0,43%** de N). Montar a árvore leva ~1 s.
- `make bench EXP=crescimento ARGS="--variantes kdtree"` 🔬: de 30 mil a 3 milhões (100×), a mediana vai de 26 µs a 79 µs (3×) e a fração visitada cai de 6,9% para 0,45%.
- `make bench EXP=acuracia ARGS="--variante kdtree"` 🔬: 54.100 entradas, 0 divergências, em **0,99 s** (o naive levaria horas).
- `make bench EXP=arvore ARGS="--n 2048 --folha 32"`: o trace mostra a descida e linhas como `poda o outro lado: limite 102778889 > k-ésimo 60210723` 🔬.

💥 **Quebre de propósito**
1. Em `KdTreeKnn.kt`, troque a poda `if (farBound > top.worst)` por `if (farBound >= top.worst)`.
2. Rode só os dois primeiros testes do `KdTreeKnnTest` (comente o terceiro) e a acurácia completa.
3. Resultado real 🔬: **tudo verde**. 700 casos aleatórios e as 54.100 entradas reais passaram com o bug. O dataset real não tem vetores repetidos, e um empate exatamente na fronteira da caixa é raríssimo com dados aleatórios.
4. Agora descomente o terceiro teste (`keepsTiesThatSitExactlyOnTheBound`: cópias do mesmo vetor, que a mediana espalha pelos dois lados, e uma consulta que difere delas só na dimensão do corte). Resultado real 🔬: `propriedade falhou no caso 52 (seed=1111): 22 cópias … Expected <[0, 1, 2, 3, 4]>, actual <[11, 12, 13, 14, 15]>`.
5. Por que: com `>=`, o outro lado é podado quando o limite **empata** com o 5º, e ali estão os vizinhos empatados de índice menor. Teste de propriedade com dados aleatórios não substitui pensar no caso de borda e gerá-lo de propósito. Desfaça.

🎤 **Pergunta de entrevista:** "Como funciona a KD-tree e por que ela funciona aqui, em 14 dimensões?" → [Q14](../02_perguntas_e_respostas.md#q14). "Seu teste de propriedade passou com um bug. Como?" → [Q15](../02_perguntas_e_respostas.md#q15).

☑️ **Checklist do passo 11**
- [ ] Criei `KdTreeKnn.kt`, `TreeExperiment.kt` e o teste; atualizei `Engines` e `DocExamplesTest`.
- [ ] 44 testes verdes; acurácia completa com 0 divergências em ~1 s.
- [ ] Li um trace do `arvore` e achei uma poda.
- [ ] Fiz o 💥 do `>=` e vi o teste adversarial pegar o que os outros não pegaram.

---

## Passo 12 — IVF: a busca aproximada
<a id="passo-12"></a>

🎯 **Objetivo:** a família de algoritmos que os bancos vetoriais usam (IVF; HNSW é a outra), medida com a métrica que importa aqui: o placar, não o *recall*.

📚 **Conceito:** k-means agrupa as referências em 1024 células; a consulta mede a distância até os centroides e varre só as `nprobe` células mais próximas. O custo é previsível, mas um vizinho verdadeiro numa célula não visitada se perde. O treino (k-means) é caro e vai para o pré-processamento. · Teoria [§3.5](../01_teoria.md#s3-5).

🛠️ **Implementação**

`knn/IvfKnn.kt`:

```kotlin
package dev.handson.fraudlab.knn

import dev.handson.fraudlab.dataset.Int16Dataset
import dev.handson.fraudlab.dataset.quantize
import dev.handson.fraudlab.fraud.DIMS
import dev.handson.fraudlab.instrument.Counters
import dev.handson.fraudlab.instrument.Rng
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.READ
import java.nio.file.StandardOpenOption.TRUNCATE_EXISTING
import java.nio.file.StandardOpenOption.WRITE
import java.util.stream.IntStream

/** Nome do contador de listas (células) varridas por consulta. */
const val PROBES = "probes"

/**
 * O resultado do treino do IVF: [centroids] (lists × 14, na escala do int16) e a lista de cada referência.
 * O treino (k-means) é caro: roda no `lab preprocessar`, não no startup.
 */
class IvfIndex(val lists: Int, val centroids: FloatArray, val assignment: IntArray) {
  fun write(path: Path): Path {
    Files.createDirectories(path.toAbsolutePath().parent)
    val buf = ByteBuffer.allocate(12 + centroids.size * 4 + assignment.size * 4).order(ByteOrder.LITTLE_ENDIAN)
    buf.putInt(MAGIC).putInt(lists).putInt(assignment.size)
    for (c in centroids) buf.putFloat(c)
    for (a in assignment) buf.putInt(a)
    buf.flip()
    FileChannel.open(path, CREATE, WRITE, TRUNCATE_EXISTING).use { ch -> while (buf.hasRemaining()) ch.write(buf) }
    return path
  }

  companion object {
    const val FILE = "ivf.bin"
    private const val MAGIC = 0x49564631 // "IVF1"

    fun read(path: Path): IvfIndex = FileChannel.open(path, READ).use { ch ->
      val m = ch.map(FileChannel.MapMode.READ_ONLY, 0, ch.size()).order(ByteOrder.LITTLE_ENDIAN)
      check(m.getInt() == MAGIC) { "$path não é um $FILE" }
      val lists = m.getInt()
      val n = m.getInt()
      IvfIndex(lists, FloatArray(lists * DIMS) { m.getFloat() }, IntArray(n) { m.getInt() })
    }

    /**
     * k-means de Lloyd: sorteia [lists] referências como centroides, treina [iterations] rodadas numa amostra de
     * [sample] vetores e no fim atribui todas as N referências. Custo: O(iterations · sample · lists · d) + O(N · lists · d).
     */
    fun train(data: Int16Dataset, lists: Int = 1024, sample: Int = 100_000, iterations: Int = 8, seed: Long = 42): IvfIndex {
      val rng = Rng(seed)
      val ids = IntArray(data.size) { it }.also { rng.shuffle(it) }
      val train = ids.copyOf(minOf(sample, data.size))
      val k = minOf(lists, train.size)
      val centroids = FloatArray(k * DIMS) { data.vectors[train[it / DIMS] * DIMS + it % DIMS].toFloat() }
      val assign = IntArray(train.size)
      repeat(iterations) {
        IntStream.range(0, train.size).parallel().forEach { i -> assign[i] = nearestCentroid(data.vectors, train[i] * DIMS, centroids, k) }
        val sums = DoubleArray(k * DIMS)
        val counts = IntArray(k)
        for (i in train.indices) {
          val c = assign[i]
          counts[c]++
          for (d in 0 until DIMS) sums[c * DIMS + d] += data.vectors[train[i] * DIMS + d].toDouble()
        }
        for (c in 0 until k) {
          if (counts[c] == 0) { // célula vazia: recomeça num ponto sorteado
            val p = train[rng.nextInt(train.size)]
            for (d in 0 until DIMS) centroids[c * DIMS + d] = data.vectors[p * DIMS + d].toFloat()
          } else {
            for (d in 0 until DIMS) centroids[c * DIMS + d] = (sums[c * DIMS + d] / counts[c]).toFloat()
          }
        }
      }
      val all = IntArray(data.size)
      IntStream.range(0, data.size).parallel().forEach { i -> all[i] = nearestCentroid(data.vectors, i * DIMS, centroids, k) }
      return IvfIndex(k, centroids, all)
    }

    private fun nearestCentroid(v: ShortArray, base: Int, centroids: FloatArray, k: Int): Int {
      var best = 0
      var bestDist = Float.MAX_VALUE
      for (c in 0 until k) {
        var sum = 0f
        for (d in 0 until DIMS) {
          val x = v[base + d] - centroids[c * DIMS + d]
          sum += x * x
        }
        if (sum < bestDist) {
          bestDist = sum
          best = c
        }
      }
      return best
    }
  }
}

/**
 * **IVF (inverted file)**, busca *aproximada*: as referências são agrupadas em células (k-means); a consulta mede a
 * distância até os centroides e varre só as [nprobe] células mais próximas. Rápido e previsível (o custo não
 * depende de quão "difícil" é a consulta), mas um vizinho verdadeiro numa célula não visitada se perde: erros de
 * detecção que pesam no placar. O `lab ivf` mede essa troca.
 */
class IvfKnn private constructor(
  private val index: IvfIndex,
  private val vectors: ShortArray, // agrupados por célula
  private val ids: IntArray,
  private val fraud: BooleanArray,
  private val starts: IntArray,
  val nprobe: Int,
) : Knn {
  override val size: Int get() = ids.size

  /** A mesma estrutura com outro nprobe, sem copiar os dados. */
  fun withProbes(nprobe: Int) = IvfKnn(index, vectors, ids, fraud, starts, nprobe)

  override fun nearest(query: DoubleArray, counters: Counters): IntArray {
    val q = IntArray(DIMS) { quantize(query[it]) }
    val lists = index.lists
    val cells = LongArray(lists) // (distância em float como bits, que ordenam igual para positivos) << 32 | célula
    for (c in 0 until lists) {
      var sum = 0f
      for (d in 0 until DIMS) {
        val x = q[d] - index.centroids[c * DIMS + d]
        sum += x * x
      }
      cells[c] = (java.lang.Float.floatToRawIntBits(sum).toLong() shl 32) or c.toLong()
    }
    val probes = minOf(nprobe, lists)
    partialSort(cells, probes)

    val top = TopK()
    val v = vectors
    var scanned = 0L
    for (j in 0 until probes) {
      val c = (cells[j] and 0xFFFF_FFFFL).toInt()
      for (p in starts[c] until starts[c + 1]) {
        val base = p * DIMS
        var sum = 0
        for (d in 0 until DIMS) {
          val x = q[d] - v[base + d]
          sum += x * x
        }
        top.offer(sum.toDouble(), ids[p])
      }
      scanned += starts[c + 1] - starts[c]
    }
    counters.add(DISTANCES, scanned)
    counters.add(PROBES, probes.toLong())
    return top.indices()
  }

  override fun isFraud(index: Int): Boolean = fraud[index]

  companion object {
    /** Valor padrão do nprobe (`FRAUDLAB_NPROBE` muda): o `lab ivf` mostra de onde vem. */
    const val NPROBE = 16

    fun build(data: Int16Dataset, index: IvfIndex, nprobe: Int = NPROBE): IvfKnn {
      require(index.assignment.size == data.size) { "índice IVF de ${index.assignment.size} vetores, dataset de ${data.size}" }
      val lists = index.lists
      val starts = IntArray(lists + 1)
      for (c in index.assignment) starts[c + 1]++
      for (c in 0 until lists) starts[c + 1] += starts[c]
      val next = starts.copyOf(lists)
      val vectors = ShortArray(data.size * DIMS)
      val ids = IntArray(data.size)
      for (i in 0 until data.size) {
        val p = next[index.assignment[i]]++
        ids[p] = i
        System.arraycopy(data.vectors, i * DIMS, vectors, p * DIMS, DIMS)
      }
      return IvfKnn(index, vectors, ids, data.fraud, starts, nprobe)
    }

    /** Deixa os [m] menores no começo, em ordem (seleção simples: m é pequeno perto do número de células). */
    private fun partialSort(a: LongArray, m: Int) {
      for (i in 0 until m) {
        var min = i
        for (j in i + 1 until a.size) if (a[j] < a[min]) min = j
        val t = a[i]
        a[i] = a[min]
        a[min] = t
      }
    }
  }
}
```

<details><summary><code>knn/Engines.kt</code> (passo 12: ramo <code>IVF</code>; o <code>when</code> fica exaustivo)</summary>

`knn/Engines.kt`:

```kotlin
package dev.handson.fraudlab.knn

import dev.handson.fraudlab.dataset.FlatDataset
import dev.handson.fraudlab.dataset.Int16Dataset
import dev.handson.fraudlab.dataset.JsonReferences
import dev.handson.fraudlab.fraud.FraudDetector
import dev.handson.fraudlab.fraud.MccRisk
import dev.handson.fraudlab.fraud.Normalization
import dev.handson.fraudlab.fraud.Vectorizer
import dev.handson.fraudlab.rinha.RinhaFiles
import java.nio.file.Path

/** Monta a busca de cada variante a partir dos arquivos. É o único lugar que conhece todas. */
object Engines {
  fun load(variant: KnnVariant, files: RinhaFiles): Knn = when (variant) {
    KnnVariant.NAIVE -> NaiveKnn(JsonReferences.load(files.references))
    KnnVariant.FLAT -> FlatKnn(FlatDataset.load(files.references))
    KnnVariant.IVF -> IvfKnn.build(
      Int16Dataset.read(files.data(Int16Dataset.FILE)),
      IvfIndex.read(files.data(IvfIndex.FILE)),
      System.getenv("FRAUDLAB_NPROBE")?.toInt() ?: IvfKnn.NPROBE,
    )
    else -> build(variant, Int16Dataset.read(files.data(Int16Dataset.FILE)))
  }

  /** Monta a variante sobre referências já em int16 (o `crescimento` usa com recortes do dataset). */
  fun build(variant: KnnVariant, data: Int16Dataset): Knn = when (variant) {
    KnnVariant.INT16 -> Int16Knn(data)
    KnnVariant.PARTITION -> PartitionedKnn.build(data)
    KnnVariant.KDTREE -> KdTreeKnn.build(data)
    KnnVariant.IVF -> IvfKnn.build(data, IvfIndex.train(data))
    KnnVariant.NAIVE, KnnVariant.FLAT -> throw IllegalArgumentException("${variant.id} lê o json.gz: use load")
  }

  /** Pré-processamento (`lab preprocessar`, no build da imagem): grava o que a variante lê no startup. */
  fun prepare(variant: KnnVariant, files: RinhaFiles): Path? = when (variant) {
    KnnVariant.INT16 -> Int16Dataset.fromJson(files.references).write(files.data(Int16Dataset.FILE))
    KnnVariant.IVF -> IvfIndex.train(Int16Dataset.read(files.data(Int16Dataset.FILE))).write(files.data(IvfIndex.FILE))
    else -> null
  }

  fun vectorizer(files: RinhaFiles): Vectorizer =
    Vectorizer(Normalization.load(files.normalization), MccRisk.load(files.mccRisk))

  fun detector(variant: KnnVariant, files: RinhaFiles): FraudDetector =
    FraudDetector(vectorizer(files), load(variant, files))
}
```

</details>

`experiments/IvfExperiment.kt`:

```kotlin
package dev.handson.fraudlab.experiments

import dev.handson.fraudlab.dataset.Int16Dataset
import dev.handson.fraudlab.fraud.APPROVAL_THRESHOLD
import dev.handson.fraudlab.instrument.Counters
import dev.handson.fraudlab.instrument.formatNanos
import dev.handson.fraudlab.knn.DISTANCES
import dev.handson.fraudlab.knn.Engines
import dev.handson.fraudlab.knn.IvfIndex
import dev.handson.fraudlab.knn.IvfKnn
import dev.handson.fraudlab.knn.K
import dev.handson.fraudlab.knn.KdTreeKnn
import dev.handson.fraudlab.lab.Env
import dev.handson.fraudlab.lab.intOption
import dev.handson.fraudlab.lab.option
import dev.handson.fraudlab.rinha.RinhaFiles
import dev.handson.fraudlab.rinha.Scoring
import dev.handson.fraudlab.rinha.TestData
import java.nio.file.Files
import java.util.Locale
import java.util.stream.IntStream

/**
 * `lab ivf [--nprobes 1,2,4,…] [--amostra N]`: para cada nprobe, o recall@5 contra a busca exata (KD-tree), quantos
 * fraud_score mudam, o placar de detecção resultante e o custo (distâncias e latência mediana numa thread).
 */
internal fun ivf(env: Env) {
  val files = RinhaFiles.locate()
  val probes = (env.option("nprobes") ?: "1,2,4,8,16,32,64").split(",").map { it.trim().toInt() }
  val test = TestData.load(files.testData)
  val entries = test.entries.take(env.intOption("amostra", test.entries.size))
  val vectorizer = Engines.vectorizer(files)
  val queries = entries.map { vectorizer.vectorize(it.request) }

  val data = Int16Dataset.read(files.data(Int16Dataset.FILE))
  val indexFile = files.data(IvfIndex.FILE)
  var start = System.nanoTime()
  val index = if (Files.exists(indexFile)) IvfIndex.read(indexFile) else IvfIndex.train(data)
  env.out.println("índice IVF: ${index.lists} células, ${if (Files.exists(indexFile)) "lido" else "treinado"} em ${formatNanos(System.nanoTime() - start)}")
  val base = IvfKnn.build(data, index)
  val exact = KdTreeKnn.build(data)
  val truth = Array(queries.size) { exact.nearest(queries[it]) }

  env.out.println(String.format(Locale.ROOT, "%7s %9s %10s %8s %5s %5s %9s %14s %10s", "nprobe", "recall@5", "≠ score", "FP", "FN", "E", "score_det", "dist/consulta", "mediana"))
  for (p in probes) {
    val knn = base.withProbes(p)
    val found = Array(queries.size) { IntArray(0) }
    IntStream.range(0, queries.size).parallel().forEach { found[it] = knn.nearest(queries[it]) }

    var hits = 0L
    var changed = 0
    var breakdown = Scoring.Breakdown()
    for (i in queries.indices) {
      hits += found[i].count { it in truth[i] }
      val score = found[i].count(knn::isFraud) / K.toDouble()
      if (score != entries[i].expectedFraudScore) changed++
      breakdown = breakdown.add(entries[i].expectedApproved, score < APPROVAL_THRESHOLD)
    }

    val c = Counters()
    val sample = minOf(500, queries.size)
    val times = LongArray(sample)
    for (i in 0 until sample) {
      val t0 = System.nanoTime()
      knn.nearest(queries[i], c)
      times[i] = System.nanoTime() - t0
    }
    times.sort()
    env.out.println(
      String.format(
        Locale.ROOT, "%7d %9.4f %10d %8d %5d %5d %9.2f %14d %10s",
        p, hits.toDouble() / (K * queries.size), changed, breakdown.fp, breakdown.fn, breakdown.weightedErrors,
        breakdown.detectionScore(), c[DISTANCES] / sample, formatNanos(times[sample / 2]),
      ),
    )
  }
}
```

Registre `::ivf` em `"ivf"`.

`knn/IvfKnnTest.kt` (teste):

```kotlin
package dev.handson.fraudlab.knn

import dev.handson.fraudlab.dataset.Int16Dataset
import dev.handson.fraudlab.instrument.Rng
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class IvfKnnTest {
  /** Visitando todas as células, o IVF vira força bruta: tem de bater com o oráculo. */
  @Test
  fun probingEveryCellIsExact() = assertSameAsOracle(seed = 12, cases = 200) {
    val data = Int16Dataset.of(it)
    IvfKnn.build(data, IvfIndex.train(data, lists = 8, sample = 1000, iterations = 3), nprobe = 8)
  }

  /** Com poucas células visitadas, aproxima: o recall cai, mas não pode virar lixo. */
  @Test
  fun fewProbesStillFindMostNeighbors() {
    val rng = Rng(12)
    val refs = randomReferences(rng, 5000)
    val data = Int16Dataset.of(refs)
    val knn = IvfKnn.build(data, IvfIndex.train(data, lists = 64, sample = 5000, iterations = 5), nprobe = 8)
    val oracle = NaiveKnn(refs)
    var hits = 0
    repeat(200) {
      val q = randomVector(rng)
      val truth = oracle.nearest(q).toSet()
      hits += knn.nearest(q).count { it in truth }
    }
    val recall = hits / (200.0 * K)
    assertTrue(recall > 0.5, "recall@5 = $recall")
  }

  @Test
  fun indexFileRoundTrips() {
    val data = Int16Dataset.of(randomReferences(Rng(12), 500))
    val index = IvfIndex.train(data, lists = 16, sample = 500, iterations = 2)
    val file = Files.createTempFile("ivf", ".bin")
    try {
      val back = IvfIndex.read(index.write(file))
      assertEquals(index.lists, back.lists)
      assertContentEquals(index.centroids, back.centroids)
      assertContentEquals(index.assignment, back.assignment)
    } finally {
      Files.deleteIfExists(file)
    }
  }
}
```

✅ **Como verificar**
- `./gradlew :core:test` → 47 verdes.
- `make data ARGS="--variantes int16,ivf"` 🔬: `ivf.bin`, 11,5 MB, treinado em 2,5 s.
- `make bench EXP=ivf` 🔬 (54.100 entradas):

  | nprobe | recall@5 | `fraud_score` ≠ | FP | FN | E | score_det | mediana |
  |---|---|---|---|---|---|---|---|
  | 1 | 0,8662 | 454 | 104 | 98 | 398 | 1353 | 16 µs |
  | 4 | 0,9949 | 37 | 8 | 9 | 35 | 2533 | 49 µs |
  | 16 | 0,9999 | 9 | 1 | 2 | 7 | 2729 | 181 µs |
  | 64 | 1,0000 | 1 | 1 | 0 | 1 | 2910 | 744 µs |

💥 **Quebre de propósito** (a tabela é o 💥)
1. Compare com a KD-tree do passo 11: **exata** (score_det 3000) e com mediana de 90 µs.
2. Com recall@5 = 0,9999 (de 270.500 vizinhos, ~27 errados), o IVF ainda erra 3 decisões e perde **271 pontos** de detecção: a fórmula é logarítmica e cada erro pesa (teoria §2.3). Para empatar em exatidão, precisa de nprobe ≥ 64, que já é 8× mais lento que a árvore.
3. Por que: aproximado compensa quando o exato não cabe no orçamento (alta dimensão, bilhões de vetores). Aqui, com dimensão intrínseca baixa, a árvore exata ganha nas duas frentes. Decida medindo a métrica de negócio, não o recall.

🎤 **Pergunta de entrevista:** "Você usaria um índice aproximado (HNSW, IVF) aqui?" → [Q16](../02_perguntas_e_respostas.md#q16).

☑️ **Checklist do passo 12**
- [ ] Criei `IvfKnn.kt`, `IvfExperiment.kt` e o teste; atualizei `Engines`.
- [ ] 47 testes verdes.
- [ ] Rodei a varredura de `nprobe` e sei defender a escolha exata × aproximada com os números.

---

## Passo 13 — Ajuste fino dentro de 1 CPU e 350 MB
<a id="passo-13"></a>

🎯 **Objetivo:** levar a KD-tree para o ambiente da Rinha e chegar a p99 baixo com 0 erros, mudando **uma coisa por vez** e medindo cada uma. É o passo mais longo: cada subpasso é uma hipótese, uma medição e uma decisão.

📚 **Conceito:** dentro de 160 MB, a JVM precisa caber inteira: heap, metaspace, code cache, threads. Os dados podem ficar **fora** do heap, num arquivo mapeado (`mmap`), cujas páginas são do *page cache*: descartáveis sob pressão e compartilháveis entre as duas APIs. Com 0,45 CPU, o kernel limita o processo a 45 ms a cada 100 ms; um pico de trabalho (GC, JIT, rajada de requisições) vira uma pausa que aparece no p99. · Teoria [§3.6](../01_teoria.md#s3-6) e [§3.7](../01_teoria.md#s3-7).

### 13.1 A KD-tree fora do heap

O pré-processamento grava a árvore pronta (vetores na ordem das folhas, índices, rótulos e nós); a API mapeia o arquivo com a API de memória externa (Java 22+) e não monta nada no startup:

`knn/MappedKdTree.kt`:

```kotlin
package dev.handson.fraudlab.knn

import dev.handson.fraudlab.dataset.quantize
import dev.handson.fraudlab.fraud.DIMS
import dev.handson.fraudlab.instrument.Counters
import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.READ
import java.nio.file.StandardOpenOption.TRUNCATE_EXISTING
import java.nio.file.StandardOpenOption.WRITE

/**
 * A mesma KD-tree do [KdTreeKnn], mas **fora do heap**: os vetores, os índices e os rótulos ficam num arquivo
 * mapeado na memória (`mmap`, API de memória externa do Java 22+). Consequências, todas medidas no passo 13:
 * - o heap fica pequeno (os ~100 MB de dados não contam no `-Xmx`, nem passam pelo GC);
 * - o startup não lê nem monta nada: o SO traz as páginas do arquivo quando a busca as toca;
 * - as páginas são do *page cache*: podem ser descartadas sob pressão e relidas (não viram OOM), e as duas APIs
 *   que mapeiam o mesmo arquivo da mesma camada da imagem compartilham as mesmas páginas.
 */
class MappedKdTree private constructor(
  private val vectors: MemorySegment,
  private val ids: MemorySegment,
  private val fraud: MemorySegment,
  private val splitDim: ByteArray, // pequenos (~1 MB): no heap, para a descida ser rápida
  private val splitValue: ShortArray,
  override val size: Int,
) : Knn {

  override fun nearest(query: DoubleArray, counters: Counters): IntArray {
    val search = Search(IntArray(DIMS) { quantize(query[it]) })
    search.visit(0, 0, size, 0)
    counters.add(DISTANCES, search.scanned)
    counters.add(NODES, search.nodes)
    return search.top.indices()
  }

  override fun isFraud(index: Int): Boolean = fraud.get(ValueLayout.JAVA_BYTE, index.toLong()) != 0.toByte()

  private inner class Search(val q: IntArray) {
    val top = TopK()
    val offset = IntArray(DIMS)
    var scanned = 0L
    var nodes = 0L

    fun visit(node: Int, lo: Int, hi: Int, bound: Int) {
      nodes++
      val d = splitDim[node].toInt()
      if (d < 0) {
        scan(lo, hi)
        return
      }
      val mid = (lo + hi) ushr 1
      val diff = q[d] - splitValue[node]
      if (diff < 0) visit(2 * node + 1, lo, mid, bound) else visit(2 * node + 2, mid, hi, bound)
      val old = offset[d]
      val farBound = bound - old * old + diff * diff
      if (farBound > top.worst) return
      offset[d] = diff
      if (diff < 0) visit(2 * node + 2, mid, hi, farBound) else visit(2 * node + 1, lo, mid, farBound)
      offset[d] = old
    }

    /**
     * Passo 13 (o perfil mostrou ~70% da CPU aqui): *early abandon*. A soma só cresce; passou do k-ésimo na metade
     * das dimensões, o vetor já não entra e o resto não é calculado.
     */
    fun scan(lo: Int, hi: Int) {
      for (p in lo until hi) {
        var off = p.toLong() * DIMS * 2
        var sum = 0
        for (d in 0 until HALF) {
          val x = q[d] - vectors.get(SHORT, off)
          sum += x * x
          off += 2
        }
        if (sum > top.worst) continue
        for (d in HALF until DIMS) {
          val x = q[d] - vectors.get(SHORT, off)
          sum += x * x
          off += 2
        }
        top.offer(sum.toDouble(), ids.get(INT, p.toLong() * 4))
      }
      scanned += hi - lo
    }
  }

  companion object {
    const val FILE = "kdtree.bin"
    private const val HALF = DIMS / 2
    private const val MAGIC = 0x4B444231 // "KDB1"
    private const val HEADER = 16L
    private val SHORT = ValueLayout.JAVA_SHORT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN)
    private val INT = ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN)

    /** Formato: cabeçalho | vetores (int16, ordem das folhas) | ids (int32) | rótulos (1 byte, índice original) | nós. */
    internal fun write(
      path: Path, vectors: ShortArray, ids: IntArray, fraud: BooleanArray, splitDim: ByteArray, splitValue: ShortArray, leafSize: Int,
    ): Path {
      val n = ids.size
      val nodes = splitDim.size
      Files.createDirectories(path.toAbsolutePath().parent)
      val buf = ByteBuffer.allocate((HEADER + n * DIMS * 2L + n * 4L + n + nodes * 3L).toInt()).order(ByteOrder.LITTLE_ENDIAN)
      buf.putInt(MAGIC).putInt(n).putInt(nodes).putInt(leafSize)
      for (x in vectors) buf.putShort(x)
      for (x in ids) buf.putInt(x)
      for (x in fraud) buf.put(if (x) 1 else 0)
      for (x in splitValue) buf.putShort(x)
      buf.put(splitDim)
      buf.flip()
      FileChannel.open(path, CREATE, WRITE, TRUNCATE_EXISTING).use { ch -> while (buf.hasRemaining()) ch.write(buf) }
      return path
    }

    fun open(path: Path): MappedKdTree = FileChannel.open(path, READ).use { ch ->
      val seg = ch.map(FileChannel.MapMode.READ_ONLY, 0, ch.size(), Arena.global())
      check(seg.get(INT, 0) == MAGIC) { "$path não é um $FILE" }
      val n = seg.get(INT, 4)
      val nodes = seg.get(INT, 8)
      var off = HEADER
      val vectors = seg.asSlice(off, n * DIMS * 2L).also { off += it.byteSize() }
      val ids = seg.asSlice(off, n * 4L).also { off += it.byteSize() }
      val fraud = seg.asSlice(off, n.toLong()).also { off += it.byteSize() }
      val splitValue = ShortArray(nodes) { seg.get(SHORT, off + it * 2L) }
      off += nodes * 2L
      val splitDim = ByteArray(nodes) { seg.get(ValueLayout.JAVA_BYTE, off + it) }
      MappedKdTree(vectors, ids, fraud, splitDim, splitValue, n)
    }
  }
}
```

`KdTreeKnn` ganha `write(path)`, `KnnVariant` ganha `MAPPED("kdtree-mmap", 13)` e `Engines`, os ramos de carga e preparo (com folha 8: veja 13.5):

<details><summary><code>knn/KdTreeKnn.kt</code>, <code>knn/KnnVariant.kt</code> e <code>knn/Engines.kt</code> (passo 13)</summary>

`knn/KdTreeKnn.kt`:

```kotlin
package dev.handson.fraudlab.knn

import dev.handson.fraudlab.dataset.Int16Dataset
import dev.handson.fraudlab.dataset.quantize
import dev.handson.fraudlab.fraud.DIMS
import dev.handson.fraudlab.instrument.Counters
import dev.handson.fraudlab.instrument.Tracer
import java.nio.file.Path

/** Nome do contador de nós da árvore visitados por consulta. */
const val NODES = "nodes"

/**
 * **KD-tree exata**. Cada nó divide os seus vetores ao meio pela mediana da dimensão de maior amplitude; as folhas
 * (até [leafSize] vetores) ficam contíguas na memória. A árvore é implícita (filhos de i em 2i+1 e 2i+2): sem
 * ponteiros, só dois arrays pequenos.
 *
 * Busca: desce primeiro pelo lado da consulta e só visita o outro lado se a caixa dele ainda pode ter alguém tão
 * perto quanto o k-ésimo. O limite inferior é incremental (Arya e Mount): a soma dos afastamentos da consulta nas
 * dimensões já cortadas no caminho, mais justa que olhar só o último corte. A poda é `>` estrito: com `>=`, um
 * vizinho empatado de índice menor do outro lado se perde.
 */
class KdTreeKnn private constructor(
  private val vectors: ShortArray, // na ordem das folhas
  private val ids: IntArray, // posição → índice original
  private val fraud: BooleanArray,
  private val splitDim: ByteArray, // por nó; -1 = folha
  private val splitValue: ShortArray,
  private val leafSize: Int,
) : Knn {
  override val size: Int get() = ids.size

  override fun nearest(query: DoubleArray, counters: Counters): IntArray = nearest(query, counters, Tracer.OFF)

  fun nearest(query: DoubleArray, counters: Counters, tracer: Tracer): IntArray {
    val search = Search(IntArray(DIMS) { quantize(query[it]) }, tracer)
    search.visit(0, 0, size, 0, 0)
    counters.add(DISTANCES, search.scanned)
    counters.add(NODES, search.nodes)
    return search.top.indices()
  }

  override fun isFraud(index: Int): Boolean = fraud[index]

  /** Grava a árvore pronta (passo 13): o [MappedKdTree] a usa direto do arquivo, sem montar nada no startup. */
  fun write(path: Path): Path = MappedKdTree.write(path, vectors, ids, fraud, splitDim, splitValue, leafSize)

  private inner class Search(val q: IntArray, val tracer: Tracer) {
    val top = TopK()
    val offset = IntArray(DIMS) // afastamento da consulta até a caixa do nó atual, por dimensão
    var scanned = 0L
    var nodes = 0L

    /** [bound]: soma dos quadrados de [offset] = distância da consulta até a caixa deste nó. */
    fun visit(node: Int, lo: Int, hi: Int, bound: Int, depth: Int) {
      nodes++
      val d = splitDim[node].toInt()
      if (d < 0) {
        tracer.event(depth) { "folha [$lo, $hi): ${hi - lo} vetores" }
        scan(lo, hi)
        return
      }
      val mid = (lo + hi) ushr 1
      val diff = q[d] - splitValue[node]
      tracer.event(depth) { "nó $node: dim $d corta em ${splitValue[node]}, consulta ${q[d]} → ${if (diff < 0) "esquerda" else "direita"} primeiro" }
      if (diff < 0) visit(2 * node + 1, lo, mid, bound, depth + 1) else visit(2 * node + 2, mid, hi, bound, depth + 1)

      val old = offset[d]
      val farBound = bound - old * old + diff * diff
      if (farBound > top.worst) {
        tracer.event(depth) { "  poda o outro lado: limite $farBound > k-ésimo ${top.worst.toLong()}" }
        return
      }
      offset[d] = diff
      if (diff < 0) visit(2 * node + 2, mid, hi, farBound, depth + 1) else visit(2 * node + 1, lo, mid, farBound, depth + 1)
      offset[d] = old
    }

    fun scan(lo: Int, hi: Int) {
      val v = vectors
      for (p in lo until hi) {
        val base = p * DIMS
        var sum = 0
        for (d in 0 until DIMS) {
          val x = q[d] - v[base + d]
          sum += x * x
        }
        top.offer(sum.toDouble(), ids[p])
      }
      scanned += hi - lo
    }
  }

  companion object {
    const val LEAF_SIZE = 32

    /** O(N log N): em cada nível, a mediana por *quickselect* (O(n)) e a amplitude de cada dimensão (O(n·d)). */
    fun build(data: Int16Dataset, leafSize: Int = LEAF_SIZE): KdTreeKnn {
      val n = data.size
      val src = data.vectors
      var depth = 0
      var s = n
      while (s > leafSize) {
        s = (s + 1) / 2
        depth++
      }
      val nodes = (1 shl (depth + 1)) - 1
      val splitDim = ByteArray(nodes) { -1 }
      val splitValue = ShortArray(nodes)
      val perm = IntArray(n) { it }

      fun split(node: Int, lo: Int, hi: Int) {
        if (hi - lo <= leafSize) return
        val d = widestDimension(src, perm, lo, hi)
        val mid = (lo + hi) ushr 1
        select(src, perm, lo, hi - 1, mid, d)
        splitDim[node] = d.toByte()
        splitValue[node] = src[perm[mid] * DIMS + d]
        split(2 * node + 1, lo, mid)
        split(2 * node + 2, mid, hi)
      }
      split(0, 0, n)

      val vectors = ShortArray(n * DIMS)
      for (p in 0 until n) System.arraycopy(src, perm[p] * DIMS, vectors, p * DIMS, DIMS)
      return KdTreeKnn(vectors, perm, data.fraud, splitDim, splitValue, leafSize)
    }

    private fun widestDimension(v: ShortArray, perm: IntArray, lo: Int, hi: Int): Int {
      val min = IntArray(DIMS) { Int.MAX_VALUE }
      val max = IntArray(DIMS) { Int.MIN_VALUE }
      for (p in lo until hi) {
        val base = perm[p] * DIMS
        for (d in 0 until DIMS) {
          val x = v[base + d].toInt()
          if (x < min[d]) min[d] = x
          if (x > max[d]) max[d] = x
        }
      }
      var best = 0
      for (d in 1 until DIMS) if (max[d] - min[d] > max[best] - min[best]) best = d
      return best
    }

    /** *Quickselect* (Hoare): reordena perm[lo..hi] para que perm[k] tenha o valor da posição k ordenada em [d]. */
    private fun select(v: ShortArray, perm: IntArray, lo0: Int, hi0: Int, k: Int, d: Int) {
      var lo = lo0
      var hi = hi0
      while (lo < hi) {
        val pivot = v[perm[(lo + hi) ushr 1] * DIMS + d]
        var i = lo
        var j = hi
        while (i <= j) {
          while (v[perm[i] * DIMS + d] < pivot) i++
          while (v[perm[j] * DIMS + d] > pivot) j--
          if (i <= j) {
            val t = perm[i]
            perm[i] = perm[j]
            perm[j] = t
            i++
            j--
          }
        }
        if (k <= j) hi = j else if (k >= i) lo = i else return
      }
    }
  }
}
```

`knn/KnnVariant.kt`:

```kotlin
package dev.handson.fraudlab.knn

/** As buscas do lab, na ordem em que nascem no GUIA ([step]). [id] é o nome na CLI e em `FRAUDLAB_VARIANT`. */
enum class KnnVariant(val id: String, val step: Int) {
  NAIVE("naive", 3),
  FLAT("flat", 8),
  INT16("int16", 9),
  PARTITION("partition", 10),
  KDTREE("kdtree", 11),
  IVF("ivf", 12),
  MAPPED("kdtree-mmap", 13),
  ;

  companion object {
    fun of(id: String): KnnVariant =
      entries.firstOrNull { it.id == id }
        ?: throw IllegalArgumentException("variante desconhecida: \"$id\" (use ${entries.joinToString { it.id }})")
  }
}
```

`knn/Engines.kt`:

```kotlin
package dev.handson.fraudlab.knn

import dev.handson.fraudlab.dataset.FlatDataset
import dev.handson.fraudlab.dataset.Int16Dataset
import dev.handson.fraudlab.dataset.JsonReferences
import dev.handson.fraudlab.fraud.FraudDetector
import dev.handson.fraudlab.fraud.MccRisk
import dev.handson.fraudlab.fraud.Normalization
import dev.handson.fraudlab.fraud.Vectorizer
import dev.handson.fraudlab.rinha.RinhaFiles
import java.nio.file.Path

/** Monta a busca de cada variante a partir dos arquivos. É o único lugar que conhece todas. */
object Engines {
  fun load(variant: KnnVariant, files: RinhaFiles): Knn = when (variant) {
    KnnVariant.NAIVE -> NaiveKnn(JsonReferences.load(files.references))
    KnnVariant.FLAT -> FlatKnn(FlatDataset.load(files.references))
    KnnVariant.IVF -> IvfKnn.build(
      Int16Dataset.read(files.data(Int16Dataset.FILE)),
      IvfIndex.read(files.data(IvfIndex.FILE)),
      System.getenv("FRAUDLAB_NPROBE")?.toInt() ?: IvfKnn.NPROBE,
    )
    KnnVariant.MAPPED -> MappedKdTree.open(files.data(MappedKdTree.FILE))
    else -> build(variant, Int16Dataset.read(files.data(Int16Dataset.FILE)))
  }

  /** Monta a variante sobre referências já em int16 (o `crescimento` usa com recortes do dataset). */
  fun build(variant: KnnVariant, data: Int16Dataset): Knn = when (variant) {
    KnnVariant.INT16 -> Int16Knn(data)
    KnnVariant.PARTITION -> PartitionedKnn.build(data)
    KnnVariant.KDTREE -> KdTreeKnn.build(data)
    KnnVariant.IVF -> IvfKnn.build(data, IvfIndex.train(data))
    KnnVariant.NAIVE, KnnVariant.FLAT -> throw IllegalArgumentException("${variant.id} lê o json.gz: use load")
    KnnVariant.MAPPED -> throw IllegalArgumentException("${variant.id} lê o ${MappedKdTree.FILE}: use prepare e load")
  }

  /** Pré-processamento (`lab preprocessar`, no build da imagem): grava o que a variante lê no startup. */
  fun prepare(variant: KnnVariant, files: RinhaFiles): Path? = when (variant) {
    KnnVariant.INT16 -> Int16Dataset.fromJson(files.references).write(files.data(Int16Dataset.FILE))
    KnnVariant.IVF -> IvfIndex.train(Int16Dataset.read(files.data(Int16Dataset.FILE))).write(files.data(IvfIndex.FILE))
    // Folha 8, não 32: o `lab folhas` mostrou mediana e p99 ~20% menores (menos distâncias pagam os nós a mais).
    KnnVariant.MAPPED -> KdTreeKnn.build(Int16Dataset.read(files.data(Int16Dataset.FILE)), leafSize = 8)
      .write(files.data(MappedKdTree.FILE))
    else -> null
  }

  fun vectorizer(files: RinhaFiles): Vectorizer =
    Vectorizer(Normalization.load(files.normalization), MccRisk.load(files.mccRisk))

  fun detector(variant: KnnVariant, files: RinhaFiles): FraudDetector =
    FraudDetector(vectorizer(files), load(variant, files))
}
```

</details>

`knn/MappedKdTreeTest.kt` (teste):

```kotlin
package dev.handson.fraudlab.knn

import dev.handson.fraudlab.dataset.Int16Dataset
import java.nio.file.Files
import kotlin.test.Test

class MappedKdTreeTest {
  @Test
  fun agreesWithTheOracle() {
    val dir = Files.createTempDirectory("kdtree")
    try {
      var i = 0
      assertSameAsOracle(seed = 13, cases = 200) {
        MappedKdTree.open(KdTreeKnn.build(Int16Dataset.of(it), leafSize = 4).write(dir.resolve("t${i++}.bin")))
      }
    } finally {
      dir.toFile().deleteRecursively()
    }
  }
}
```

Em `api/src/main/resources/application.properties`, acrescente `kdtree-mmap` à lista do comentário da variante.

🔬 `make data` (agora gera `kdtree.bin`, 97 MB) e `make bench EXP=bench ARGS="--variantes kdtree,kdtree-mmap --consultas 2000"`: kdtree heap 95 MB, carga 1,0 s; **kdtree-mmap heap 0,8 MB, carga 17–32 ms**, mediana na mesma faixa (78–88 µs). Acurácia completa: 0 divergências.

### 13.2 A primeira medição no ambiente real

O compose passa a usar `kdtree-mmap` como padrão. Para ver o ponto de partida sem nenhum ajuste, suba com as opções antigas e meça com o perfil oficial: `JAVA_OPTS=-XX:MaxRAMPercentage=75 TOMCAT_THREADS=200 make up` e depois `make load` (1 → 900 req/s em 120 s).

💥 **Resultado real 🔬 (sem nenhum ajuste, medido antes do AOT cache de 13.4):** `api1` e `api2` **OOMKilled** no meio do teste; 21.319 chegadas descartadas, `final=-6000`. Em repouso as APIs já usavam 125 de 160 MB; sob carga, 200 threads do Tomcat e o heap padrão estouraram o limite.

Segundo 💥, desta vez no **cliente**: ao rodar `JAVA_OPTS="-Xmx48m …" make load` para mandar as flags ao compose, o gerador de carga morreu com `OutOfMemoryError` ao ler o `test-data.json`. O script de partida que o Gradle gera (`application`) também lê `JAVA_OPTS`. Passe as flags da API só para o compose (`env -u JAVA_OPTS` no cliente).

### 13.3 JVM e Tomcat do tamanho do contêiner

Heap pequeno e fixo (os dados estão fora dele), SerialGC (com 0,45 CPU não há núcleo sobrando para GC concorrente), pilhas finas e 16 threads no Tomcat (o trabalho é CPU; 200 threads só gastam memória):

| Configuração | p99 | final | Observação |
|---|---|---|---|
| sem ajuste | 2001,9 ms | -6000 | OOMKilled |
| SerialGC, heap 48 MB, 16 threads | 18,2 ms | 4740 | 0 erros |
| + keepalive nginx → APIs | 17,5 ms | 4757 | dentro do ruído |

Para enxergar a memória de verdade, meça **uma** API com folga (300 MB) e NMT, separando `anon` (do processo) e `file` (page cache) no `memory.stat` do cgroup 🔬: pico de **168 MB anônimos** com heap de 48 MB. O que não é heap (~100 MB: code cache 20, metaspace, símbolos, CDS) é o problema. As páginas do `kdtree.bin` quase não aparecem (9 MB de `file`): já estavam no page cache, contadas para quem as leu primeiro.

| Sonda (1 API, 1 → 450 req/s) | pico cgroup | p99 | |
|---|---|---|---|
| heap 32, só C1 (`-XX:TieredStopAtLevel=1`) | 123 MB | **894 ms** | 💥 o código do C1 não dá conta de 0,45 CPU |
| heap 32, C1 + C2, code cache 16 MB | 153 MB | 18,4 ms | 7 MB de folga |
| idem + **AOT cache** | **141 MB** | 21,1 ms | metaspace 38 → 4,6 MB; startup 5,3 → 1,8 s |

### 13.4 AOT cache (JDK 25)

O AOT cache guarda as classes já carregadas e ligadas num arquivo, criado num **treino** durante o build da imagem; em produção, `-XX:AOTCache=app.aot` mapeia esse arquivo. O jar do Spring Boot precisa ser extraído (o cache exige um classpath de jars comuns):

`infra/aot-train.sh`:

```bash
#!/bin/sh
# Treino do AOT cache (passo 13), rodado no build da imagem: sobe a API, exercita /ready e /fraud-score e encerra.
# Ao sair, a JVM grava app.aot com as classes já carregadas e ligadas; em produção, -XX:AOTCache=app.aot as mapeia
# direto do arquivo (startup mais rápido e menos metaspace anônimo por contêiner).
set -eu
java -XX:AOTCacheOutput=app.aot $TRAIN_OPTS -jar api.jar &
pid=$!
i=0
until wget -q -O /dev/null http://localhost:9999/ready; do
  i=$((i + 1))
  [ "$i" -lt 240 ] || { echo "a API não ficou pronta no treino"; exit 1; }
  sleep 0.5
done
for round in 1 2 3 4 5 6 7 8 9 10; do
  while IFS= read -r body; do
    wget -q -O /dev/null --header 'Content-Type: application/json' --post-data "$body" http://localhost:9999/fraud-score
  done < /data/train.jsonl
done
kill -TERM "$pid"
wait "$pid" || true
test -s app.aot
```

`api/Dockerfile`:

```
# syntax=docker/dockerfile:1
# A imagem da API (passo 13). Entram prontos: o jar (`./gradlew :api:bootJar`), os binários de data/ (`make data`)
# e os JSONs de normalização, pelo contexto adicional "rinha" (docker-compose.yml). No build:
#   1. o jar do Spring Boot é extraído (o AOT cache exige um classpath de jars comuns, não o jar aninhado);
#   2. um treino curto grava o AOT cache (infra/aot-train.sh).
FROM eclipse-temurin:25.0.5.1_2-jre-alpine
WORKDIR /app
ENV RINHA_DIR=/rinha FRAUDLAB_DATA=/data
COPY --from=rinha resources/normalization.json resources/mcc_risk.json /rinha/resources/
COPY data/ /data/
COPY api/build/libs/api.jar /tmp/api.jar
RUN java -Djarmode=tools -jar /tmp/api.jar extract --destination /app && rm /tmp/api.jar
COPY infra/aot-train.sh /tmp/
RUN FRAUDLAB_VARIANT=kdtree-mmap TRAIN_OPTS="-XX:+UseSerialGC -Xmx64m" sh /tmp/aot-train.sh && rm /tmp/aot-train.sh
EXPOSE 9999
ENTRYPOINT ["sh", "-c", "exec java -XX:AOTCache=app.aot $JAVA_OPTS -jar api.jar"]
```

O alvo `make data` passa a gerar `int16` + `kdtree-mmap` e os payloads de treino:

`Makefile`:

```
.PHONY: list run test lint install bench api data load k6 images up down logs stats

# Experimentos do núcleo: make run EXP=acuracia ARGS="--variante kdtree"
EXP ?= instrumentos
ARGS ?=
# Variante da busca vetorial na API local: make api VARIANT=kdtree
VARIANT ?= naive

list:
	./gradlew -q :core:run

run:
	./gradlew -q :core:run --args="$(EXP) $(ARGS)"

test:
	./gradlew test

# allWarningsAsErrors já roda na compilação.
lint:
	./gradlew compileKotlin compileTestKotlin

# Binários fora do Gradle: códigos de saída reais, sem o tempo de configuração do Gradle.
install:
	./gradlew -q :core:installDist :loadtest:installDist

bench: install
	core/build/install/lab/bin/lab $(EXP) $(ARGS)

# A API local, sem Docker, na porta 9999 (passo 4).
api:
	FRAUDLAB_VARIANT=$(VARIANT) ./gradlew -q :api:bootRun

# Pré-processamento das referências para data/ (passo 9). A partir do passo 13, a imagem precisa de
# int16 + kdtree-mmap e dos payloads de treino do AOT cache (um JSON por linha).
data: install
	core/build/install/lab/bin/lab preprocessar --variantes int16,kdtree-mmap $(ARGS)
	jq -c '.[]' "$${RINHA_DIR:-../..}/resources/example-payloads.json" > data/train.jsonl

# O gerador de carga deste projeto (passos 5 e 6): make load ARGS="--modelo aberto"
load: install
	loadtest/build/install/loadtest/bin/loadtest $(ARGS)

# O teste oficial (k6) rodando num contêiner, contra a porta 9999 (passo 6).
k6:
	infra/k6.sh

# Docker: imagem da API e o ambiente da Rinha (nginx + 2 APIs) com os limites oficiais (passo 7).
images:
	./gradlew -q :api:bootJar && docker compose -f infra/docker-compose.yml build

up: images
	docker compose -f infra/docker-compose.yml up -d

down:
	docker compose -f infra/docker-compose.yml down

logs:
	docker compose -f infra/docker-compose.yml logs -f

stats:
	docker stats --no-stream
```

🔬 No build: `AOTCache creation is complete: app.aot 70778880 bytes`.

### 13.5 Perfil antes de otimizar o código

A pergunta "onde está o p99?" tem duas metades: o ambiente e o código.
- **O piso do ambiente** 🔬: um nginx que responde um JSON fixo, com os mesmos limites e o mesmo caminho de rede (macOS → VM do Docker): **p99 2,0 ms** (p50 0,92 ms). Abaixo disso, nenhuma otimização da API aparece.
- **O perfil da API** 🔬 (JFR, 504 amostras sob carga): `MappedKdTree$Search.scan` em 311 como topo da pilha e a busca inteira em **71%** da CPU; Jackson ~5%, Tomcat ~14%. A otimização vai na busca.

Duas mudanças na busca, medidas com o `lab`:
1. *Early abandon* no `scan` (já no `MappedKdTree` acima): mediana 88 → 78–84 µs, dentro do ruído.
2. Tamanho da folha, com um experimento novo:

`experiments/LeafExperiment.kt`:

```kotlin
package dev.handson.fraudlab.experiments

import dev.handson.fraudlab.dataset.Int16Dataset
import dev.handson.fraudlab.instrument.Counters
import dev.handson.fraudlab.instrument.formatNanos
import dev.handson.fraudlab.knn.DISTANCES
import dev.handson.fraudlab.knn.Engines
import dev.handson.fraudlab.knn.KdTreeKnn
import dev.handson.fraudlab.knn.NODES
import dev.handson.fraudlab.lab.Env
import dev.handson.fraudlab.lab.intOption
import dev.handson.fraudlab.lab.option
import dev.handson.fraudlab.rinha.RinhaFiles
import dev.handson.fraudlab.rinha.TestData
import java.util.Locale

/**
 * `lab folhas [--tamanhos 8,16,…] [--consultas N]`: o tamanho da folha da KD-tree. Folha pequena poda mais (menos
 * distâncias), mas visita mais nós (mais desvios e recursão); folha grande varre em sequência, que o processador
 * adora. O ponto bom é medido, não adivinhado.
 */
internal fun leaves(env: Env) {
  val files = RinhaFiles.locate()
  val sizes = (env.option("tamanhos") ?: "4,8,16,32,64,128,256").split(",").map { it.trim().toInt() }
  val n = env.intOption("consultas", 2000)
  val vectorizer = Engines.vectorizer(files)
  val queries = TestData.load(files.testData).entries.take(n).map { vectorizer.vectorize(it.request) }
  val data = Int16Dataset.read(files.data(Int16Dataset.FILE))

  env.out.println(String.format(Locale.ROOT, "%6s %10s %10s %10s %14s %10s", "folha", "montagem", "mediana", "p99", "dist/consulta", "nós"))
  for (leaf in sizes) {
    val start = System.nanoTime()
    val knn = KdTreeKnn.build(data, leaf)
    val build = System.nanoTime() - start
    for (q in queries.take(200)) knn.nearest(q)
    val c = Counters()
    val times = LongArray(n)
    for (i in 0 until n) {
      val t0 = System.nanoTime()
      knn.nearest(queries[i], c)
      times[i] = System.nanoTime() - t0
    }
    times.sort()
    env.out.println(
      String.format(
        Locale.ROOT, "%6d %10s %10s %10s %14d %10d",
        leaf, formatNanos(build), formatNanos(times[n / 2]), formatNanos(times[n * 99 / 100]), c[DISTANCES] / n, c[NODES] / n,
      ),
    )
  }
}
```

Registre no fim da lista: `Experiment("folhas", 13, "tamanho da folha da KD-tree: distâncias × nós × latência", ::leaves),`.

🔬 `make bench EXP=folhas`:

| folha | mediana | p99 | distâncias | nós |
|---|---|---|---|---|
| 4 | 61 µs | 191 µs | 4.534 | 5.437 |
| **8** | **61 µs** | **201 µs** | 6.375 | 3.857 |
| 32 | 73 µs | 247 µs | 13.030 | 1.952 |
| 256 | 137 µs | 508 µs | 38.936 | 679 |

Folha 8 (a 4 empata, com árvore maior): ~20% melhor que 32. É o que o `Engines.prepare` usa.

### 13.6 GC e code cache

Com folha 8 e heap 48 MB, o p99 caiu para **9,65 ms** (`final=5016`). O log de GC (`-Xlog:gc`) mostrou o resto 🔬: `Pause Full (CodeCache GC Threshold)` de até **67 ms**, 10 vezes. O code cache de 16 MB era pequeno e a JVM disparava GCs completos para liberar código compilado.

| Configuração | p99 | final | GC |
|---|---|---|---|
| code cache 16 MB | 9,65 ms | 5016 | 10 *full*, maior 67 ms |
| **code cache 32 MB** | **9,14 / 8,66 ms** | **5039 / 5063** | 4 *full*, maior 21 ms |
| 💥 `-XX:-UseCodeCacheFlushing` | 2001,9 ms | -3752 | api1 **OOMKilled** |
| 💥 threads virtuais (`VIRTUAL=true`) | 13,5 ms | 4871 | pior para trabalho de CPU |

A configuração final fica no compose, com o porquê de cada flag:

`infra/docker-compose.yml`:

```yaml
# O ambiente da Rinha: 1 load balancer + 2 APIs em round-robin, rede bridge, porta 9999,
# e a soma dos limites = 1 CPU e 350 MB (docs/br/ARQUITETURA.md).
#   VARIANT=kdtree make up      → escolhe a busca vetorial das APIs
name: fraudlab

x-api: &api
  image: fraudlab-api:dev
  environment:
    FRAUDLAB_VARIANT: ${VARIANT:-kdtree-mmap}
    # Passo 13, cada flag medida: heap pequeno (os dados estão fora dele) e fixo; SerialGC (0,45 CPU não paga GC
    # concorrente); pilhas finas; code cache de 32 MB (com 16, "Pause Full (CodeCache GC Threshold)" de até 67 ms).
    # Ficaram de fora: -XX:TieredStopAtLevel=1 (menos memória, p99 ~900 ms) e -XX:-UseCodeCacheFlushing (OOMKilled).
    JAVA_OPTS: ${JAVA_OPTS:--XX:+UseSerialGC -Xms48m -Xmx48m -Xss256k -XX:MaxMetaspaceSize=64m -XX:ReservedCodeCacheSize=32m}
    SERVER_TOMCAT_THREADS_MAX: ${TOMCAT_THREADS:-16}
    SPRING_THREADS_VIRTUAL_ENABLED: ${VIRTUAL:-false}
  networks: [rinha]
  deploy:
    resources:
      limits:
        cpus: "0.45"
        memory: "160MB"

services:
  api1:
    <<: *api
    build:
      context: ..
      dockerfile: api/Dockerfile
      additional_contexts:
        rinha: ${RINHA_DIR:-../../..}
  api2:
    <<: *api
    pull_policy: never # a imagem é a mesma que o api1 constrói
  lb:
    image: nginx:1.30.9-alpine
    volumes:
      - ./nginx.conf:/etc/nginx/nginx.conf:ro
    ports:
      - "9999:9999"
    depends_on: [api1, api2]
    networks: [rinha]
    deploy:
      resources:
        limits:
          cpus: "0.10"
          memory: "30MB"

networks:
  rinha:
    driver: bridge
```

`infra/nginx.conf`:

```
# O load balancer só distribui (round-robin): não lê o corpo nem decide nada (docs/br/ARQUITETURA.md).
worker_processes 1;

events {
  worker_connections 1024;
}

http {
  access_log off;

  upstream api {
    server api1:9999;
    server api2:9999;
    keepalive 64; # conexões reaproveitadas com as APIs (passo 13): sem um handshake TCP por requisição
  }

  server {
    listen 9999;
    location / {
      proxy_pass http://api;
      proxy_http_version 1.1; # keepalive com o upstream exige HTTP/1.1…
      proxy_set_header Connection ""; # …e não repassar o "Connection: close"
    }
  }
}
```

### 13.7 O k6 oficial na configuração final

`make up` e `make k6` 🔬: **p99 5,91 ms, 0 erros HTTP, 24.037 TP e 30.022 TN, `final_score: 5228.45`**. O nosso gerador, na mesma pilha, mede 8,66 ms: ele roda no macOS e passa pelo encaminhamento de porta do Docker Desktop; o k6 roda dentro da VM, mais perto das APIs. Compare sempre com o mesmo gerador, e saiba qual piso cada um tem.

✅ **Como verificar**
- `./gradlew test` → 48 verdes.
- `make data && make up && make load`: 0 erros, p99 de um dígito em ms, `make stats` com as APIs abaixo de 135 MB.
- `make k6`: `final_score` acima de 5000.
- Para medir o throttling: `docker exec fraudlab-api1-1 cat /sys/fs/cgroup/cpu.stat` depois do teste (🔬 ~70 de 1.258 períodos limitados).

🎤 **Pergunta de entrevista:** [Q17](../02_perguntas_e_respostas.md#q17) (mmap), [Q18](../02_perguntas_e_respostas.md#q18) (JVM em 160 MB), [Q19](../02_perguntas_e_respostas.md#q19) (throttling), [Q20](../02_perguntas_e_respostas.md#q20) (perfil), [Q21](../02_perguntas_e_respostas.md#q21) (threads virtuais), [Q22](../02_perguntas_e_respostas.md#q22) (piso e gerador).

☑️ **Checklist do passo 13**
- [ ] Criei `MappedKdTree.kt`, `LeafExperiment.kt`, `infra/aot-train.sh` e o teste; atualizei `KdTreeKnn`, `KnnVariant`, `Engines`, o registro, o `Dockerfile`, o compose, o nginx e o `Makefile`.
- [ ] 48 testes verdes.
- [ ] Vi pelo menos dois 💥 deste passo (OOMKilled sem ajuste, C1, flushing desligado).
- [ ] Medi o piso do ambiente e o perfil da API antes de mexer no código.
- [ ] Rodei o k6 oficial na configuração final e anotei o `final_score`.

---

## Passo 14 — Bônus staff
<a id="passo-14"></a>

Variações sem código completo (dica + critério de pronto), ligadas às perguntas [Staff].

### 14.1 Imagem linux/amd64 para a submissão
A Rinha roda em `linux-amd64`; o M-series gera arm64. `docker buildx build --platform linux/amd64 -f api/Dockerfile --build-context rinha=../.. -t <usuario>/fraudlab-api:1 .` — o treino do AOT cache roda emulado (lento) e gera um cache para amd64 (o cache é da plataforma em que foi criado). **Pronto quando:** `docker image inspect` mostra `amd64`, o contêiner sobe numa máquina amd64 e o log não traz avisos de AOT cache inválido. · [Q25](../02_perguntas_e_respostas.md#q25)

### 14.2 GraalVM Native Image × JVM com AOT cache
Monte a mesma API com Spring Boot + GraalVM (`nativeCompile`). **Meça:** RSS em repouso e sob carga, tempo até `/ready`, p99 com 0,45 CPU (sem JIT: o código é compilado antes, sem perfil de execução, a menos que se use PGO). **Pronto quando:** você tem a tabela JVM+AOT × nativo e sabe dizer o que cada um ganha. · [Q25](../02_perguntas_e_respostas.md#q25)

### 14.3 SIMD com a Vector API
O `scan` da folha soma 14 diferenças ao quadrado: cabe num registrador de 256 bits (16 × `short`). Reescreva com `jdk.incubator.vector` (`--add-modules jdk.incubator.vector`), compare com `lab folhas` e com o perfil. **Pronto quando:** o resultado continua idêntico ao oráculo (rode os testes de propriedade) e você mediu o ganho real, inclusive com 0,45 CPU.

### 14.4 Escala: 300 milhões de referências, atualizadas todo dia
10× não cabe mais em memória de uma máquina pequena. Desenhe: *sharding* por partição discreta (passo 10), réplicas de leitura, índice reconstruído fora da linha de produção e trocado atomicamente (o `kdtree.bin` versionado), e quando o aproximado (HNSW, com o quanto de memória) passa a valer. **Pronto quando:** o desenho tem números (bytes por vetor, QPS por núcleo dos passos 11–13, custo da reconstrução). · [Q24](../02_perguntas_e_respostas.md#q24)

### 14.5 Produção de verdade
Métricas: p99 por instância, taxa de *fallback*, distribuição do `fraud_score`, deriva dos vetores de entrada em relação às referências (o modelo envelhece), tempo de carga do índice. Rollout de um índice novo atrás de *feature flag* comparando decisões com o anterior (*shadow*). **Pronto quando:** você escreveu os alertas e o runbook de "o p99 subiu". · [Q26](../02_perguntas_e_respostas.md#q26)

### 14.6 Perguntas para treinar em voz alta
1. "O p99 dobrou depois do último deploy e o código da busca não mudou. Investigue." (comece pelo piso, pelo `cpu.stat` e pelo log de GC)
2. "Um colega quer trocar a KD-tree por HNSW 'porque é o estado da arte'. Dê um parecer."
3. Code review: [Q23](../02_perguntas_e_respostas.md#q23).

☑️ **Checklist do passo 14**
- [ ] Fiz pelo menos uma das variações 14.1–14.3 e medi.
- [ ] Respondi as perguntas de 14.6 em voz alta, com os números deste projeto.

---

## Checklist final

- [ ] Vi o naive estourar o heap (passo 2), o contêiner (passo 7) e o *timeout* (passos 5–6), e sei o porquê de cada um.
- [ ] Vi o modelo fechado esconder uma pausa que o modelo aberto mostra (passo 6).
- [ ] Medi naive → flat → int16 → partição → KD-tree: de ~800 ms para ~60 µs por consulta, sempre com 0 divergências do oráculo (passos 8–13).
- [ ] Vi um teste de propriedade passar com um bug e um teste adversarial pegá-lo (passo 11).
- [ ] Sei por que o aproximado perdeu para o exato aqui (passo 12).
- [ ] Coloquei a solução em 2 × 160 MB com mmap, AOT cache e flags medidas, e o k6 oficial deu 5228 pontos (p99 5,91 ms, 0 erros) (passo 13).
- [ ] 48 testes verdes.
- [ ] Consigo contar a história do projeto (problema → medição → causa → correção → validação → números) em 3 minutos.
