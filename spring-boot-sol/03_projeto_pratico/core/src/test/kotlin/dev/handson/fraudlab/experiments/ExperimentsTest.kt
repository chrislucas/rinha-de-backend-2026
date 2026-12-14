package dev.handson.fraudlab.experiments

import dev.handson.fraudlab.lab.Exit
import dev.handson.fraudlab.lab.runCli
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// Desvio do kit: os experimentos deste lab carregam os 3 milhões de vetores, então o teste não roda todos;
// confere a lista e o experimento pronto. O comportamento do placeholder está em CliTest.
class ExperimentsTest {
  private fun run(vararg args: String): Pair<Int, String> {
    val bytes = ByteArrayOutputStream()
    val ps = PrintStream(bytes, true, Charsets.UTF_8)
    return runCli(args.toList(), ps, ps, registry()) to bytes.toString(Charsets.UTF_8)
  }

  @Test
  fun listShowsEveryExperimentAndInstrumentsRun() {
    val (listCode, list) = run()
    assertEquals(Exit.OK, listCode)
    for (e in registry().all) assertTrue(e.name in list, list)
    val (code, out) = run("instrumentos", "--seed", "42")
    assertEquals(Exit.OK, code, out)
    assertTrue("saída:   [0, 1, 2, 3, 4, 5, 6, 7]" in out && "comparisons" in out, out)
  }
}
