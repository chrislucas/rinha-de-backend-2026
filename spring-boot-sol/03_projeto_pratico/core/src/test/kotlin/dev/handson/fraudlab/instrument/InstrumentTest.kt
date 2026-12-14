package dev.handson.fraudlab.instrument

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class InstrumentTest {
  /** Vetores do SplitMix64: os mesmos nos testes dos esqueletos Go, Java e Rust. */
  @Test
  fun rngMatchesSplitMix64Vectors() {
    val r = Rng(0)
    assertEquals(0xE220A8397B1DCDAFuL, r.nextULong())
    assertEquals(0x6E789E6AA1B965F4uL, r.nextULong())
    assertEquals(0x06C45D188009454FuL, r.nextULong())

    val r7 = Rng(7)
    assertEquals(listOf(87, 4, 46, 3, 74), List(5) { r7.nextInt(100) })

    val a = MutableList(10) { it }
    Rng(42).shuffle(a)
    assertEquals(listOf(0, 9, 5, 8, 6, 4, 7, 2, 1, 3), a)
  }

  @Test
  fun countersCountAndOffIsNoOp() {
    val c = Counters()
    c.inc("b")
    c.add("a", 41)
    c.inc("a")
    assertEquals(42, c["a"])
    assertEquals(listOf("a", "b"), c.names())
    assertTrue("a 42" in c.toString(), c.toString())
    c.reset()
    assertEquals(0, c["a"])
    Counters.OFF.inc("x")
    assertEquals(0, Counters.OFF["x"])
  }

  @Test
  fun tracerIndentsLimitsAndIsLazyWhenOff() {
    val t = Tracer(limit = 2)
    t.event(0) { "raiz" }
    t.event(2) { "folha 1" }
    t.event(1) { "descartado" }
    assertEquals(listOf("raiz", "    folha 1"), t.events())
    assertEquals(1, t.dropped)
    Tracer.OFF.event(0) { throw AssertionError("montou a mensagem com o tracer desligado") }
  }

  @Test
  fun benchOrdersStats() {
    var calls = 0
    val s = measure("soma", warmup = 2, runs = 5) { ++calls }
    assertEquals(7, calls)
    assertEquals(5, s.runs)
    assertTrue(s.minNanos <= s.medianNanos && s.medianNanos <= s.maxNanos, s.toString())
  }

  @Test
  fun forAllReportsSeedAndCase() {
    forAll(1, 200, { it.nextInt(10) }) { assertTrue(it in 0..9) }
    val e = assertFailsWith<AssertionError> {
      forAll(3, 200, { it.nextInt(10) }) { if (it == 9) throw AssertionError("achei 9") }
    }
    assertTrue("seed=3" in e.message!! && "caso: 9" in e.message!!, e.message)
  }
}
