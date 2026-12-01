package com.acquirer.pos.tests.modules.terminal

import com.acquirer.pos.modules.payment.transaction.data.datasource.InMemoryOutboxDatasource
import com.acquirer.pos.modules.payment.terminal.data.datasource.InMemoryTerminalDatasource
import com.acquirer.pos.modules.payment.transaction.data.datasource.InMemoryTransactionDatasource

import com.acquirer.pos.tests.testing.*

import com.acquirer.terminal.contract.device.IntegrityVerdict

import com.acquirer.pos.modules.payment.transaction.domain.usecase.DrainOutboxUseCase
import com.acquirer.terminal.contract.Failure
import com.acquirer.pos.modules.payment.terminal.data.model.EmvTablesCodec
import com.acquirer.pos.modules.payment.terminal.data.model.TerminalConfigCodec
import com.acquirer.pos.modules.payment.terminal.data.repository.TerminalRepositoryImpl
import com.acquirer.pos.modules.payment.terminal.domain.entity.CoreState
import com.acquirer.pos.modules.payment.terminal.domain.entity.Fetched
import com.acquirer.pos.modules.payment.terminal.domain.entity.InitResult
import com.acquirer.pos.modules.payment.terminal.domain.usecase.InitializeTerminalUseCase
import com.acquirer.pos.modules.payment.transaction.domain.usecase.RecoverTransactionsUseCase
import com.acquirer.pos.tests.testing.StubAcquirer
import com.acquirer.pos.tests.testing.StubCards
import com.acquirer.pos.tests.testing.StubDevice
import com.acquirer.pos.tests.testing.FakeRemote
import com.acquirer.pos.tests.testing.FixedClock
import com.acquirer.terminal.contract.DeviceCapability
import com.acquirer.terminal.contract.DeviceInfo
import com.acquirer.pos.modules.acquirer.domain.entity.SignedPayload
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/** Inicialização do terminal (doc §4): bloqueios, falhas e uso offline da última configuração. */
class InitializeTerminalUseCaseTest {

    private val clock = FixedClock()
    private val services = services(clock)
    private val transactions = InMemoryTransactionDatasource()
    private val outbox = InMemoryOutboxDatasource()
    private val device = StubDevice()
    private val remote = FakeRemote()
    private val cards = StubCards(amount = 0)

    private fun initialize(storage: InMemoryTerminalDatasource = InMemoryTerminalDatasource()): Pair<InitializeTerminalUseCase, TerminalRepositoryImpl> {
        val terminal = TerminalRepositoryImpl(storage, clock)
        val recovery = RecoverTransactionsUseCase(services, transactions, DrainOutboxUseCase(services, outbox, transactions, com.acquirer.pos.tests.testing.StubAcquirer()))
        return InitializeTerminalUseCase(services, device, terminal, remote, cards, recovery) to terminal
    }

    private fun configPayload(minSdk: String = "0.1.0") =
        Fetched(SignedPayload(TerminalConfigCodec.encode(testConfig(minSdk)), ByteArray(0)), emptyList())

    private fun tablesPayload() = Fetched(SignedPayload(EmvTablesCodec.encode(testTables()), ByteArray(0)), emptyList())

    @Test
    fun `tampered device is blocked`() = runBlocking {
        device.replaceInfo(DeviceInfo("T-1", "Teste", "1.0", "k", tamperFree = false, capabilities = setOf(DeviceCapability.CONTACT)))
        val (init, terminal) = initialize()

        assertEquals(InitResult.Blocked("TAMPER_DETECTED"), init())
        assertEquals(CoreState.BLOCKED, terminal.current.status)
    }

    @Test
    fun `compromised environment is blocked with the checker's reason`() = runBlocking {
        device.integrity = IntegrityVerdict.Compromised("ROOT_DETECTED")
        val (init, _) = initialize()

        assertEquals(InitResult.Blocked("ROOT_DETECTED"), init())
    }

    @Test
    fun `terminal without a contact reader cannot start`() = runBlocking {
        device.replaceInfo(DeviceInfo("T-1", "Teste", "1.0", "k", tamperFree = true, capabilities = setOf(DeviceCapability.MAGSTRIPE)))
        val (init, terminal) = initialize()

        assertEquals(InitResult.Failed(Failure.CardNotSupported), init())
        assertEquals(CoreState.NOT_INITIALIZED, terminal.current.status)
    }

    @Test
    fun `without any configuration the terminal stays not initialized`() = runBlocking {
        val (init, terminal) = initialize()

        assertEquals(InitResult.Failed(Failure.NotInitialized), init())
        assertEquals(CoreState.NOT_INITIALIZED, terminal.current.status)
    }

    @Test
    fun `an SDK older than the minimum from the config is blocked`() = runBlocking {
        remote.config = configPayload(minSdk = "9.0.0")
        val (init, _) = initialize()

        assertEquals(InitResult.Blocked("SDK_VERSION_BLOCKED"), init())
    }

    @Test
    fun `fresh config and tables bring the terminal to READY and load the kernel`() = runBlocking {
        remote.config = configPayload()
        remote.tables = tablesPayload()
        val (init, terminal) = initialize()

        assertEquals(InitResult.Ready(emptyList()), init())
        assertEquals(CoreState.READY, terminal.current.status)
        assertEquals(1, cards.loadTablesCalls)
    }

    @Test
    fun `offline start uses the last stored config and reports the failed fetch`() = runBlocking {
        val storage = InMemoryTerminalDatasource()
        TerminalRepositoryImpl(storage, clock).commitConfig(SignedPayload(TerminalConfigCodec.encode(testConfig()), ByteArray(0)))
        remote.config = Fetched(null, listOf("CONFIG_FETCH_FAILED"))
        val (init, terminal) = initialize(storage)

        val result = assertIs<InitResult.Ready>(init())

        assertTrue("CONFIG_FETCH_FAILED" in result.warnings)
        assertEquals(CoreState.READY, terminal.current.status)
        assertEquals(17, terminal.current.config!!.version)
    }

    @Test
    fun `second call returns the cached result without repeating the work`() = runBlocking {
        remote.config = configPayload()
        remote.tables = tablesPayload()
        val (init, _) = initialize()

        val first = init()
        val second = init()

        assertEquals(first, second)
        assertEquals(1, cards.loadTablesCalls)
    }
}
