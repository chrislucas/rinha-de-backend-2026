package dev.handson.fraudlab

import dev.handson.fraudlab.experiments.registry
import dev.handson.fraudlab.lab.runCli
import kotlin.system.exitProcess

/** Comando lab: lista e roda os experimentos do laboratório. */
fun main(args: Array<String>) {
  exitProcess(runCli(args.toList(), System.out, System.err, registry()))
}
