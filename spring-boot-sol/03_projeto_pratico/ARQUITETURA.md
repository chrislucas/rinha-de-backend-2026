# ARQUITETURA: Fraud Lab (detecção de fraude por busca vetorial, Rinha de Backend 2026)

> Padrões gerais: [`create-lab-handson/software/ARQUITETURA_SOFTWARE.md`](/Users/christoffer/Documents/medium-android-interview/create-lab-handson/software/ARQUITETURA_SOFTWARE.md) (biblioteca + CLI de experimentos), [`create-lab-handson/backend/ARQUITETURA_BACKEND.md`](/Users/christoffer/Documents/medium-android-interview/create-lab-handson/backend/ARQUITETURA_BACKEND.md) (servidor) e, para a linguagem, [`software/LINGUAGENS.md`](/Users/christoffer/Documents/medium-android-interview/create-lab-handson/software/LINGUAGENS.md).
> Aqui: o que foi escolhido **neste** projeto, por quê, e o que mudaria se ele virasse um serviço de verdade.

---

## 1. Tipo, linguagem e projeto

| Item | Escolha | Evidência / motivo |
|---|---|---|
| Tipo | algoritmo (busca KNN) + backend (API sob limites) + ferramenta (gerador de carga) | o pedido: "solução brute force evoluindo até algo eficiente" + "testar a eficiência com teste de performance de requisições" |
| Linguagem e versão | Kotlin 2.5.0, JDK 25 (toolchain), Gradle 9.9.3 | a pasta `spring-boot-sol/` e o template `rinha-backend-2026-fraud-detection/` (Kotlin + Spring Boot); JDK 25 pela API de memória externa (final no 22) e pelo AOT cache (JEP 483/514/515) |
| Framework | Spring Boot 4.2.0 (Spring MVC, Tomcat 11, Jackson 3) | o template; o BOM entra como `platform()`, não pelo plugin de *dependency management*, para não rebaixar o Kotlin 2.5 |
| Testes, lint | kotlin.test (JUnit 6) + `forAll` com oráculo; `@WebMvcTest`; `allWarningsAsErrors` | |
| Bibliotecas além da padrão | Jackson 3 (JSON, inclusive em *streaming*), HdrHistogram 2.2.2 (latências do gerador) | nada de fastutil/commons-compress: `GZIPInputStream` e arrays primitivos bastam |
| Infraestrutura | Docker Compose: nginx 1.30.9 + 2 APIs (`eclipse-temurin:25.0.5.1_2-jre-alpine`), k6 2.4.0 num contêiner | `docs/br/ARQUITETURA.md` da Rinha |

## 2. Estrutura

```
03_projeto_pratico/
├── core/                                  biblioteca + CLI `lab` (sem Spring)
│   └── src/main/kotlin/dev/handson/fraudlab/
│       ├── lab/ instrument/               ✅ CLI e instrumentos do kit
│       ├── rinha/                         ✅ arquivos da Rinha, JSON, test-data, pontuação oficial
│       ├── fraud/                         ✅ Transaction · passo 1 Vectorizer · passo 3 FraudDetector
│       ├── dataset/                       passo 2 Reference · 8 ReferenceStream, FlatDataset · 9 Int16Dataset
│       ├── knn/                           passo 3 Knn, NaiveKnn, Engines · 8 TopK, FlatKnn · 9 Int16Knn
│       │                                  · 10 PartitionedKnn · 11 KdTreeKnn · 12 IvfKnn · 13 MappedKdTree
│       └── experiments/                   ✅ registro · um experimento por passo
├── api/                                   Spring Boot (depende de :core)
│   ├── Dockerfile                         passo 7 · 9 (data/) · 13 (jar extraído + AOT cache)
│   └── src/main/kotlin/dev/handson/fraudlab/api/
│       ├── FraudController.kt             ✅ /ready · passo 4 /fraud-score com fallback
│       └── EngineHolder.kt, EngineConfig  passo 4 (carga assíncrona, readiness)
├── loadtest/                              gerador de carga (depende de :core para a pontuação)
│   └── …/loadtest/                        passo 5 HttpTarget, LoadStats, ClosedLoop · 6 ArrivalSchedule, OpenLoop, ResultsJson
├── infra/                                 passo 6 k6.sh · 7 docker-compose.yml, nginx.conf · 13 aot-train.sh
└── data/  results/                        gerados (`make data`, `make load`), fora do git
```

### Por que três módulos, e o núcleo sem Spring?

A busca é o assunto e precisa ser medida sem servidor no meio: a CLI `lab` roda as variantes direto (benchmark numa thread, acurácia em paralelo, crescimento, trace). A API só monta o detector (`Engines.detector`) e o expõe. O gerador de carga reaproveita `rinha/Scoring.kt` e `rinha/TestData.kt` do núcleo para calcular **a mesma pontuação** do `test.js` oficial. Assim, os três concordam por construção.

### Por que uma interface `Knn` e um `when` em `Engines`, e não injeção de dependência?

Sete variantes trocáveis por uma variável de ambiente (`FRAUDLAB_VARIANT`), com o mesmo contrato (índices em ordem de distância, desempate pelo menor índice) para que o oráculo compare índice a índice. `Engines` é o único lugar que conhece todas; o `when` sobre o `enum` é exaustivo (o compilador avisa quando uma variante nova não foi ligada).

## 3. Onde mora cada mecanismo do tema

| Mecanismo | Camada | Arquivo | Complexidade | Teste que o prova |
|---|---|---|---|---|
| Vetorização (14 dims, clamp, -1, round4, segunda = 0) | núcleo | `fraud/Vectorizer.kt` | O(d) | vetores da documentação (passo 1) |
| Oráculo: todas as distâncias + ordenação | variante | `knn/NaiveKnn.kt` | O(N·d + N log N), aloca N pares | exemplo 3-D e exemplos reais da doc (passo 3) |
| Top-k por (distância, índice) | núcleo | `knn/TopK.kt` | O(k) por candidato, sem alocar | empates em ordem e fora de ordem (passos 8, 10) |
| Força bruta plana | variante | `knn/FlatKnn.kt` | O(N·d), 168 MB contíguos | `forAll` × oráculo, 500 casos (passo 8) |
| Quantização int16 sem perda | dados | `dataset/Int16Dataset.kt` | O(N·d) no pré-processamento, carga ≈ cópia | ida e volta do binário; conferência de 4 casas (passo 9) |
| Poda por partição (caixa por grupo discreto) | variante | `knn/PartitionedKnn.kt` | ~13% de N visitado; counting sort O(N) | `forAll` × oráculo (passo 10) |
| KD-tree exata com limite incremental | variante | `knn/KdTreeKnn.kt` | ~0,2–0,5% de N; montagem O(N log N) | `forAll` × oráculo + caso adversarial de empate na fronteira (passo 11) |
| IVF (k-means + nprobe) | variante aproximada | `knn/IvfKnn.kt` | O(C·d + nprobe·N/C) | com nprobe = C é exato; recall > 0,5 com poucas células (passo 12) |
| KD-tree fora do heap (mmap) | variante | `knn/MappedKdTree.kt` | igual à KD-tree; heap < 1 MB | `forAll` × oráculo (passo 13) |
| Readiness e carga assíncrona | API | `api/EngineHolder.kt` | — | 503 antes de carregar (passo 4) |
| *Fail open* (erro → aprovada) | API | `api/FraudController.kt` | — | detector quebrado → 200 aprovada (passo 4) |
| Modelo aberto, sem omissão coordenada | carga | `loadtest/OpenLoop.kt` | agendador + `sendAsync`, até 250 em voo | pausa de 500 ms aparece no p99 (passo 6) |

## 4. Experimentos da CLI

| Experimento | Passo | Argumentos | O que imprime |
|---|---|---|---|
| `instrumentos` | 0 | `[n]` | demonstração dos instrumentos |
| `vetorizar` | 1 | `-- N` | os vetores dos N primeiros payloads de exemplo |
| `memoria` | 2 | — | tempo e heap de 3M objetos |
| `acuracia` | 3 | `--variante V [--amostra N]` | TP/TN/FP/FN, divergências de `fraud_score`, `score_det` |
| `bench` | 8 | `--variantes a,b [--consultas N] [--aquecimento W]` | carga, heap, mediana, p99, distâncias por consulta |
| `preprocessar` | 9 | `--variantes int16,ivf,kdtree-mmap` | arquivos gerados em `data/` |
| `crescimento` | 10 | `--variantes a,b [--tamanhos …]` | mediana e % de N visitado por tamanho |
| `arvore` | 11 | `--n N --folha F [--consulta i]` | trace da descida e das podas |
| `ivf` | 12 | `[--nprobes …] [--amostra N]` | recall@5, erros, `score_det`, custo por `nprobe` |
| `folhas` | 13 | `[--tamanhos …]` | mediana, p99, distâncias e nós por tamanho de folha |

## 5. Testes deste projeto

| Nível | O quê | Quantos | Ferramenta |
|---|---|---|---|
| exemplo | vetores, distâncias e vizinhos da documentação (corrigidos onde a doc erra), leitura das referências | 12 | kotlin.test |
| unidade | `TopK`: ordem, desempate em qualquer ordem de chegada, menos de k referências | 3 | kotlin.test |
| propriedade × oráculo | Flat, Int16, Partition, KdTree (folha 4 e 32), Mapped, IVF (exato com todas as células; recall com poucas): datasets aleatórios numa grade de 1/8, com empates | 8 × 200–500 casos | `forAll` (semente fixa) |
| adversarial | empate exatamente na fronteira de um corte da KD-tree | 1 × 300 casos | `forAll` |
| formato | ida e volta dos binários int16 e IVF | 2 | |
| borda (HTTP) | `/ready`, `/fraud-score` legit/fraude, JSON quebrado → 400 problem+json, 503, fallback | 6 | `@WebMvcTest`, MockMvc |
| carga | lei de Little no modelo fechado, rampa de 54.060 chegadas, omissão coordenada | 6 | servidor HTTP falso (JDK) |
| instrumentos e pontuação | CLI, contadores, gerador, tabela de pontuação da doc | 10 | (esqueleto) |
| **total** | | **48** | |

**Fora dos testes, de propósito** (🔬 no GUIA): a acurácia completa nas 54.100 entradas (2 min no flat, 1 s na KD-tree), latência e memória (dependem da máquina), o ambiente Docker e o k6. Os testes garantem **exatidão**; os experimentos medem **custo**.

## 6. Medições de referência

MacBook Pro M5 (10 núcleos, 32 GB), macOS, JDK 25.0.2 (Temurin), Docker Desktop.

| Medição | Resultado | Passo |
|---|---|---|
| 3M referências como objetos | 608,7 MB de heap; OOM com `-Xmx350m` | 2 |
| Mediana por consulta (uma thread) | naive 810 ms · flat 8,4 ms · int16 10,1 ms · partition 0,47 ms · kdtree 90 µs (folha 32) · kdtree-mmap 64 µs (folha 8) | 8–13 |
| Acurácia, 54.100 entradas | 0 divergências em todas as variantes exatas; IVF nprobe 16: E = 7, `score_det` 2729 | 8–12 |
| Ambiente Rinha, gerador próprio (1 → 900 req/s) | sem ajuste: OOMKilled, -6000 · final: p99 8,7–9,1 ms, 0 erros, ~5050 | 13 |
| k6 oficial 2.4.0, configuração final | p99 5,91 ms, 0 erros, **5228,45** | 13 |
| Piso do ambiente (nginx estático) | p99 2,0 ms | 13 |

## 7. Desvios conscientes

- **`/fraud-score` responde "aprovada" em erro interno** (*fail open*): a pontuação pesa erro HTTP 5 e fraude aprovada 3. Num antifraude real, a decisão é do negócio e o erro iria para métricas e alertas.
- **O gerador de carga usa `test-data.json`** para montar requisições e conferir respostas. As **APIs nunca o leem**: usar o gabarito como tabela de consulta é proibido pelas regras.
- **Os dados entram na imagem** (`data/kdtree.bin`, ~97 MB) em vez de num volume: a Rinha sobe só as imagens; o pré-processamento é parte do build.
- **Sem métricas nem traces**: o lab mede de fora (gerador, `docker stats`, `cpu.stat`, JFR, NMT). Num serviço real, Micrometer com histogramas de latência por instância.

## 8. Como este projeto escalaria

- **Biblioteca:** `Knn` como API pública com construtor a partir de um `Int16Dataset`, formato binário versionado (já há magia + versão), *fuzzing* contra o oráculo no CI e um benchmark de regressão (`lab bench` comparado com a *baseline*).
- **Produção:** índice reconstruído fora da linha (job), publicado com versão e trocado atomicamente; *shadow traffic* comparando decisões entre índices; p99, taxa de *fallback* e deriva das entradas como SLOs; várias réplicas lendo o mesmo arquivo pelo page cache.
- **Alternativas:** com centenas de milhões de vetores ou dimensão alta, um índice aproximado (HNSW/IVF-PQ: FAISS, pgvector, um banco vetorial) passa a compensar, **se** a perda de exatidão for medida na métrica de negócio (passo 12).
