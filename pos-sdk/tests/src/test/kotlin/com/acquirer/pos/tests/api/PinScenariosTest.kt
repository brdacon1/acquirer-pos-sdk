package com.acquirer.pos.tests.api

import com.acquirer.pos.mockdata.FakeData
import com.acquirer.pos.mockdata.SimulatedTerminal
import com.acquirer.pos.sdk.EntryMode
import com.acquirer.pos.sdk.InitResult
import com.acquirer.pos.sdk.PaymentEvent
import com.acquirer.pos.sdk.PaymentRequest
import com.acquirer.pos.sdk.PaymentResult
import com.acquirer.pos.sdk.PaymentType
import com.acquirer.pos.sdk.SdkError
import com.acquirer.terminal.contract.DeviceCapability
import com.acquirer.terminal.contract.DeviceInfo
import com.acquirer.terminal.contract.EntryMode as CoreEntryMode
import com.acquirer.terminal.simulator.ChipProfile
import com.acquirer.terminal.simulator.FakeDevice
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** Senha do cartão com chip: o SDK pede o PIN, conta tentativas e bloqueia (cartão com PIN configurado). */
class PinScenariosTest {

    private val cardPin = "1234"

    private fun terminal(
        capabilities: Set<DeviceCapability> = setOf(DeviceCapability.CONTACT, DeviceCapability.CONTACTLESS, DeviceCapability.PIN_PAD),
    ) = SimulatedTerminal(
        chip = ChipProfile(pin = cardPin),
        device = FakeDevice(
            deviceInfo = DeviceInfo(
                serial = "PIN-0001",
                model = "Teste",
                firmware = "1.0",
                kernelVersion = "k-1",
                tamperFree = true,
                capabilities = capabilities,
            ),
        ),
        config = FakeData.terminalConfig(contactlessMaxAmount = 10_000),
    )

    /**
     * Venda que responde cada EnterPin com a próxima senha da lista; sem senha restante, cancela.
     * Devolve o resultado e os eventos recebidos, na ordem.
     */
    private suspend fun runWithPins(
        f: SimulatedTerminal,
        pins: List<String?>,
    ): Pair<PaymentResult, List<PaymentEvent>> = coroutineScope {
        val session = f.sdk.startPayment(PaymentRequest(5_000, PaymentType.CREDIT))
        val queue = ArrayDeque(pins)
        val seen = mutableListOf<PaymentEvent>()
        val collector = async {
            session.events.collect { event ->
                seen += event
                if (event is PaymentEvent.EnterPin) {
                    val next = queue.removeFirstOrNull()
                    if (next == null) session.cancel() else f.device.submitPin(next)
                }
            }
        }
        val result = session.awaitResult()
        collector.await()
        result to seen
    }

    @Test
    fun `chip sale asks for the PIN and is approved with the right one`() = runBlocking<Unit> {
        val f = terminal()
        assertIs<InitResult.Ready>(f.start())

        val (result, events) = runWithPins(f, listOf(cardPin))

        assertIs<PaymentResult.Approved>(result)
        assertEquals(
            listOf(PaymentEvent.EnterPin(3)),
            events.filterIsInstance<PaymentEvent.EnterPin>(),
        )
    }

    @Test
    fun `wrong PIN asks again with one attempt fewer, then the card blocks after the last one`() = runBlocking<Unit> {
        val f = terminal()
        assertIs<InitResult.Ready>(f.start())

        val (result, events) = runWithPins(f, listOf("0000", "1111", "2222"))

        assertEquals(PaymentResult.Failed(SdkError.PinBlocked), result)
        assertEquals(
            listOf(PaymentEvent.EnterPin(3), PaymentEvent.EnterPin(2), PaymentEvent.EnterPin(1)),
            events.filterIsInstance<PaymentEvent.EnterPin>(),
        )
    }

    @Test
    fun `a wrong PIN followed by the right one is approved`() = runBlocking<Unit> {
        val f = terminal()
        assertIs<InitResult.Ready>(f.start())

        val (result, events) = runWithPins(f, listOf("0000", cardPin))

        assertIs<PaymentResult.Approved>(result)
        assertEquals(
            listOf(PaymentEvent.EnterPin(3), PaymentEvent.EnterPin(2)),
            events.filterIsInstance<PaymentEvent.EnterPin>(),
        )
    }

    @Test
    fun `cancelling at the PIN prompt ends the sale as cancelled`() = runBlocking<Unit> {
        val f = terminal()
        assertIs<InitResult.Ready>(f.start())

        val (result, _) = runWithPins(f, listOf(null))

        assertEquals(PaymentResult.Cancelled, result)
    }

    @Test
    fun `contactless sale does not ask for the PIN`() = runBlocking<Unit> {
        val f = terminal()
        assertIs<InitResult.Ready>(f.start())
        f.device.holdNextCards(true)

        val session = f.sdk.startPayment(PaymentRequest(5_000, PaymentType.CREDIT))
        val events = async { session.events.toList() }
        f.device.insertCard(CoreEntryMode.CONTACTLESS)

        val receipt = assertIs<PaymentResult.Approved>(session.awaitResult()).receipt
        assertEquals(EntryMode.CONTACTLESS, receipt.entryMode)
        assertEquals(emptyList(), events.await().filterIsInstance<PaymentEvent.EnterPin>())
    }
}
