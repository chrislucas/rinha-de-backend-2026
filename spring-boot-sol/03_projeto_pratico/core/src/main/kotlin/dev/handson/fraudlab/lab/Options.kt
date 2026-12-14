package dev.handson.fraudlab.lab

/** Opções `--nome valor` dos argumentos de um experimento (o que vem depois do nome dele na CLI). */
fun Env.option(name: String): String? {
  val i = args.indexOf("--$name")
  return if (i >= 0 && i + 1 < args.size) args[i + 1] else null
}

fun Env.intOption(name: String, default: Int): Int = option(name)?.toInt() ?: default

fun Env.flag(name: String): Boolean = "--$name" in args
