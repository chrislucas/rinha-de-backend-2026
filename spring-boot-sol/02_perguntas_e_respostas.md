# Detecção de fraude por busca vetorial (Rinha de Backend 2026) — Perguntas e respostas (sênior → staff)

> Leia [`01_teoria.md`](01_teoria.md) antes. Pratique com o [`03_projeto_pratico`](03_projeto_pratico/README.md): cada pergunta indica o passo do GUIA que a demonstra.
> Etiquetas: **[Sênior]** domínio do algoritmo, da JVM e das armadilhas · **[Staff]** design, escala, produção, medição e influência técnica.

## Índice

| # | Pergunta | Nível | Passo |
|---|---|---|---|
| [1](#q1) | Por que a força bruta não serve, se é exata? | Sênior | 3, 8 |
| [2](#q2) | Cuidados ao transformar o payload em vetor | Sênior | 1 |
| [3](#q3) | Distância ao quadrado, empates e como provar que a versão rápida é igual | Sênior | 3, 8, 10 |
| [4](#q4) | Quanto ocupam 3M vetores como objetos na JVM? | Sênior | 2, 8 |
| [5](#q5) | Readiness × liveness com 100 MB para carregar | Sênior | 4 |
| [6](#q6) | *Fail open* ou *fail closed* num antifraude? | Staff | 4 |
| [7](#q7) | "1 usuário, p99 1,8 s, 0 erros: está pronto?" | Sênior | 5 |
| [8](#q8) | O que é omissão coordenada? | Staff | 6 |
| [9](#q9) | O cliente desistiu; o servidor parou de trabalhar? | Sênior | 5 |
| [10](#q10) | A API Java morre no contêiner sem stack trace | Sênior | 7, 9 |
| [11](#q11) | int16 perde informação? Prove | Sênior | 9 |
| [12](#q12) | Pré-processar no build ou no startup? | Sênior | 9, 13 |
| [13](#q13) | Como podar sem perder exatidão? | Sênior | 10 |
| [14](#q14) | KD-tree em 14 dimensões funciona? | Sênior | 11 |
| [15](#q15) | Seu teste de propriedade passou com um bug | Staff | 11 |
| [16](#q16) | Você usaria HNSW/IVF aqui? | Staff | 12 |
| [17](#q17) | Dados fora do heap com mmap: o que muda? | Staff | 13 |
| [18](#q18) | Como você coloca um Spring Boot em 160 MB? | Staff | 13 |
| [19](#q19) | O p99 é 9 ms mas a busca leva 60 µs. Onde está o resto? | Staff | 13 |
| [20](#q20) | Por onde começar a otimizar? | Staff | 13 |
| [21](#q21) | Threads virtuais ajudam aqui? | Sênior | 13 |
| [22](#q22) | Seu gerador diz 8,7 ms e o k6 diz 5,9 ms. Quem está certo? | Staff | 13 |
| [23](#q23) | Code review: o que está errado? | Staff | 8–11 |
| [24](#q24) | Escale para 300 milhões de referências atualizadas todo dia | Staff | 14 |
| [25](#q25) | GraalVM nativo × JVM com AOT cache | Staff | 13, 14 |
| [26](#q26) | Como você operaria isso em produção? | Staff | 14 |

---

<a id="q1"></a>
### 1. [Sênior] A força bruta é exata e é o que gerou o gabarito. Por que não usá-la?

**Resposta curta:** porque custa O(N·d) por consulta: 3 milhões × 14 = 42 milhões de operações. Mesmo bem escrita (array plano, sem alocar), são ~8 ms por consulta num núcleo rápido; com 0,45 CPU por API e até 450 req/s em cada uma, a conta não fecha (450 × 8 ms = 3,6 s de CPU por segundo). Precisa de uma busca que **não olhe** quase todas as referências, sem perder exatidão.

**Explicação aprofundada:** o naive do passo 3 ainda aloca 3M pares e ordena (O(N log N)): 810 ms por consulta 🔬. O passo 8 tira a ordenação e as alocações: 8,4 ms, ~100× (teoria §3.1). Mas o orçamento é de microssegundos: o p99 vale 1000 pontos por ordem de grandeza (§2.3). A KD-tree do passo 11 visita 0,45% de N: 79 µs 🔬.

**Follow-ups prováveis:**
- *E se paralelizar a força bruta?* → com 0,45 CPU por instância, não há núcleo para paralelizar; e paralelismo divide a latência, não o custo total de CPU, que é o que a cota limita.
- *E SIMD?* → corta a constante (talvez 4–8×), não a complexidade; ainda são 42M operações.

**O que diferencia uma resposta staff:** traduzir o custo em orçamento: req/s × CPU por requisição ≤ cota, e mostrar que a escolha do algoritmo vem dessa conta, não de preferência.

🛠️ GUIA passos 3 e 8.

---

<a id="q2"></a>
### 2. [Sênior] Que cuidados você tem ao transformar um payload em vetor de busca?

**Resposta curta:** reproduzir **exatamente** o que gerou as referências: as mesmas normalizações e cortes, o mesmo sentinela para ausência (-1, não 0), a mesma convenção de data (UTC, segunda = 0) e o mesmo arredondamento (4 casas). Qualquer diferença põe a consulta num espaço ligeiramente diferente do das referências, e os casos de fronteira mudam de vizinhos.

**Explicação aprofundada:** três desses detalhes só estão no código do gerador (`main.c`), não na documentação (teoria §2.1, §8). Medido 🔬: domingo = 0 → 3 erros de decisão em 200; sem `round4` → 3 divergências em 54.100 e uma fraude aprovada.

**Follow-ups prováveis:**
- *Como você descobriu?* → testes com os vetores de exemplo da documentação e acurácia contra o gabarito; quando divergiu, li o gerador.
- *E o MCC desconhecido?* → 0,5 (risco médio), como no gerador.

**O que diferencia uma resposta staff:** tratar a vetorização como **contrato versionado** entre quem treina/gera e quem serve (feature store, testes de paridade), porque *training-serving skew* é a causa mais comum de modelos que "funcionavam no notebook".

🛠️ GUIA passo 1 (e o 💥 do passo 8).

---

<a id="q3"></a>
### 3. [Sênior] Por que distância ao quadrado? Como lidar com empates? Como provar que a versão rápida dá o mesmo resultado?

**Resposta curta:** a raiz é monótona, então não muda a ordem e só custa. Empates se resolvem pelo menor índice, como no rotulador oficial (varredura em ordem, `<` estrito); quem visita fora de ordem precisa comparar por (distância, índice). A prova é um **oráculo**: a versão ingênua, comparada índice a índice com a rápida em milhares de datasets aleatórios com semente, mais a acurácia completa contra o gabarito.

**Explicação aprofundada:** os datasets de teste usam valores numa grade de 1/8: exatos em `double`, `float` e int16 (a comparação é exata) e com muitos empates de propósito. O oráculo achou um bug real na escrita do lab (top-k com menos de 5 referências) 🔬. Tirar o índice do desempate quebra a partição e não quebra a força bruta plana, porque ela varre em ordem 🔬 (teoria §2.2).

**Follow-ups prováveis:**
- *Por que não comparar só as distâncias?* → duas listas com as mesmas distâncias podem ter índices diferentes em empates, e o rótulo vem do índice.
- *Float serve?* → para distâncias, quase sempre; para empates exatos, não. int16 é exato e menor (Q11).

**O que diferencia uma resposta staff:** separar **exatidão** (testes de propriedade, deterministas, no CI) de **custo** (experimentos com contadores) e saber o limite de cada um (Q15).

🛠️ GUIA passos 3, 8 e 10.

---

<a id="q4"></a>
### 4. [Sênior] Quanto ocupa um `List<Reference>` de 3 milhões de vetores de 14 `double` na JVM? Como reduzir?

**Resposta curta:** medido, 608,7 MB, ~212 bytes por vetor, para 112 bytes de dados. Cabeçalho de objeto, cabeçalho e alinhamento do array, referências e a lista. Reduzindo: um array primitivo plano (`FloatArray`, 168 MB; ou `ShortArray` int16, 83 MB) e, se precisar, fora do heap (mmap).

**Explicação aprofundada:** tabela da teoria §3.1. O ganho não é só de memória: dados contíguos são lidos em sequência e a busca fica ~100× mais rápida (passo 8). E o GC não percorre 9 milhões de objetos.

**Follow-ups prováveis:**
- *Como mediu?* → heap usado depois de três `System.gc()`, antes e depois de carregar (o experimento `memoria`); confirmado com `-Xmx350m` → `OutOfMemoryError`.
- *E Valhalla?* → *value classes* achatadas reduziriam o custo por objeto, mas um array primitivo plano já é o layout ideal aqui.

**O que diferencia uma resposta staff:** conectar a representação ao limite operacional (350 MB para tudo) e à latência (localidade de cache, pausa de GC).

🛠️ GUIA passos 2 e 8.

---

<a id="q5"></a>
### 5. [Sênior] Sua API precisa carregar 100 MB de índice ao subir. Como você expõe readiness e liveness?

**Resposta curta:** o servidor sobe na hora (liveness OK) e o índice carrega numa thread própria; `/ready` responde 503 até terminar e 200 depois. Se a carga falhar, o processo morre (melhor reiniciar do que ficar vivo e inútil). O teste oficial espera `/ready` antes de começar; um orquestrador só manda tráfego quando a readiness passa.

**Explicação aprofundada:** `EngineHolder` guarda o detector num campo `@Volatile` e o carrega em segundo plano; `/fraud-score` responde 503 se chamado antes (passo 4). Com mmap (passo 13), "carregar" vira mapear o arquivo: 17–32 ms 🔬, e o risco passa a ser a primeira consulta tocar páginas frias (fault de página).

**Follow-ups prováveis:**
- *E o aquecimento do JIT?* → a readiness pode esperar um aquecimento sintético; o AOT cache com perfis (JEP 515) reduz o problema.
- *Liveness deve checar o índice?* → não: liveness que depende de dependência reinicia em cascata; isso é papel da readiness.

**O que diferencia uma resposta staff:** pensar no *rollout*: readiness lenta + *surge* mal configurado = capacidade reduzida durante o deploy.

🛠️ GUIA passo 4.

---

<a id="q6"></a>
### 6. [Staff] Falha interna no antifraude: aprova (*fail open*) ou nega (*fail closed*)?

**Resposta curta:** é decisão de negócio, explícita e medida. Na Rinha, a pontuação decide: erro HTTP pesa 5, fraude aprovada pesa 3, cliente legítimo negado pesa 1, então responder "aprovada" é mais barato que um 500. Em produção, depende do prejuízo esperado de cada lado, do valor da transação e de haver outra camada de defesa.

**Explicação aprofundada:** o lab responde `{"approved": true, "fraud_score": 0.0}` em qualquer exceção (passo 4) e o 💥 mostra o teste quebrando quando a exceção sobe. Um *fail open* silencioso é perigoso: um índice corrompido aprovaria tudo. Por isso a taxa de *fallback* tem de ser métrica com alerta (Q26).

**Follow-ups prováveis:**
- *Dá para ser mais esperto?* → *fail open* abaixo de um valor e *fail closed* acima; ou devolver para uma fila de revisão.
- *E timeout?* → o mesmo raciocínio: um orçamento de tempo interno menor que o do cliente, com resposta de *fallback*, evita o pior caso (erro).

**O que diferencia uma resposta staff:** pôr números na mesa (custo esperado por decisão), registrar a decisão e torná-la observável.

🛠️ GUIA passo 4.

---

<a id="q7"></a>
### 7. [Sênior] Seu teste com 1 usuário virtual deu p99 de 1,8 s e zero erros. Está pronto?

**Resposta curta:** não. O modelo fechado ajusta a taxa ao servidor: 1 VU com 1,3 s por requisição gera 0,7 req/s, e a latência parece estável porque nunca há fila. O teste oficial é aberto: as chegadas sobem até 900 req/s, quer o servidor responda ou não. Contra a mesma API, 10 VUs já dão 100% de erros 🔬.

**Explicação aprofundada:** lei de Little: concorrência = vazão × latência (teoria §2.4). O `ClosedLoopTest` confere a lei contra um servidor falso (4 VUs × 10 ms → 200–400 requisições por segundo).

**Follow-ups prováveis:**
- *Então o modelo fechado é inútil?* → serve para sistemas com população fixa de clientes (um pool de *workers* que esperam a resposta); para tráfego da internet, o modelo aberto representa melhor.

**O que diferencia uma resposta staff:** escolher o modelo pela natureza do tráfego real e verificar a forma da carga do teste antes de confiar no número.

🛠️ GUIA passo 5.

---

<a id="q8"></a>
### 8. [Staff] O que é omissão coordenada e como seu gerador de carga a evita?

**Resposta curta:** é o gerador "combinar" com o servidor de não medir as pausas: quando o servidor trava, o gerador fechado para de enviar e a pausa vira uma amostra só. O meu gerador agenda cada chegada num horário fixo, envia de forma assíncrona (o agendador nunca espera uma resposta) e registra também a latência a partir do horário **planejado**.

**Explicação aprofundada:** o `CoordinatedOmissionTest` põe uma pausa de 500 ms no servidor falso: o fechado mede p99 < 100 ms, o aberto > 250 ms. Com um `send` bloqueante no agendador, o "aberto" volta a esconder a pausa: p99 3,1 ms 🔬 (passo 6). Latências em HdrHistogram (precisão em toda a faixa, sem média de percentis).

**Follow-ups prováveis:**
- *E quando não há VU livre?* → a chegada é descartada e contada (`dropped_iterations` do k6; "descartadas" no meu relatório). Descartes escondem sobrecarga: olhe sempre.
- *Corrigir depois (como o `-c` do wrk2)?* → dá para estimar, mas medir certo desde o início é mais simples.

**O que diferencia uma resposta staff:** desconfiar de qualquer p99 sem saber o modelo de carga, e tratar o gerador como software testado (ele tem testes aqui).

🛠️ GUIA passo 6.

---

<a id="q9"></a>
### 9. [Sênior] O cliente desistiu da requisição depois de 2 s. O servidor parou de trabalhar nela?

**Resposta curta:** não. No Tomcat (e na maioria dos servidores bloqueantes), a requisição só descobre que o cliente foi embora quando tenta escrever a resposta. Sob sobrecarga, o servidor gasta CPU em trabalho que ninguém vai ler, a fila cresce e a latência de **todo mundo** sobe: uma espiral da morte.

**Explicação aprofundada:** 🔬 depois de 20 s de 10 VUs contra o naive, a API ficou minutos com 300–850% de CPU e 8,5 GB de RSS; um `curl` esperou 77 s (passo 5). Defesas: limitar a concorrência (pool pequeno, fila curta, rejeitar cedo), um orçamento de tempo interno com *fallback* e, acima de tudo, uma busca que caiba no orçamento.

**Follow-ups prováveis:**
- *E com servidores reativos?* → o cancelamento pode se propagar (o *subscriber* cancela), se o código de negócio respeitar o cancelamento; laço de CPU não respeita sozinho.

**O que diferencia uma resposta staff:** *load shedding* e *backpressure* como requisitos de projeto, não como ajuste.

🛠️ GUIA passo 5.

---

<a id="q10"></a>
### 10. [Sênior] Sua API Java morre no contêiner sem nenhum stack trace. Por onde começa?

**Resposta curta:** `docker inspect` → `OOMKilled=true` e código 137: o kernel matou o processo por passar do limite de memória do cgroup, então não há `OutOfMemoryError` nem log. Depois, descobrir o que ocupa a memória: `-XX:+PrintFlagsFinal` (qual heap a JVM escolheu de fato), NMT (o que está fora do heap) e o `memory.stat` do cgroup (`anon` × `file`), num contêiner com folga.

**Explicação aprofundada:** 🔬 com 160 MB e `-XX:MaxRAMPercentage=75`, o heap ficou em 80 MB: em pouca memória vale o `MinRAMPercentage` (50%). E ~90–100 MB vão para fora do heap (metaspace, CDS, code cache, símbolos, arenas). Teoria §3.6.

**Follow-ups prováveis:**
- *Por que não `OutOfMemoryError`?* → o heap não estava cheio; o processo inteiro (heap + nativo) passou do cgroup.
- *`-XX:MaxRAM`?* → pode-se fixar, mas `-Xmx` explícito com NMT é mais claro.

**O que diferencia uma resposta staff:** dimensionar o contêiner pelo **RSS de pico medido** sob carga, com margem, e monitorar `container_memory_working_set_bytes` × limite.

🛠️ GUIA passos 7 e 9.

---

<a id="q11"></a>
### 11. [Sênior] Quantizar os vetores para int16 perde informação? Prove.

**Resposta curta:** aqui, não. Todos os valores têm 4 casas e estão em [-1, 1], então × 10.000 dá inteiros em [-10.000, 10.000], que cabem em `Short`. O carregador confere cada um dos 42 milhões de valores, a consulta passa pelo mesmo arredondamento, e a soma dos quadrados cabe em `Int` (máximo 2,0 × 10⁹ < 2³¹).

**Explicação aprofundada:** teoria §3.2, com a conta do pior caso (só as dimensões 5 e 6 podem ser -1). 🔬 54.100 entradas, 0 divergências; 83 MB em vez de 168 (float) ou 609 (objetos).

**Follow-ups prováveis:**
- *E int8?* → 42 MB, mas com escala 1/127 perde a 3ª casa: vira aproximado e precisa de re-ranqueamento com os valores exatos.
- *Por que o int16 foi 20% mais lento que o float na força bruta?* → conversão `Short` → `Int` no laço quente; ganha em memória, carga e exatidão, e a diferença some quando a busca visita 0,5% de N.

**O que diferencia uma resposta staff:** checar a premissa (4 casas) **no carregador**, não na documentação: se um dia o dataset mudar, o build falha em vez de servir resultado errado.

🛠️ GUIA passo 9.

---

<a id="q12"></a>
### 12. [Sênior] O índice deve ser montado no startup ou no build?

**Resposta curta:** no build, quando ele depende só dos dados: o binário pronto carrega em milissegundos (int16: 24–30 ms; KD-tree mapeada: 17–32 ms 🔬) em vez de segundos de parse e montagem, e o startup vira só "mapear o arquivo". O treino do IVF (k-means, 2,5 s) e a montagem da árvore (~1 s) saem do caminho crítico.

**Explicação aprofundada:** `lab preprocessar` grava os binários em `data/` e a imagem os copia (passo 9); no passo 13, a KD-tree vai pronta e mapeada. O formato tem número mágico e versão: um arquivo incompatível falha cedo.

**Follow-ups prováveis:**
- *E se os dados mudam todo dia?* → o "build" vira um job que gera e publica o índice versionado; a API troca de arquivo sem rebuild da imagem (Q24).

**O que diferencia uma resposta staff:** tratar o índice como artefato (versão, checksum, validação contra o oráculo numa amostra antes de publicar).

🛠️ GUIA passos 9 e 13.

---

<a id="q13"></a>
### 13. [Sênior] Como podar a busca sem perder exatidão?

**Resposta curta:** com um **limite inferior** da distância que seja barato de calcular: se o limite de um grupo de vetores já passa da distância do 5º vizinho atual, nenhum vetor do grupo pode entrar e o grupo é pulado inteiro. Partições pelas dimensões discretas com uma caixa (mínimo/máximo por dimensão) dão esse limite; a KD-tree generaliza a ideia de forma hierárquica.

**Explicação aprofundada:** teoria §3.3. 🔬 visita 13% de N, 0,47 ms. Detalhes que mantêm a exatidão: visitar os grupos em ordem crescente de limite, podar com `>` estrito e desempatar por (distância, índice). O *early abandon* corta a soma de um vetor assim que ela passa do 5º.

**Follow-ups prováveis:**
- *Por que a partição ainda cresce com N?* → os grupos grandes são varridos inteiros; falta hierarquia (a árvore).

**O que diferencia uma resposta staff:** explorar a estrutura do **dado** (dimensões discretas) antes de importar uma estrutura genérica.

🛠️ GUIA passo 10.

---

<a id="q14"></a>
### 14. [Sênior] Como funciona a KD-tree, e por que ela funciona aqui, em 14 dimensões?

**Resposta curta:** divide o espaço recursivamente pela mediana da dimensão de maior amplitude; a busca desce pelo lado da consulta, preenche o top-5 e, na volta, só visita o outro lado se a caixa dele ainda pode ter alguém tão perto quanto o 5º. Funciona aqui porque a dimensão **intrínseca** é baixa: há dimensões binárias, uma com 10 valores e um sentinela que separa dois grupos, e os primeiros cortes isolam regiões densas.

**Explicação aprofundada:** limite incremental de Arya e Mount (soma os afastamentos de todas as dimensões cortadas no caminho); árvore implícita; folhas contíguas. 🔬 0,45% de N visitado, 79 µs; de 30 mil a 3 milhões de referências (100×), o tempo cresce 3×. Teoria §3.4.

**Follow-ups prováveis:**
- *E a maldição da dimensionalidade?* → vale para dados "cheios" em todas as dimensões; o que conta é quantas dimensões efetivamente variam.
- *Ball tree, VP-tree?* → alternativas com limites esféricos; a KD-tree basta e é mais simples com dados discretos.
- *Tamanho da folha?* → medido: 8 (61 µs) > 32 (73 µs) > 256 (137 µs).

**O que diferencia uma resposta staff:** monitorar o pressuposto em produção (% de N visitado): se features novas aumentarem a dimensão intrínseca, a árvore degrada em silêncio.

🛠️ GUIA passos 11 e 13.

---

<a id="q15"></a>
### 15. [Staff] Seu teste de propriedade contra o oráculo passou com um bug. Como isso acontece e o que você faz?

**Resposta curta:** o gerador aleatório quase nunca produz o caso que dispara o bug. Na KD-tree, podar com `>=` em vez de `>` só erra quando um vizinho **empata exatamente** com o 5º e está do outro lado de um corte, com índice menor. Passou em 700 casos aleatórios e nas 54.100 entradas reais (o dataset não tem duplicatas). Resolvi gerando o caso de propósito: cópias do mesmo vetor e uma consulta que difere delas em uma dimensão.

**Explicação aprofundada:** 🔬 o teste adversarial pega na hora: `caso 52 (seed=1111): 22 cópias … Expected [0, 1, 2, 3, 4], actual [11, 12, 13, 14, 15]` (passo 11). Lições: (1) um teste de propriedade é tão bom quanto o gerador; (2) pense nas fronteiras do algoritmo (empates, limites iguais, conjuntos vazios, k > N) e gere-as; (3) teste de mutação (aplicar o bug e ver se algum teste falha) mede a força da suíte.

**Follow-ups prováveis:**
- *Mas se os dados reais não têm duplicatas, importa?* → hoje não; um dataset futuro com duplicatas ou valores discretizados (como os do teste) faria a API divergir do gabarito sem nenhum teste avisar.

**O que diferencia uma resposta staff:** transformar o episódio em prática: geradores com casos degenerados, mutação no CI para o núcleo, e o bug como teste de regressão com nome que explica a fronteira.

🛠️ GUIA passo 11.

---

<a id="q16"></a>
### 16. [Staff] Um colega propõe trocar a busca por um índice aproximado (HNSW ou IVF), "o estado da arte". Seu parecer?

**Resposta curta:** medi um IVF e ele perde nas duas frentes: com recall@5 de 0,9999 ainda faz 7 erros ponderados (-271 pontos) e leva 181 µs, contra 90 µs e zero erros da KD-tree exata. HNSW não cabe na memória (~130 bytes por vetor só de grafo, além dos dados). Aproximado compensa quando o exato não cabe no orçamento; aqui cabe.

**Explicação aprofundada:** tabela do passo 12 e teoria §3.5. A métrica de decisão é a de negócio (erros ponderados, prejuízo), não o recall: com 54 mil requisições, cada erro custa ~90 pontos (§2.3).

**Follow-ups prováveis:**
- *Quando você mudaria de ideia?* → dimensão alta (embeddings de 768), bilhões de vetores, ou orçamento de memória que não comporta o exato; aí IVF-PQ ou HNSW com re-ranqueamento exato dos candidatos.

**O que diferencia uma resposta staff:** responder com experimento e critério de reversão, não com opinião; e deixar a porta aberta com o critério explícito.

🛠️ GUIA passo 12.

---

<a id="q17"></a>
### 17. [Staff] Você colocou o índice fora do heap com mmap. O que muda, e quais os riscos?

**Resposta curta:** o heap cai de 95 MB para 0,8 MB, o startup de 1 s para ~20 ms, o GC não vê os dados, e as páginas são do page cache: o kernel as descarta sob pressão (relidas do arquivo, sem OOM) e as compartilha entre as duas APIs que mapeiam o mesmo arquivo da imagem. Riscos: *page faults* na primeira consulta que toca uma região (latência fria), descarte sob pressão (latência de I/O), e a cobrança no cgroup ir para quem tocou a página primeiro.

**Explicação aprofundada:** `FileChannel.map(…, Arena.global())` → `MemorySegment`; leitura com `ValueLayout.JAVA_SHORT_UNALIGNED` (o JIT elimina boa parte das checagens de limite). 🔬 na medição, o `file` do cgroup ficou em 9 MB: as páginas já estavam no cache, contadas para outro cgroup. Teoria §3.6.

**Follow-ups prováveis:**
- *Como aquecer?* → percorrer o arquivo na carga (`MemorySegment.load()`), ao custo de cobrar tudo de uma vez.
- *E a busca ficou mais lenta?* → ~10% por acesso via segmento, recuperados com folha 8 e *early abandon*.

**O que diferencia uma resposta staff:** entender a contabilidade de memória do cgroup (`anon` × `file`, *working set*) e alertar pelo que o kernel usa para decidir o OOM.

🛠️ GUIA passo 13.

---

<a id="q18"></a>
### 18. [Staff] Como você coloca uma API Spring Boot em 160 MB e 0,45 CPU sem perder latência?

**Resposta curta:** medindo uma coisa por vez. Dados fora do heap (mmap); heap pequeno e fixo (`-Xms48m -Xmx48m`); SerialGC; pilhas de 256 KB; 16 threads no Tomcat; AOT cache (metaspace 38 → 4,6 MB, startup 5,3 → 1,8 s); code cache de 32 MB (com 16, GCs completos de até 67 ms). E sabendo o que **não** fazer: só C1 (p99 894 ms), desligar a liberação do code cache (OOMKilled), threads virtuais para trabalho de CPU (pior).

**Explicação aprofundada:** tabelas do passo 13; teoria §3.6. Resultado: pico de ~130 MB por API, p99 de 8,7–9,1 ms no meu gerador e 5,9 ms no k6, 0 erros.

**Follow-ups prováveis:**
- *Por que SerialGC e não G1/ZGC?* → com menos de 1 CPU não há núcleo para trabalho concorrente, e com 48 MB de heap as pausas são de poucos ms; ZGC/Shenandoah pagam em CPU e memória (barreiras, *colored pointers*).
- *E `-Xss256k` não estoura?* → a recursão da KD-tree tem ~20 níveis; os testes e a carga passaram.

**O que diferencia uma resposta staff:** cada flag com o número que a justifica, documentada junto da configuração (o compose do lab traz o porquê de cada uma), para que ninguém a "limpe" depois.

🛠️ GUIA passo 13.

---

<a id="q19"></a>
### 19. [Staff] A busca leva ~60 µs, mas o p99 do sistema é 9 ms. Onde está o resto?

**Resposta curta:** na cauda do sistema, não no algoritmo: cota de CPU (CFS limita a 45 ms a cada 100 ms; uma rajada estoura a cota e todas as threads param até o próximo período), pausas de GC, compilação do JIT durante a rampa e a rede do ambiente (2 ms de piso no Docker Desktop).

**Explicação aprofundada:** 🔬 `cpu.stat`: ~70 de 1.258 períodos limitados, 4,5 s de CPU segurada no total; log de GC: pausas completas pelo code cache. O piso (nginx estático) é 2,0 ms. Teoria §3.7.

**Follow-ups prováveis:**
- *O que reduziria mais?* → menos CPU por requisição (busca e serialização), menos alocação (menos GC), e distribuir melhor a CPU entre nginx e APIs.
- *E mexer no período do CFS?* → `cpu_period` menor reduz a duração de cada pausa; é dependente do ambiente e pode não valer na avaliação oficial.

**O que diferencia uma resposta staff:** decompor o p99 em componentes medidos (piso, throttling, GC, serviço) antes de propor solução.

🛠️ GUIA passo 13.

---

<a id="q20"></a>
### 20. [Staff] Você tem um p99 ruim. Por onde começa a otimizar?

**Resposta curta:** medindo onde está o tempo, não adivinhando. Primeiro o piso do ambiente (o que nenhuma otimização remove); depois um perfil sob carga (JFR) para ver onde está a CPU; depois os sinais do sistema (GC, `cpu.stat`, memória). Só então mudo código, uma coisa por vez, com antes e depois.

**Explicação aprofundada:** 🔬 o JFR mostrou 71% da CPU na busca da KD-tree (`scan` como topo da pilha em 311 de 504 amostras); Jackson ~5%, Tomcat ~14%. Por isso a otimização foi na busca (folha 8, *early abandon*), não em trocar o servidor HTTP. No contêiner, o JFR não conseguiu gravar o arquivo na saída (`Unable to complete I/O operation when dumping recording`); perfilei a mesma API no host, com `-XX:ActiveProcessorCount=1`.

**Follow-ups prováveis:**
- *E async-profiler?* → melhor para código nativo e para *wall-clock*; o JFR já vem na JVM e basta para CPU Java.

**O que diferencia uma resposta staff:** institucionalizar: perfil contínuo em produção (JFR em *streaming*, Pyroscope) e orçamento de latência por componente.

🛠️ GUIA passo 13.

---

<a id="q21"></a>
### 21. [Sênior] Threads virtuais deixariam esta API mais rápida?

**Resposta curta:** não: o trabalho é CPU (busca, JSON), não espera de I/O. Threads virtuais ajudam a ter milhares de requisições **esperando** com pouca memória; aqui, com 0,45 CPU, mais concorrência só disputa a mesma cota. Medido: p99 9,1 → 13,5 ms.

**Explicação aprofundada:** com 16 threads de plataforma, o Tomcat enfileira o excesso na conexão e cada thread termina a sua requisição rápido. Com threads virtuais, todas as requisições em voo competem pela CPU ao mesmo tempo e a cauda piora.

**Follow-ups prováveis:**
- *E se a API chamasse um serviço externo?* → aí sim: a espera de I/O dominaria e as threads virtuais brilhariam.

**O que diferencia uma resposta staff:** escolher o modelo de concorrência pelo **perfil** do trabalho (CPU × I/O), com medição.

🛠️ GUIA passo 13.

---

<a id="q22"></a>
### 22. [Staff] Seu gerador de carga mede p99 de 8,7 ms e o k6 oficial, 5,9 ms, na mesma pilha. Quem está certo?

**Resposta curta:** os dois, cada um do seu ponto de vista. O meu gerador roda no macOS e passa pelo encaminhamento de porta do Docker Desktop até a VM; o k6 roda dentro da VM, perto das APIs. O piso muda, a forma não: os dois concordam em erros e na ordem das configurações. Compare sempre com o mesmo gerador e conheça o piso de cada um.

**Explicação aprofundada:** 🔬 piso medido com nginx estático: 2,0 ms do host. Na versão ingênua, os dois concordaram (p99 ~2 s, 100% erros, -6000). O formato de resultado do meu gerador é o mesmo do `results.json` oficial, com campos extras (descartes, p99 a partir do horário planejado).

**Follow-ups prováveis:**
- *Por que escrever um gerador próprio?* → para entender e testar o modelo aberto, medir omissão coordenada e reaproveitar a pontuação; o k6 continua sendo a referência.

**O que diferencia uma resposta staff:** desconfiar de comparações entre ferramentas e ambientes diferentes; a avaliação oficial roda em outra máquina (amd64), então o número local é um indicador, não uma promessa.

🛠️ GUIA passos 6 e 13.

---

<a id="q23"></a>
### 23. [Staff] Code review: o que está errado?

```kotlin
class FastKnn(private val refs: List<Reference>) : Knn {
  override fun nearest(query: DoubleArray, counters: Counters): IntArray {
    val best = PriorityQueue<Pair<Double, Int>>(compareByDescending { it.first })
    for ((i, r) in refs.withIndex()) {
      val d = sqrt(squaredDistance(query, r.vector.map { it.toFloat().toDouble() }.toDoubleArray()))
      best.add(d to i)
      if (best.size > K) best.poll()
    }
    return best.map { it.second }.toIntArray()
  }
  // poda numa árvore que alguém vai escrever depois:
  fun canPrune(bound: Double, worst: Double) = bound >= worst
}
```

**Problemas:**
1. `List<Reference>` com `DoubleArray` por vetor: ~212 bytes por vetor, 609 MB para 3M (Q4).
2. `map { … }.toDoubleArray()` aloca um array por referência **por consulta**: 3M alocações, GC constante.
3. A ida e volta para `float` muda valores (4 casas não são exatas em `float`): divergências em empates.
4. `sqrt` desnecessária: monótona, só custa.
5. A fila compara só a distância: em empate, o vencedor depende da ordem de inserção e da implementação do *heap*; o gabarito quer o menor índice.
6. `best.map` itera a `PriorityQueue` em ordem **de heap**, não de distância: os índices saem fora de ordem (o contrato pede do mais perto ao mais longe).
7. `canPrune` com `>=`: perde empates de índice menor (Q15).

**Versão corrigida:** array plano (int16 ou `float`), sem alocar no laço, distância ao quadrado, top-k por inserção com ordem (distância, índice) e poda com `>`: `TopK.kt`, `Int16Knn.kt` e `KdTreeKnn.kt` do lab.

🛠️ GUIA passos 8 a 11.

---

<a id="q24"></a>
### 24. [Staff] Agora são 300 milhões de referências, atualizadas todo dia. Desenhe.

**Resposta curta:** separar construção de serviço. Um job diário vetoriza, valida (paridade com o oráculo numa amostra) e constrói o índice em *shards*, publicando artefatos versionados; as instâncias de serviço mapeiam o *shard* que lhes cabe e trocam de versão atomicamente. Com 300M × 28 bytes = 8,4 GB só de int16, o *sharding* é obrigatório; a pergunta "exato ou aproximado" é refeita com os números novos.

**Explicação aprofundada:**
- *Sharding* natural pelas dimensões discretas (as partições do passo 10): uma consulta só precisa dos *shards* cujo limite inferior está abaixo do 5º vizinho, quase sempre um ou poucos; *scatter-gather* com orçamento de tempo.
- Memória por *shard* do tamanho do page cache de uma máquina (mmap; réplicas leem o mesmo arquivo).
- Capacidade: com ~60 µs de CPU por busca (passo 13), um núcleo faz ~15 mil buscas/s antes de HTTP e JSON; dimensione pelo p99, não pela média.
- Atualização: dupla versão em disco durante a troca; *shadow* do índice novo comparando decisões; *rollback* = remapear a versão anterior.

**O que diferencia uma resposta staff:** números em cada caixa do desenho (bytes por vetor, QPS por núcleo, tempo de construção) e o critério que faria você trocar para IVF-PQ/HNSW.

🛠️ GUIA passo 14.4.

---

<a id="q25"></a>
### 25. [Staff] GraalVM Native Image ou JVM com AOT cache para esta API?

**Resposta curta:** depende do que pesa mais. Nativo: startup em milissegundos e RSS bem menor (sem metaspace, sem JIT, sem code cache dinâmico), mas o código é compilado sem o perfil real (a menos que use PGO) e o pico de desempenho costuma ser menor que o do C2. JVM + AOT cache: mantém o C2 (que aqui se paga, como mostrou o C1 só: 894 ms), com startup e metaspace já reduzidos (1,8 s, 4,6 MB).

**Explicação aprofundada:** nesta API o caminho quente é um laço numérico curto, que o C2 otimiza muito bem; o risco do nativo é perder throughput dentro de 0,45 CPU. O ganho do nativo seria memória (mais folga nos 160 MB) e *cold start*. A resposta certa é o experimento do passo 14.2: RSS, tempo até `/ready` e p99 sob a rampa, nas duas versões. A imagem de submissão precisa ser linux/amd64, e o AOT cache é da plataforma em que foi criado.

**O que diferencia uma resposta staff:** decidir por experimento com critério definido antes (ex.: "nativo se p99 ≤ JVM + 10% e RSS ≤ 80 MB"), e considerar o custo de manter as configurações de reflexão do nativo.

🛠️ GUIA passos 13 e 14.

---

<a id="q26"></a>
### 26. [Staff] Como você operaria este serviço em produção?

**Resposta curta:** SLOs de p99 e de disponibilidade por instância; alertas para taxa de *fallback* (índice corrompido aprova tudo em silêncio), deriva da distribuição do `fraud_score` e dos vetores de entrada, RSS × limite, `throttled_usec` e pausas de GC; e um runbook para "o p99 subiu" que começa pelo piso, pela cota de CPU e pelo log de GC antes do código.

**Explicação aprofundada:** o lab mostrou que os maiores saltos de p99 vieram de memória (OOMKilled), GC do code cache e cota de CPU, não do algoritmo (passo 13). Métricas da busca: % de N visitado (detecta aumento da dimensão intrínseca) e distâncias por consulta. Deploys: índice novo em *shadow*, comparação de decisões, *rollout* progressivo.

**O que diferencia uma resposta staff:** o runbook e os alertas escritos antes do incidente, com donos, e as métricas que detectam degradação **silenciosa** (o *fail open* e a dimensão intrínseca), que nenhum erro HTTP mostraria.

🛠️ GUIA passo 14.5.

---

## Simulado: conte a história do projeto

Estrutura (3 minutos): **problema** → **medição** → **causa** → **correção** → **validação** → **números** → **o que faria em escala**.

> **Problema.** Uma API de antifraude que decide pelos 5 vizinhos mais próximos entre 3 milhões de transações, com p99 pontuado em escala logarítmica e 1 CPU + 350 MB para load balancer e duas instâncias.
>
> **Medição.** A versão óbvia levava 810 ms por consulta e 609 MB de heap; no contêiner, foi morta pelo kernel; sob a rampa do teste, 100% de erros (-6000). Escrevi um gerador de carga no modelo aberto, porque o fechado com 1 usuário dizia "p99 1,8 s, zero erros".
>
> **Causa.** Três: força bruta (42M operações por consulta), representação (objetos: 212 bytes por vetor) e a JVM no contêiner (o heap não era o que eu pedia e ~100 MB ficavam fora dele).
>
> **Correção.** Arrays planos (100×), int16 sem perda (metade da memória, exato), poda por partição (13% de N) e uma KD-tree exata (0,45% de N, 60–90 µs), fora do heap com mmap; JVM ajustada flag por flag (heap 48 MB, SerialGC, AOT cache, code cache de 32 MB). Testei um índice aproximado e descartei: perdia em exatidão e em latência.
>
> **Validação.** Toda variante passa num teste de propriedade contra a versão ingênua, além de um teste adversarial que pegou um bug de poda que os aleatórios e os 54 mil casos reais deixaram passar. Acurácia: 0 divergências do gabarito.
>
> **Números.** k6 oficial: p99 5,91 ms, 0 erros, 5228 de 6000 pontos; APIs com ~130 MB de pico em 160.
>
> **Em escala.** Índice construído fora da linha, versionado, *shardeado* pelas dimensões discretas, trocado atomicamente e validado em *shadow*; alertas para *fallback*, deriva e % de N visitado.

**Pergunta-síntese para treinar em voz alta:** *"Seu antifraude precisa responder em 10 ms no p99 dentro de um orçamento fixo de CPU e memória, e o dataset de referência vai crescer 10× no próximo ano. Que decisões você toma agora, o que mede para saber que elas continuam certas, e o que dispara a revisão?"*
