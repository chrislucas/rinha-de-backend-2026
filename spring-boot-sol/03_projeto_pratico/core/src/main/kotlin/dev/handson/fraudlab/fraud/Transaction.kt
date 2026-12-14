package dev.handson.fraudlab.fraud

import com.fasterxml.jackson.annotation.JsonProperty

// O payload de POST /fraud-score (docs/br/API.md). É o contrato: vem pronto no esqueleto.
// Nomes do JSON explícitos: `tx_count_24h` e `is_online` não saem certos de nenhuma estratégia de nomes.

data class Transaction(
  @param:JsonProperty("id") val id: String,
  @param:JsonProperty("transaction") val transaction: TxInfo,
  @param:JsonProperty("customer") val customer: Customer,
  @param:JsonProperty("merchant") val merchant: Merchant,
  @param:JsonProperty("terminal") val terminal: Terminal,
  @param:JsonProperty("last_transaction") val lastTransaction: LastTransaction?,
)

data class TxInfo(
  @param:JsonProperty("amount") val amount: Double,
  @param:JsonProperty("installments") val installments: Int,
  @param:JsonProperty("requested_at") val requestedAt: String,
)

data class Customer(
  @param:JsonProperty("avg_amount") val avgAmount: Double,
  @param:JsonProperty("tx_count_24h") val txCount24h: Int,
  @param:JsonProperty("known_merchants") val knownMerchants: List<String>,
)

data class Merchant(
  @param:JsonProperty("id") val id: String,
  @param:JsonProperty("mcc") val mcc: String,
  @param:JsonProperty("avg_amount") val avgAmount: Double,
)

data class Terminal(
  @param:JsonProperty("is_online") val isOnline: Boolean,
  @param:JsonProperty("card_present") val cardPresent: Boolean,
  @param:JsonProperty("km_from_home") val kmFromHome: Double,
)

data class LastTransaction(
  @param:JsonProperty("timestamp") val timestamp: String,
  @param:JsonProperty("km_from_current") val kmFromCurrent: Double,
)

/** A resposta de POST /fraud-score. */
data class FraudResponse(
  @get:JsonProperty("approved") val approved: Boolean,
  @get:JsonProperty("fraud_score") val fraudScore: Double,
)
