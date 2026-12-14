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

# Pré-processamento das referências para data/ (passo 9).
data: install
	core/build/install/lab/bin/lab preprocessar $(ARGS)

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
