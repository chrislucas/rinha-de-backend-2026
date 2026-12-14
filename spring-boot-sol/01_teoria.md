# Detecção de fraude por busca vetorial (Rinha de Backend 2026) — Teoria (estado em dezembro/2026)

> Leia antes de [`02_perguntas_e_respostas.md`](02_perguntas_e_respostas.md). Pratique com o [`03_projeto_pratico`](03_projeto_pratico/README.md).
> Fontes: [`../docs/br/`](../docs/br/) ([REGRAS_DE_DETECCAO](../docs/br/REGRAS_DE_DETECCAO.md), [BUSCA_VETORIAL](../docs/br/BUSCA_VETORIAL.md), [API](../docs/br/API.md), [ARQUITETURA](../docs/br/ARQUITETURA.md), [AVALIACAO](../docs/br/AVALIACAO.md), [DATASET](../docs/br/DATASET.md), [FAQ](../docs/br/FAQ.md)), o gerador oficial [`../data-generator/main.c`](../data-generator/main.c), o teste [`../test/test.js`](../test/test.js) e o seu plano [`docs/plano-implementacao.md`](docs/plano-implementacao.md).
> Versões de referência: Kotlin 2.5.0, JDK 25, Spring Boot 4.2.0 (Tomcat 11, Jackson 3), Gradle 9.9.3, k6 2.4.0, nginx 1.30.9.
>
> **🔬** = verificado neste repositório (teste, experimento da CLI `lab`, medição no Docker). Os comandos e as saídas completas estão no [GUIA](03_projeto_pratico/GUIA.md).

---

<a id="s1"></a>
## 1. Visão geral e por que importa

A Rinha de Backend 2026 pede uma API de **detecção de fraude em transações de cartão** que decide por **busca vetorial**: cada transação vira um vetor de 14 números e a resposta vem dos **5 vizinhos mais próximos** entre **3 milhões** de transações de referência já rotuladas. Se 3 ou mais dos 5 são fraude (`fraud_score ≥ 0,6`), a transação é negada.

O problema é pequeno de enunciar e duro de executar, porque três restrições puxam em direções opostas:

| Restrição | De onde vem | O que ela proíbe |
|---|---|---|
| **Exatidão** | o gabarito foi gerado com KNN exato (força bruta) | qualquer atalho que mude um vizinho pode mudar a decisão; cada erro custa pontos |
| **Latência** | a nota usa o **p99**, em escala logarítmica, com corte em 2 s | a força bruta (3M × 14 por consulta) e qualquer pausa longa (GC, fila, CPU limitada) |
| **Recursos** | 1 CPU e 350 MB **somados** para load balancer + ≥ 2 APIs | ter 3M vetores como objetos (~600 MB), JVM "padrão", threads de sobra |

O mesmo triângulo aparece em produção: antifraude, recomendação, busca semântica e deduplicação são KNN com orçamento de latência e de memória. Errar aqui custa caro de formas diferentes: um índice que perde vizinhos aprova fraude (prejuízo direto), um p99 alto estoura o *timeout* do autorizador (a transação cai) e uma JVM que estoura o contêiner é reiniciada no meio do tráfego.

O lab percorre o caminho inteiro: da força bruta ingênua (810 ms por consulta 🔬) até uma KD-tree exata fora do heap (~60 µs 🔬), e de uma API que é morta pelo kernel (OOMKilled 🔬) até p99 de 5,9 ms no k6 oficial com 0 erros 🔬.

<a id="s2"></a>
## 2. Conceitos fundamentais

<a id="s2-1"></a>
### 2.1 O vetor de 14 dimensões

Cada dimensão é normalizada para [0, 1] com corte (`clamp`), a partir das constantes de `resources/normalization.json`:

| # | Dimensão | Fórmula |
|---|---|---|
| 0 | valor | `amount / max_amount` |
| 1 | parcelas | `installments / max_installments` |
| 2 | valor × média do cliente | `(amount / avg_amount) / amount_vs_avg_ratio` |
| 3 | hora (UTC) | `hour / 23` |
| 4 | dia da semana | `dow / 6`, com **segunda = 0** |
| 5 | minutos desde a última transação | `minutes / max_minutes`, ou **-1** sem última transação |
| 6 | km desde a última transação | `km / max_km`, ou **-1** sem última transação |
| 7 | km de casa | `km_from_home / max_km` |
| 8 | transações nas últimas 24 h | `tx_count_24h / max_tx_count_24h` |
| 9 | online | 0 ou 1 |
| 10 | cartão presente | 0 ou 1 |
| 11 | comerciante desconhecido | 1 se não está em `known_merchants` |
| 12 | risco do MCC | tabela `mcc_risk.json` (0,5 se o MCC não está nela) |
| 13 | valor × média do comerciante | `(amount / merchant.avg_amount) / max_merchant_avg_ratio` |

Três detalhes **não** estão na documentação; só o código do gerador (`data-generator/main.c`) os mostra, e cada um muda resultados 🔬 (GUIA passos 1 e 8):
1. O vetor final é **arredondado para 4 casas** (`round4`). Sem isso, 3 de 54.100 consultas mudam de vizinhos e uma fraude passa (`score_det` 3000 → 2819).
2. O dia da semana começa na **segunda = 0** (ISO menos 1). Com domingo = 0, a amostra de 200 já tem 3 erros de decisão.
3. Os minutos desde a última transação saem da diferença em **segundos ÷ 60**, em ponto flutuante, não de minutos inteiros.

O **-1** das dimensões 5 e 6 é um *sentinela*: fica fora de [0, 1] de propósito, para que "sem histórico" fique longe de "histórico com 0 minutos". Tratar como 0 junta dois grupos de comportamento diferente.

<a id="s2-2"></a>
### 2.2 KNN, distância e desempate

- **Distância euclidiana ao quadrado.** A raiz é monótona: não muda a ordem dos vizinhos e custa caro. Toda a busca compara somas de quadrados.
- **k = 5** e `fraud_score = fraudes / 5`, então ele só assume os valores 0; 0,2; 0,4; 0,6; 0,8; 1. Aprovada se `fraud_score < 0,6`.
- **Desempate pelo menor índice.** O rotulador oficial varre as referências em ordem e só substitui um vizinho com `<` estrito, então em empate fica quem apareceu primeiro, o de **menor índice**. Uma implementação que visita as referências fora de ordem (partições, árvores, índices) precisa comparar por **(distância, índice)** para dar o mesmo resultado 🔬 (passo 10: sem isso, uma consulta real muda de 0,6 para 0,8).
- **Oráculo.** A versão ingênua e óbvia é o gabarito de todas as outras: testes de propriedade comparam, índice a índice, cada variante otimizada com ela em milhares de datasets pequenos gerados com semente.

<a id="s2-3"></a>
### 2.3 A pontuação da Rinha

`score_final = score_p99 + score_det`, cada um em [-3000, +3000] ([AVALIACAO.md](../docs/br/AVALIACAO.md)):

- **Latência:** `score_p99 = 1000 · log₁₀(1000 ms / max(p99, 1 ms))`, e -3000 se p99 > 2000 ms. Cada 10× mais rápido vale +1000; abaixo de 1 ms, satura. 🔬 p99 de 5,91 ms → 2228,45.
- **Detecção:** com `E = FP + 3·FN + 5·Err` e `ε = E/N`, `score_det = 1000 · log₁₀(1 / max(ε, 0,001)) − 300 · log₁₀(1 + E)`, e -3000 se mais de 15% das requisições falharem.

Consequências que guiam o projeto inteiro:
1. **Com N = 54.100, o termo da taxa satura** enquanto E ≤ 54 (ε ≤ 0,001). Nessa faixa só a penalidade absoluta conta: 1 erro ponderado custa 90 pontos (300 · log₁₀ 2), 7 custam 271 🔬 (IVF, passo 12), 3 custam 181 🔬 (sem `round4`). **Exatidão vale muito**.
2. **Erro HTTP pesa 5, fraude aprovada pesa 3.** Diante de uma falha interna, responder "aprovada" custa menos que um 500. Daí o *fallback* do passo 4.
3. **O p99 tem corte em 2 s e o k6 tem *timeout* de 2001 ms.** Uma API lenta não perde "um pouco": todas as requisições viram erro, as duas metades vão a -3000 e o total a -6000 🔬.
4. **Entre 1 ms e 10 ms há 1000 pontos.** Depois que a busca fica em microssegundos, o p99 passa a ser decidido por GC, JIT, cota de CPU e rede, não pelo algoritmo (§3.7).

<a id="s2-4"></a>
### 2.4 Modelos de carga: fechado × aberto

| | Modelo fechado | Modelo aberto |
|---|---|---|
| Como gera carga | N usuários virtuais (VUs) em laço: manda, espera, manda | chegadas num horário planejado, independentes das respostas |
| Taxa | se ajusta ao servidor (lento → menos requisições) | fixa (a rampa da Rinha: 1 → 900 req/s em 120 s) |
| Exemplo | k6 `constant-vus`, JMeter com threads | k6 `ramping-arrival-rate` (o `test.js` oficial), wrk2, Gatling `injectOpen` |
| O que esconde | pausas e filas (**omissão coordenada**) | nada; mas precisa de VUs de sobra (`maxVUs` 250: sem VU livre, a chegada é **descartada**) |

**Lei de Little:** concorrência = vazão × latência. No modelo fechado, com 1 VU e 1 s por requisição, a vazão é 1 req/s e o p99 parece "estável" 🔬 (1 VU contra o naive: p99 1,8 s, 0 erros, 2742 pontos). Com 10 VUs, o mesmo servidor dá 100% de erros 🔬.

**Omissão coordenada:** se o servidor para por 500 ms, o modelo fechado simplesmente não manda nada nesse intervalo, e a pausa aparece em **uma** amostra. No modelo aberto, todas as chegadas planejadas para o intervalo esperam, e medir a latência a partir do horário **planejado** revela a pausa 🔬 (passo 6: o teste com pausa de 500 ms tem p99 < 100 ms no fechado e > 250 ms no aberto; com um agendador bloqueante, o "aberto" volta a esconder: p99 3,1 ms).

**Timeout não cancela trabalho:** quando o cliente desiste, o servidor continua processando a requisição até tentar escrever a resposta. Sob sobrecarga, a fila de trabalho abandonado cresce mais rápido que o servidor a esvazia: uma espiral da morte 🔬 (o naive continuou com 300–850% de CPU e 8,5 GB de RSS minutos depois do teste).

<a id="s3"></a>
## 3. Como funciona por dentro

<a id="s3-1"></a>
### 3.1 Força bruta: CPU e memória na JVM

**CPU.** A força bruta calcula N·d = 3M × 14 = 42M diferenças por consulta. O naive ainda aloca 3M pares e ordena tudo: O(N·d + N log N) com ~4,5 s de CPU por consulta 🔬. A mesma conta num laço sobre um array plano, com top-5 por inserção (O(k) por candidato, sem alocar), leva **8,4 ms** 🔬: ~100× sem mudar a complexidade, só por layout e por não ordenar.

**Memória.** Na JVM de 64 bits com *compressed oops*:

| Peça | Bytes |
|---|---|
| `DoubleArray(14)`: cabeçalho 16 + 14 × 8 | 128 |
| objeto `Reference` (cabeçalho + 2 referências, alinhado) | 24 |
| referência na `ArrayList` + folga de crescimento | 4–8 |
| rótulo `String` (compartilhado se for literal/internado; senão, mais ~40–56) | 0–56 |
| **medido** 🔬 | **212 por vetor, 608,7 MB para 3M** |

Os dados úteis são 3M × 14 × 8 = 336 MB em `double` e 168 MB em `float`. Um `FloatArray` único de 42M posições: 168 MB **contíguos**, sem cabeçalho por vetor e com acesso sequencial que o *prefetcher* do processador antecipa.

**Parse.** Ler o `json.gz` como árvore (`readTree`) monta milhões de nós. O *streaming* (`JsonParser`, token a token) só guarda o que o chamador pede: ~1,3 s para os 3M 🔬 contra 2,3 s com objetos.

<a id="s3-2"></a>
### 3.2 Quantização sem perda (int16)

Todos os valores das referências têm 4 casas decimais e estão em [-1, 1]. Multiplicados por 10.000, viram inteiros em [-10.000, 10.000], que cabem num `Short` (±32.767) **sem perda**: o carregador confere `|v × 10⁴ − round(v × 10⁴)| < 10⁻⁶` para cada um dos 42M valores 🔬. A consulta passa pelo mesmo `round4`, então também é exata.

A distância vira aritmética inteira. **Cabe em `Int`?** Só as dimensões 5 e 6 podem ser -1, então a maior diferença é 20.000 nelas e 10.000 nas outras: 2 × 20.000² + 12 × 10.000² = 2,0 × 10⁹ < 2³¹ − 1 ≈ 2,147 × 10⁹. Por pouco, mas cabe; com uma dimensão a mais em [-1, 1], estouraria.

| Representação | Bytes por vetor | 3M | Exata? |
|---|---|---|---|
| objetos `double` | ~212 | 608,7 MB 🔬 | sim |
| `float` | 56 | 168 MB | **não**: 4 casas em float têm erro de ~10⁻⁸; em geral não muda vizinhos, mas empates exatos deixam de ser exatos |
| **int16** | 28 | 83 MB 🔬 | **sim** |
| int8 (escala 1/127) | 14 | 42 MB | não: perde a 3ª casa |

Bônus da representação binária: gravada uma vez (`lab preprocessar`, no build da imagem), carrega em **24–30 ms** 🔬 contra 1,3 s do parse de JSON.

<a id="s3-3"></a>
### 3.3 Poda por limite inferior: partições

Para pular uma referência sem calcular a distância, basta um **limite inferior** dela que já seja maior que a distância do 5º vizinho atual. A forma mais simples usa a estrutura do dado: as dimensões 5 (tem/não tem última transação), 9, 10, 11 e 12 são discretas e separam as 3M referências em ~120 grupos. Cada grupo guarda a sua **caixa** (mínimo e máximo de cada dimensão); a distância da consulta até a caixa,

```
limite(q, caixa) = Σ_d ( q_d < min_d ? min_d − q_d : q_d > max_d ? q_d − max_d : 0 )²
```

nunca passa a distância real a nenhum vetor de dentro. Ordenando os grupos pelo limite e parando quando o limite passa do 5º, a busca visita **13%** de N e cai de 10,1 ms para 0,47 ms 🔬. Dentro de cada grupo, o *early abandon* para a soma de um vetor assim que a parcial passa do 5º (a soma só cresce).

Limitação 🔬 (passo 10, `crescimento`): grupos grandes são varridos inteiros, então o custo ainda cresce com N (6,5 mil distâncias com N = 30 mil; 400 mil com N = 3 milhões).

<a id="s3-4"></a>
### 3.4 KD-tree exata

A KD-tree divide o espaço recursivamente: cada nó escolhe uma dimensão (aqui, a de maior amplitude entre os seus vetores), corta pela **mediana** (*quickselect*, O(n)) e manda metade para cada filho, até folhas de poucos vetores contíguos na memória. Montagem O(N log N): ~1 s para 3M 🔬. Com a árvore implícita (filhos de `i` em `2i+1` e `2i+2`), bastam dois arrays pequenos (dimensão e valor do corte por nó).

**Busca:**
1. Desce pelo lado da consulta até uma folha e a varre, preenchendo o top-5.
2. Na volta, em cada nó, decide se visita o outro lado. A caixa do outro lado está a pelo menos `diff² = (q_d − corte)²` de distância nessa dimensão. A versão **incremental** (Arya e Mount) soma o afastamento de **todas** as dimensões já cortadas no caminho, trocando só a parcela da dimensão atual: `limite' = limite − offset_d² + diff²`. É um limite mais justo, que poda mais.
3. Poda se `limite' > 5º`. Com **`>=`**, um vizinho empatado de índice menor do outro lado se perde: o bug passa em 700 casos aleatórios e nas 54.100 entradas reais (o dataset não tem duplicatas) e só aparece com um teste adversarial 🔬 (passo 11).

**Por que funciona aqui, em 14 dimensões?** A regra prática diz que a KD-tree só compensa com N ≫ 2^d (2¹⁴ = 16 mil), e que em dimensão alta todas as distâncias ficam parecidas e nada é podado (a "maldição da dimensionalidade"). Mas o que importa é a **dimensão intrínseca** do dado: 4 dimensões binárias, uma com 10 valores, várias de baixa cardinalidade e dois grupos (com e sem histórico) bem separados pelo sentinela -1. As primeiras divisões caem nas dimensões discretas (maior amplitude) e isolam regiões densas. Resultado 🔬: **0,45%** de N visitado e 79 µs por consulta com 3M; de 30 mil para 3 milhões (100×), o tempo cresce 3×.

**Tamanho da folha** 🔬 (passo 13, `folhas`): folha pequena poda mais (menos distâncias), mas visita mais nós; folha grande varre em sequência. Aqui, folha 8 dá 61 µs de mediana e 201 µs de p99, contra 73 e 247 com 32.

<a id="s3-5"></a>
### 3.5 Busca aproximada: IVF e HNSW

Quando o exato não cabe no orçamento (dimensão alta, bilhões de vetores), os bancos vetoriais trocam exatidão por velocidade:

- **IVF (inverted file):** k-means divide os vetores em C células; a consulta mede a distância aos C centroides e varre só as `nprobe` mais próximas. Custo O(C·d + nprobe · N/C), previsível. Variantes com **PQ** (*product quantization*) comprimem os vetores para caber em memória (FAISS IVF-PQ).
- **HNSW:** um grafo de "mundo pequeno" em camadas; a busca anda guloso de vizinho em vizinho. Excelente recall × latência, mas o grafo custa memória (M vizinhos × 4 bytes × camadas por vetor: com M = 16, ~130 bytes por vetor **além** dos dados, ~390 MB para 3M) e a construção é cara. Não cabe nos 350 MB da Rinha junto com os dados.

**A métrica certa não é o recall** 🔬 (passo 12): com 1024 células, nprobe = 16 dá recall@5 de 0,9999 e mesmo assim 7 erros ponderados, -271 pontos (§2.3). Para empatar em exatidão, nprobe ≥ 64, já 8× mais lento que a KD-tree exata. Aqui, o aproximado perde nas duas frentes.

<a id="s3-6"></a>
### 3.6 A JVM dentro de um contêiner pequeno

**Ergonomia.** Sem flags, a JVM lê os limites do cgroup e escolhe:
- o **GC**: com menos de 2 CPUs ou menos de ~1,8 GB, ela não se considera "máquina servidor" e usa **SerialGC** 🔬;
- o **heap máximo**: `MaxRAMPercentage` (25%) da memória, **exceto** em pouca memória, quando o teto passa a ser o **`MinRAMPercentage`** (50%). O nome engana: não é um mínimo. 🔬 Com 160 MB e `-XX:MaxRAMPercentage=75`, `MaxHeapSize` = 80 MiB.
- as gerações (SerialGC): a velha fica com ~2/3 do heap, e um array grande tem de caber numa geração. 83 MB de int16 não cabem num heap de 80 MB.

**O que não é heap** 🔬 (NMT, Spring Boot 4 + Tomcat, passo 9): metaspace 35 MB, CDS 13, code cache 12–20, símbolos 9, arenas do compilador 7,5, classes 6, pilhas das threads. São ~90–100 MB **antes** de qualquer dado. Com 160 MB por API, o heap útil fica em ~50–70 MB.

**Quando estoura:** o kernel mata o processo (`OOMKilled`, código 137). Não há `OutOfMemoryError`, stack trace nem log da JVM: só `docker inspect` mostra. Para medir, use um contêiner com folga e leia `memory.stat` do cgroup (`anon` = do processo, `file` = page cache) e o NMT (`-XX:NativeMemoryTracking=summary`).

**Dados fora do heap (mmap).** A API de memória externa (`FileChannel.map(…, Arena)` → `MemorySegment`, final no Java 22) mapeia o arquivo pronto do índice no espaço do processo. As páginas são do **page cache**: o kernel as traz quando a busca toca, pode descartá-las sob pressão (são relidas do arquivo, não viram OOM) e as divide entre processos que mapeiam o **mesmo arquivo** (duas APIs da mesma imagem leem as mesmas páginas da camada). O heap cai de 95 MB para **0,8 MB** e o startup de 1 s para 17–32 ms 🔬. No cgroup v2, a página é cobrada de quem a trouxe primeiro.

**AOT cache (JDK 24+, JEP 483/514/515).** Um treino (rodar a aplicação e exercitá-la) grava as classes já carregadas e ligadas, e perfis de métodos, num arquivo (`-XX:AOTCacheOutput=app.aot`); em produção, `-XX:AOTCache=app.aot` mapeia o arquivo. Exige um classpath de jars comuns (o jar do Spring Boot é extraído com `-Djarmode=tools extract`). 🔬 metaspace 38 → 4,6 MB, símbolos 9 → 1,6 MB, startup 5,3 → 1,8 s, pico de memória 153 → 141 MB.

**Code cache.** Desde o JDK 20 não há mais *sweeper*: quando o código compilado ocupa uma fração do code cache, a JVM dispara um **GC completo** para descarregar código (`Pause Full (CodeCache GC Threshold)`). Com code cache de 16 MB, 10 pausas de até 67 ms 🔬; com 32 MB, 4 de até 21 ms. Desligar a liberação (`-XX:-UseCodeCacheFlushing`) faz o code cache crescer até estourar o contêiner 🔬 (OOMKilled).

**JIT.** `-XX:TieredStopAtLevel=1` (só C1) economiza memória (sem C2, sem as arenas dele), mas o código é bem mais lento: com 0,45 CPU, p99 de **894 ms** 🔬. Em 0,45 CPU, o C2 se paga.

<a id="s3-7"></a>
### 3.7 Cota de CPU (CFS) e a cauda da latência

`cpus: 0.45` vira, no cgroup, **45 ms de CPU a cada período de 100 ms**. Se o processo gasta os 45 ms antes do fim do período (uma rajada de requisições, um GC, o JIT compilando), **todas** as suas threads param até o próximo período: até 55 ms de pausa, que cai direto no p99. O `cpu.stat` do cgroup mostra `nr_throttled` e `throttled_usec` 🔬 (configuração final: ~70 de 1.258 períodos limitados).

O que reduz a cauda, em ordem de impacto medido no lab 🔬:
1. não estourar memória (OOMKilled = -6000);
2. menos CPU por requisição na busca (folha 8: p99 da busca 247 → 201 µs; no sistema, 19 → 9,7 ms junto com o heap de 48 MB);
3. menos pausas de GC (code cache de 32 MB: total de GC 280 → 146 ms);
4. poucas threads para trabalho de CPU (16 no Tomcat; threads virtuais pioraram: 9,1 → 13,5 ms).

E o **piso**: um nginx que responde um JSON fixo, com os mesmos limites, tem p99 de 2,0 ms no Docker Desktop do macOS 🔬. Nenhuma otimização da API desce abaixo disso; medir o piso evita perseguir o que é do ambiente.

<a id="s4"></a>
## 4. Exemplos de código

### 4.1 A mesma busca, ingênua × plana

```kotlin
// Ingênua (passo 3): aloca N pares, ordena N, O(N·d + N log N). 810 ms 🔬
refs.mapIndexed { i, r -> squaredDistance(query, r.vector) to i }
  .sortedWith(compareBy({ it.first }, { it.second }))
  .take(K).map { it.second }

// Plana (passo 8): uma passada, nada alocado, top-5 por inserção. 8,4 ms 🔬
val top = TopK()
var base = 0
for (i in 0 until n) {
  var sum = 0f
  for (d in 0 until DIMS) { val x = q[d] - v[base + d]; sum += x * x }
  top.offer(sum.toDouble(), i)
  base += DIMS
}
```

### 4.2 O desempate que sobrevive à ordem de visita

```kotlin
// Errado fora de ordem: o primeiro a chegar fica (só funciona varrendo de 0 a N-1)
fun accepts(d: Double) = d < dist[k - 1]
// Certo: ordem total (distância, índice), igual ao rotulador oficial
fun accepts(d: Double, i: Int) = d < dist[k - 1] || (d == dist[k - 1] && i < idx[k - 1])
```

### 4.3 A poda da KD-tree

```kotlin
val farBound = bound - old * old + diff * diff  // limite incremental (Arya e Mount)
if (farBound > top.worst) return                  // `>=` perde empates de índice menor
```

### 4.4 API: readiness e *fail open*

```kotlin
@GetMapping("/ready")
fun ready() = if (engine.isReady) ok().build<Void>() else status(SERVICE_UNAVAILABLE).build()

@PostMapping("/fraud-score")
fun fraudScore(@RequestBody t: Transaction) = try {
  ResponseEntity.ok(detector.score(t))
} catch (e: RuntimeException) {
  ResponseEntity.ok(FALLBACK) // aprovada, score 0: erro HTTP pesa 5, fraude aprovada pesa 3
}
```

<a id="s5"></a>
## 5. Armadilhas comuns / antipadrões

1. **Vetorizar pela documentação e não pelo gerador**: vizinhos diferentes em casos de fronteira → faltam `round4`, segunda = 0 e minutos em ponto flutuante → siga o `main.c` e teste com os vetores de exemplo. 🔬 3 erros de decisão em 200 (dia da semana).
2. **Carregar as referências como objetos**: `OutOfMemoryError`/OOMKilled → ~212 bytes por vetor → arrays primitivos planos ou int16. 🔬 608,7 MB.
3. **Testar com o modelo fechado e 1 usuário**: "p99 1,8 s, 0 erros" que vira 100% de erros na rampa → a taxa se ajusta ao servidor → modelo aberto com rampa de chegadas. 🔬
4. **Confiar no *timeout* do cliente para limitar o servidor**: espiral da morte → o servidor processa requisições abandonadas → capacidade limitada (pool pequeno, fila curta), busca rápida, e reinicie entre medições. 🔬
5. **Desempate só por distância em busca fora de ordem**: resultado depende da ordem de visita → ordem total (distância, índice). 🔬
6. **Poda com `>=`**: perde empates exatos na fronteira → `>` estrito, mais um teste adversarial. 🔬
7. **Escolher índice aproximado pelo recall**: recall de 0,9999 ainda custa 271 pontos → meça na métrica de negócio. 🔬
8. **`-XX:MaxRAMPercentage` em contêiner pequeno**: o heap fica em 50%, não no valor pedido → `-Xmx` explícito, medido com `PrintFlagsFinal`. 🔬
9. **Achar que o limite do contêiner é o heap**: ~90–100 MB fora do heap no Spring Boot → NMT, AOT cache, code cache e metaspace dimensionados. 🔬
10. **Ajustar sem medir uma coisa por vez**: flags que "todo mundo usa" (`-XX:TieredStopAtLevel=1`, `-XX:-UseCodeCacheFlushing`, threads virtuais) **pioraram** este caso. 🔬
11. **`JAVA_OPTS` vaza para outros processos**: o script de partida do Gradle (`application`) também lê `JAVA_OPTS`; o gerador de carga morreu com o heap da API. 🔬
12. **Ler o `test-data.json` na API**: é proibido (o gabarito não pode virar tabela de consulta). O lab só o usa no gerador de carga e nos experimentos.

<a id="s6"></a>
## 6. Boas práticas atuais (2026)

- **Oráculo + teste de propriedade com semente** para toda otimização de algoritmo; **teste adversarial** para as fronteiras que dados aleatórios não geram.
- **Separe custo de exatidão:** testes provam exatidão; experimentos medem custo (mediana, p99, distâncias por consulta, % de N).
- **Pré-processamento no build** (índice pronto em binário, versionado) e **mmap** em vez de desserializar no startup.
- **Modelo aberto** para teste de carga de serviço (`ramping-arrival-rate`, wrk2, Gatling `injectOpen`), com latência medida a partir do horário planejado.
- **Readiness separada de liveness**; carga de dados em segundo plano; falha ao carregar derruba o processo (melhor reiniciar que ficar "vivo e inútil").
- **JVM em contêiner com flags medidas:** `-Xms = -Xmx` pequeno quando os dados estão fora do heap, SerialGC com menos de 1 CPU, code cache dimensionado, AOT cache (JDK 24+), NMT para auditar.
- **Meça o piso** do ambiente antes de otimizar a cauda; **perfile** (JFR) antes de mexer no código.
- **Imagens fixadas por versão** (`eclipse-temurin:25.0.5.1_2-jre-alpine`, `nginx:1.30.9-alpine`, `grafana/k6:2.4.0`), nunca `latest`.

<a id="s7"></a>
## 7. Nível staff: produção, escala e organização

**Observabilidade.** Num antifraude real, os SLOs são p99 por instância (não médio), taxa de *fallback* (um índice corrompido aparece como aprovações "score 0"), distribuição do `fraud_score` por hora (uma mudança brusca indica dado de entrada errado) e **deriva** dos vetores de entrada em relação às referências (o modelo envelhece). Métricas da JVM: pausas de GC, code cache, `throttled_usec` do cgroup.

**Ciclo de vida do índice.** As referências mudam: o índice é reconstruído fora da linha de produção (um job), validado contra o oráculo numa amostra, publicado com versão e trocado de forma atômica (mapear o arquivo novo e trocar a referência). Um índice novo roda em *shadow* (decide, mas não responde) e as decisões são comparadas com as do anterior antes do *rollout*.

**Escala.** Com 10× ou 100× mais referências: *sharding* pelas dimensões discretas (cada partição do passo 10 é um *shard* natural), réplicas de leitura que dividem o page cache, e a pergunta "o exato ainda cabe no orçamento?". Quando não couber, o aproximado entra **com a perda medida em dinheiro** (FN × prejuízo médio + FP × atrito do cliente), não em recall.

**CI que impede regressão.** Testes de propriedade contra o oráculo (exatidão), um *benchmark* com contadores (distâncias por consulta não pode subir), um teste de carga curto num ambiente com os mesmos limites (p99 e memória), e o build da imagem com o AOT cache (o treino falha se a API não sobe).

**Como defender a decisão numa revisão de design:** "KD-tree exata fora do heap porque (1) a dimensão intrínseca é baixa, então poda 99,5% de N, medido; (2) é exata, e cada erro custa 90 pontos (ou dinheiro); (3) o índice aproximado testado perdeu em latência **e** em exatidão; (4) fora do heap, cabe em 160 MB com 25 MB de folga e sobe em 1,8 s. Riscos: dimensão intrínseca subir com features novas (monitorar % de N visitado) e o tamanho do índice crescer com o dataset (monitorar RSS e `file` do cgroup)."

<a id="s8"></a>
## 8. ⚠️ O que as fontes erram, omitem ou desatualizaram

| A fonte diz | O que é correto / o que falta | Evidência |
|---|---|---|
| `BUSCA_VETORIAL.md`: a 5ª referência do exemplo 3-D está a 0,595 | √0,35343 = 0,59450 → **0,594** | 🔬 `NaiveKnnTest` (passo 3) |
| `REGRAS_DE_DETECCAO.md`: distâncias dos dois exemplos | vizinhos e decisão batem; as **distâncias** não batem com o `references.json.gz` atual (reais: legit 0,0058…0,0154; fraude 0,0498…0,1377) | 🔬 `DocExamplesTest`, conferido com um oráculo independente em Python |
| Vetorização (regras) | omite `round4` no vetor final, segunda = 0 e minutos em ponto flutuante (segundos ÷ 60) | `data-generator/main.c`; 🔬 passos 1 e 8 |
| Busca (regras/avaliação) | não diz como desempatar; o gerador mantém o **menor índice** (`<` estrito, varredura em ordem) | `main.c`; 🔬 passo 10 |
| Dataset: tamanho do `references.json.gz` | o arquivo tem ~50 MB comprimido (3M vetores distintos, 2.000.594 legítimos e 999.406 fraudes) | 🔬 análise do arquivo |
| `plano-implementacao.md`: dados em `float` (~168 MB) "× 2 instâncias" no heap, com `-Xmx128m` | 168 MB não cabem num heap de 128 MB, e duas cópias não cabem em 350 MB com o resto da JVM (~90–100 MB fora do heap por API); a saída é int16 (83 MB) **fora do heap** (mmap, page cache compartilhável) | 🔬 passos 9 e 13 |
| `plano-implementacao.md`: corrotinas para paralelizar a busca | com 0,45 CPU por API não há núcleo para paralelizar; trabalho de CPU com mais threads só disputa a cota (threads virtuais pioraram o p99 9,1 → 13,5 ms) | 🔬 passo 13 |
| `plano-implementacao.md`: `COPY --from:build` | sintaxe é `COPY --from=build` | Dockerfile reference |
| `plano-implementacao.md`: commons-compress e fastutil | `java.util.zip.GZIPInputStream` e arrays primitivos do Kotlin bastam | o projeto não usa nenhuma das duas |
| Template `rinha-backend-2026-fraud-detection`: `-Xannotation-default-target=param-property` | no Kotlin 2.5 esse é o padrão e a flag gera aviso de redundância (erro com `allWarningsAsErrors`) | 🔬 build do lab |
| Template: `jackson-module-kotlin` declarado duas vezes, Spring Boot 4.1.0, Java 21 | uma vez basta (o BOM gerencia a versão); o lab usa Spring Boot 4.2.0 e JDK 25 (AOT cache e memória externa) | build do lab |
| "A JVM respeita `-XX:MaxRAMPercentage` no contêiner" (folclore) | com pouca memória vale o `MinRAMPercentage` (50%) | 🔬 `PrintFlagsFinal`, passo 9 |
| "KD-tree não funciona acima de ~10 dimensões" (folclore) | depende da dimensão **intrínseca**; aqui visita 0,45% de N em 14 dimensões | 🔬 passo 11 |

<a id="s9"></a>
## 9. Referências

- Rinha de Backend 2026: [`../docs/br/`](../docs/br/), [`../data-generator/main.c`](../data-generator/main.c), [`../test/test.js`](../test/test.js).
- J. L. Bentley, *Multidimensional binary search trees used for associative searching* (CACM, 1975); J. H. Friedman, J. L. Bentley, R. A. Finkel, *An algorithm for finding best matches in logarithmic expected time* (ACM TOMS, 1977).
- S. Arya, D. M. Mount, *Algorithms for fast vector quantization* (DCC 1993), limite incremental na KD-tree.
- H. Jégou, M. Douze, C. Schmid, *Product quantization for nearest neighbor search* (IEEE TPAMI, 2011); Y. Malkov, D. Yashunin, *Efficient and robust approximate nearest neighbor search using HNSW graphs* (IEEE TPAMI, 2020); FAISS: https://github.com/facebookresearch/faiss
- Gil Tene, *How NOT to Measure Latency* (omissão coordenada); HdrHistogram: https://hdrhistogram.github.io/HdrHistogram/
- k6: *Open and closed models*, `ramping-arrival-rate`: https://grafana.com/docs/k6/latest/using-k6/scenarios/concepts/open-vs-closed/
- JEP 454 (Foreign Function & Memory API), JEP 483 (Ahead-of-Time Class Loading & Linking), JEP 514 (AOT Command-Line Ergonomics), JEP 515 (AOT Method Profiling): https://openjdk.org/jeps/
- Native Memory Tracking: https://docs.oracle.com/en/java/javase/25/vm/native-memory-tracking.html
- Spring Boot, *Efficient deployments* (extração do jar, CDS/AOT cache): https://docs.spring.io/spring-boot/reference/packaging/efficient.html
- Linux, *CFS bandwidth control*: https://docs.kernel.org/scheduler/sched-bwc.html
