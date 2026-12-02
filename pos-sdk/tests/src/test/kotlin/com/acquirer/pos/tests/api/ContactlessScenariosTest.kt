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
import com.acquirer.terminal.simulator.FakeDevice
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** O que o cliente pode fazer em cada venda: aproximar, inserir, ou só inserir (doc §6, roadmap fase 6). */
class ContactlessScenariosTest {

    private fun terminal(
        capabilities: Set<DeviceCapability> = setOf(DeviceCapability.CONTACT, DeviceCapability.CONTACTLESS),
        contactlessMaxAmount: Long? = 10_000,
    ) = SimulatedTerminal(
        device = FakeDevice(
            deviceInfo = DeviceInfo(
                serial = "CL-0001",
                model = "Teste",
                firmware = "1.0",
                kernelVersion = "k-1",
                tamperFree = true,
                capabilities = capabilities,
            ),
        ),
        config = FakeData.terminalConfig(contactlessMaxAmount = contactlessMaxAmount),
    )

    @Test
    fun `within the contactless limit the customer may tap or insert, and a tap is approved as CONTACTLESS`() = runBlocking {
        val f = terminal()
        assertIs<InitResult.Ready>(f.start())
        f.device.holdNextCards(true)

        val session = f.sdk.startPayment(PaymentRequest(5_000, PaymentType.CREDIT))
        val events = async { session.events.toList() }
        f.device.insertCard(CoreEntryMode.CONTACTLESS)

        val receipt = assertIs<PaymentResult.Approved>(session.awaitResult()).receipt
        assertEquals(EntryMode.CONTACTLESS, receipt.entryMode)
        assertEquals(
            listOf(
                PaymentEvent.WaitingCard(setOf(EntryMode.CHIP, EntryMode.CONTACTLESS)),
                PaymentEvent.CardDetected(EntryMode.CONTACTLESS),
                PaymentEvent.Processing,
                PaymentEvent.RemoveCard,
            ),
            events.await(),
        )
    }

    @Test
    fun `above the contactless limit only the chip is offered, and a tap is refused`() = runBlocking {
        val f = terminal(contactlessMaxAmount = 10_000)
        assertIs<InitResult.Ready>(f.start())
        f.device.holdNextCards(true)

        val session = f.sdk.startPayment(PaymentRequest(12_000, PaymentType.CREDIT))
        val events = async { session.events.toList() }
        f.device.insertCard(CoreEntryMode.CONTACTLESS)

        assertEquals(SdkError.CardNotSupported, assertIs<PaymentResult.Failed>(session.awaitResult()).error)
        assertEquals(PaymentEvent.WaitingCard(setOf(EntryMode.CHIP)), events.await().first())
    }

    @Test
    fun `a reader without contactless never offers a tap, even under the limit`() = runBlocking {
        val f = terminal(capabilities = setOf(DeviceCapability.CONTACT))
        assertIs<InitResult.Ready>(f.start())

        val session = f.sdk.startPayment(PaymentRequest(5_000, PaymentType.CREDIT))
        val events = async { session.events.toList() }

        assertIs<PaymentResult.Approved>(session.awaitResult())
        assertEquals(PaymentEvent.WaitingCard(setOf(EntryMode.CHIP)), events.await().first())
    }

    @Test
    fun `with contactless disabled in the configuration only the chip is offered`() = runBlocking {
        val f = terminal(contactlessMaxAmount = null)
        assertIs<InitResult.Ready>(f.start())

        val session = f.sdk.startPayment(PaymentRequest(5_000, PaymentType.CREDIT))
        val events = async { session.events.toList() }

        assertIs<PaymentResult.Approved>(session.awaitResult())
        assertEquals(PaymentEvent.WaitingCard(setOf(EntryMode.CHIP)), events.await().first())
    }

    @Test
    fun `a card presented before the sdk starts waiting is not lost`() = runBlocking<Unit> {
        val f = terminal()
        assertIs<InitResult.Ready>(f.start())
        f.device.holdNextCards(true)

        // O cliente encosta o cartão antes de o SDK começar a esperar (a tela pode mostrar o botão antes).
        f.device.insertCard(CoreEntryMode.CHIP)

        assertIs<PaymentResult.Approved>(f.sdk.pay(amount = 5_000))
    }
}
