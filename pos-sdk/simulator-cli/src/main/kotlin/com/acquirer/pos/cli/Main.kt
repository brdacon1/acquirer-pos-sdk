package com.acquirer.pos.cli

import com.acquirer.pos.sdk.AppSelectionAnswer
import com.acquirer.pos.sdk.EntryMode
import com.acquirer.pos.sdk.PaymentEvent
import com.acquirer.pos.sdk.PaymentRequest
import com.acquirer.pos.sdk.PaymentSession
import com.acquirer.pos.sdk.PaymentType
import com.acquirer.pos.simulation.SimulatedCapability
import com.acquirer.pos.simulation.SimulatedPos
import com.acquirer.pos.simulation.SimulationProfile
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.concurrent.thread

/**
 * Terminal de simulação do SDK, sem Android. Usa só a fachada pública.
 *
 * Comandos: `init`, `venda <centavos> [credito|debito|voucher]`, `sair`.
 * Durante a venda, responda ao que o terminal pedir: `chip`, `aprox` ou `cancelar`;
 * quando pedir a senha, digite de 4 a 6 dígitos (a senha de teste é 1234).
 */
fun main() = runBlocking {
    val input = Channel<String>(Channel.UNLIMITED)
    thread(isDaemon = true) {
        while (true) {
            val line = readlnOrNull() ?: break
            input.trySend(line.trim())
        }
        input.close()
    }

    val pos = SimulatedPos.create(
        SimulationProfile(
            model = "Simulador CLI",
            serial = "SIM-CLI-0001",
            capabilities = setOf(SimulatedCapability.CONTACT, SimulatedCapability.CONTACTLESS, SimulatedCapability.PIN_PAD),
            contactlessMaxAmountCents = 10_000,
            cardPin = "1234",
        ),
    )
    println("Terminal de simulação pronto. Comandos: init, venda <centavos> [credito|debito|voucher], sair")

    for (line in input) {
        val parts = line.split(" ").filter { it.isNotBlank() }
        when (parts.firstOrNull()) {
            null -> Unit
            "init" -> println("Inicialização: ${pos.sdk.initialize()}")
            "venda" -> sale(pos, parts, input)
            "sair" -> break
            else -> println("Comando desconhecido: $line")
        }
    }
    println("Encerrado.")
}

private suspend fun sale(pos: SimulatedPos, parts: List<String>, input: Channel<String>) {
    val cents = parts.getOrNull(1)?.toLongOrNull()
    val type = when (parts.getOrNull(2) ?: "credito") {
        "credito" -> PaymentType.CREDIT
        "debito" -> PaymentType.DEBIT
        "voucher" -> PaymentType.VOUCHER
        else -> null
    }
    if (cents == null || type == null) {
        println("Uso: venda <centavos> [credito|debito|voucher]")
        return
    }

    val session = pos.sdk.startPayment(PaymentRequest(cents, type))
    coroutineScope {
        val collector = launch {
            session.events.collect { event ->
                println("  evento: $event")
                when (event) {
                    is PaymentEvent.WaitingCard -> answerCard(pos, session, input)
                    is PaymentEvent.EnterPin -> answerPin(pos, session, input)
                    is PaymentEvent.SelectApplication -> session.answer(AppSelectionAnswer(0))
                    else -> Unit
                }
            }
        }
        val result = session.await()
        collector.cancel()
        println("Resultado: $result")
    }
}

private suspend fun answerCard(pos: SimulatedPos, session: PaymentSession, input: Channel<String>) {
    while (true) {
        when (input.receive()) {
            "chip" -> return pos.presentCard(EntryMode.CHIP)
            "aprox" -> return pos.presentCard(EntryMode.CONTACTLESS)
            "cancelar" -> return session.cancel()
            else -> println("  responda: chip, aprox ou cancelar")
        }
    }
}

private suspend fun answerPin(pos: SimulatedPos, session: PaymentSession, input: Channel<String>) {
    while (true) {
        val answer = input.receive()
        when {
            answer == "cancelar" -> return session.cancel()
            answer.length in 4..6 && answer.all { it in '0'..'9' } -> return pos.enterPin(answer)
            else -> println("  digite de 4 a 6 dígitos, ou cancelar")
        }
    }
}
