package dev.handson.fraudlab.instrument

import java.util.Locale

/**
 * Heap ocupado depois de pedir coleta de lixo. É uma estimativa (System.gc() é um pedido), mas boa o bastante para
 * comparar formatos de dados que diferem em dezenas de MB. Para medir de verdade: JFR, `jcmd GC.class_histogram`.
 */
fun usedHeapBytes(): Long {
  val rt = Runtime.getRuntime()
  repeat(3) {
    System.gc()
    Thread.sleep(50)
  }
  return rt.totalMemory() - rt.freeMemory()
}

fun formatBytes(bytes: Long): String = when {
  bytes >= 1L shl 20 -> String.format(Locale.ROOT, "%.1f MB", bytes / 1048576.0)
  bytes >= 1L shl 10 -> String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0)
  else -> "$bytes B"
}
