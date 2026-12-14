package dev.handson.fraudlab.rinha

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/**
 * Onde estão os arquivos do desafio (`resources/` e `test/` do repositório da Rinha) e os dados pré-processados do lab.
 *
 * - `RINHA_DIR`: raiz do repositório da Rinha. Sem ela, sobe a partir do diretório atual até achar
 *   `resources/references.json.gz` (o lab mora em `spring-boot-sol/03_projeto_pratico/`, dois níveis abaixo).
 * - `FRAUDLAB_DATA`: pasta dos binários gerados por `lab preprocessar`. Sem ela, `data/` na raiz do projeto.
 */
class RinhaFiles(val root: Path, val dataDir: Path) {
  val references: Path get() = root.resolve("resources/references.json.gz")
  val exampleReferences: Path get() = root.resolve("resources/example-references.json")
  val examplePayloads: Path get() = root.resolve("resources/example-payloads.json")
  val mccRisk: Path get() = root.resolve("resources/mcc_risk.json")
  val normalization: Path get() = root.resolve("resources/normalization.json")
  val testData: Path get() = root.resolve("test/test-data.json")

  /** Um arquivo de dados do lab (ex.: `references.i16`). */
  fun data(name: String): Path = dataDir.resolve(name)

  companion object {
    fun locate(start: Path = Paths.get("").toAbsolutePath()): RinhaFiles {
      val root = System.getenv("RINHA_DIR")?.let { Paths.get(it) }
        ?: findUp(start) { Files.exists(it.resolve("resources/references.json.gz")) }
        ?: error("não achei o repositório da Rinha a partir de $start: defina RINHA_DIR")
      val data = System.getenv("FRAUDLAB_DATA")?.let { Paths.get(it) }
        ?: (findUp(start) { Files.exists(it.resolve("settings.gradle.kts")) && Files.isDirectory(it.resolve("core")) }
          ?: start).resolve("data")
      return RinhaFiles(root.toAbsolutePath().normalize(), data.toAbsolutePath().normalize())
    }

    private fun findUp(start: Path, accept: (Path) -> Boolean): Path? {
      var dir: Path? = start.toAbsolutePath()
      while (dir != null) {
        if (accept(dir)) return dir
        dir = dir.parent
      }
      return null
    }
  }
}
