package dev.handson.fraudlab.api

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication

@SpringBootApplication
class FraudApiApplication

fun main(args: Array<String>) {
  runApplication<FraudApiApplication>(*args)
}
