# Projeto prático: detecção de fraude por busca vetorial (Rinha de Backend 2026)

**Fraud Lab**: você vai escrever, em Kotlin + Spring Boot, a API da Rinha de Backend 2026 (`POST /fraud-score` decide se uma transação é fraude pelos 5 vizinhos mais próximos entre 3 milhões de vetores de referência) e o gerador de carga que mede a eficiência dela. A busca começa na força bruta mais ingênua (~800 ms por consulta, 600 MB de heap) e evolui, medida a cada passo e sempre conferida contra um oráculo, até uma KD-tree exata fora do heap (~60 µs por consulta, menos de 1 MB de heap) que roda em 2 × 160 MB com 0,45 CPU cada: no k6 oficial, p99 de 5,9 ms, 0 erros, 5228 pontos. No caminho você vai quebrar o heap, o contêiner, o *timeout*, o desempate e o p99, de propósito.

> Leia antes: [`../01_teoria.md`](../01_teoria.md). Treine depois: [`../02_perguntas_e_respostas.md`](../02_perguntas_e_respostas.md). Fontes: [`../../docs/br/`](../../docs/br/) (regras, API, arquitetura, avaliação, busca vetorial), [`../../data-generator/main.c`](../../data-generator/main.c) (o gerador oficial: a verdade sobre a vetorização), [`../../test/test.js`](../../test/test.js) (o teste oficial) e o seu plano em [`../docs/plano-implementacao.md`](../docs/plano-implementacao.md).

## O que o projeto faz (quando você terminar)

| Comando | O que mostra | Exemplo |
|---|---|---|
| `lab vetorizar` | os 14 números de cada payload de exemplo | `make bench EXP=vetorizar ARGS="-- 3"` |
| `lab memoria` | heap e tempo de carregar 3M referências como objetos | `make bench EXP=memoria` |
| `lab acuracia` | a detecção sobre as 54.100 entradas do teste oficial × gabarito | `make bench EXP=acuracia ARGS="--variante kdtree"` |
| `lab bench` | carga, heap, mediana, p99 e distâncias por consulta, por variante | `make bench EXP=bench ARGS="--variantes flat,int16,kdtree"` |
| `lab crescimento` | como o custo cresce com N (30 mil → 3 milhões) | `make bench EXP=crescimento` |
| `lab arvore` | a busca na KD-tree passo a passo, com as podas | `make bench EXP=arvore ARGS="--n 2048 --folha 32"` |
| `lab ivf` | recall × erros de detecção × latência por `nprobe` | `make bench EXP=ivf` |
| `lab folhas` | o tamanho ótimo da folha da KD-tree | `make bench EXP=folhas` |
| `loadtest` | o perfil oficial (1 → 900 req/s, modelo aberto) com a pontuação oficial | `make load` |
| `infra/k6.sh` | o próprio `test.js` da Rinha num contêiner | `make k6` |
| `docker compose` | nginx + 2 APIs com os limites da Rinha | `make data && make up` |

## O que você vai aprender

| Conceito | Passo | Teoria |
|---|---|---|
| Vetorização exata (sentinela, data, arredondamento) | 1 | §2.1 |
| Custo de memória de objetos × arrays primitivos na JVM | 2, 8 | §3.1 |
| KNN, desempate e oráculo por propriedade | 3, 8 | §2.2 |
| Readiness, carga assíncrona, *fail open* | 4 | §2.3 |
| Modelo fechado × aberto, lei de Little, omissão coordenada | 5, 6 | §2.4 |
| JVM em contêiner: ergonomia, `MinRAMPercentage`, NMT, OOMKilled | 7, 9, 13 | §3.6 |
| Quantização sem perda (int16) e pré-processamento | 9 | §3.2 |
| Poda por limite inferior: partições e KD-tree | 10, 11 | §3.3, §3.4 |
| Exato × aproximado (IVF) medido pela métrica de negócio | 12 | §3.5 |
| mmap, AOT cache, code cache, perfil (JFR), throttling de CPU | 13 | §3.6, §3.7 |

## Pré-requisitos

- JDK 17+ no `PATH` para o Gradle começar (ele baixa sozinho o JDK 25 do projeto); IntelliJ IDEA para abrir.
- Docker (passos 6, 7 e 13) e `jq` (scripts e `make data`).
- O repositório da Rinha: o projeto acha os dados subindo as pastas (`../../resources/references.json.gz`). Fora dele, exporte `RINHA_DIR`.
- `make` (opcional: os alvos só encurtam os comandos).

## Como rodar

1. Testes: `make test` (12 de fumaça no esqueleto; 48 ao terminar o guia).
2. Experimentos: `make list`; `make run EXP=instrumentos ARGS="--trace"`; com binário instalado (sem o Gradle no meio): `make bench EXP=<nome> ARGS="…"`.
3. API local: `make api VARIANT=kdtree`. Carga: `make load`. Ambiente da Rinha: `make data && make up`, depois `make load` ou `make k6`, e `make down`.
4. Siga o [`GUIA.md`](GUIA.md) a partir do passo 0 e marque o progresso lá.

## Mapa dos documentos

| Arquivo | Para quê |
|---|---|
| [`GUIA.md`](GUIA.md) | passo a passo com código, verificações, experimentos 💥 e checkboxes |
| [`ARQUITETURA.md`](ARQUITETURA.md) | o que é específico deste projeto; os padrões gerais estão em [`create-lab-handson/software/ARQUITETURA_SOFTWARE.md`](/Users/christoffer/Documents/medium-android-interview/create-lab-handson/software/ARQUITETURA_SOFTWARE.md) e [`create-lab-handson/backend/ARQUITETURA_BACKEND.md`](/Users/christoffer/Documents/medium-android-interview/create-lab-handson/backend/ARQUITETURA_BACKEND.md) |

## O que já vem pronto × o que você escreve

| Pronto no esqueleto (instrumentos) | Você escreve (o assunto) |
|---|---|
| CLI `lab`, `Counters`, `Tracer`, `Rng`, `measure`, `forAll`, placeholders com o passo de cada coisa | vetorização e detector |
| fórmulas da pontuação oficial (`rinha/Scoring.kt`), leitor do `test-data.json`, o payload (`fraud/Transaction.kt`) | as buscas: ingênua, plana, int16, partição, KD-tree, IVF, KD-tree fora do heap |
| API Spring Boot com `/ready` e um `/fraud-score` provisório (501) | API de verdade, gerador de carga, Docker, nginx, ajuste |

## Perguntas que este projeto cobre

| Pergunta | Passo |
|---|---|
| Q1 força bruta e orçamento por requisição · Q2 vetorização · Q3 distância e desempate · Q4 memória de objetos | 1–3, 8 |
| Q5 readiness · Q6 *fail open* | 4 |
| Q7 modelo fechado · Q8 omissão coordenada · Q9 *timeout* não cancela trabalho | 5, 6 |
| Q10 JVM em contêiner · Q11 int16 sem perda · Q12 pré-processamento | 7, 9 |
| Q13 partições · Q14 KD-tree · Q15 o teste que passou com um bug · Q16 exato × aproximado | 10–12 |
| Q17–Q22 mmap, JVM em 160 MB, throttling, perfil, threads virtuais, piso | 13 |
| Q23–Q26 code review, escala, nativo, produção | 14 |
