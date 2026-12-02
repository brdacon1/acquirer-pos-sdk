package com.acquirer.pos.mockdata

import com.acquirer.pos.modules.acquirer.data.datasource.FakeHost
import com.acquirer.pos.modules.acquirer.data.datasource.HmacSigner
import com.acquirer.pos.modules.payment.terminal.data.datasource.InMemoryTerminalDatasource
import com.acquirer.pos.modules.payment.transaction.data.datasource.InMemoryOutboxDatasource
import com.acquirer.pos.modules.payment.transaction.data.datasource.InMemoryTransactionDatasource

import com.acquirer.pos.implementation.AcquirerPosDependencies
import com.acquirer.pos.implementation.createAcquirerPos
import com.acquirer.pos.modules.payment.terminal.data.model.EmvTablesCodec
import com.acquirer.pos.modules.payment.terminal.data.model.TerminalConfigCodec
import com.acquirer.pos.modules.payment.terminal.domain.entity.EmvTables
import com.acquirer.pos.modules.payment.terminal.domain.entity.TerminalConfig
import com.acquirer.pos.sdk.AcquirerPos
import com.acquirer.pos.sdk.InitResult
import com.acquirer.terminal.contract.kernel.KernelDatasource
import com.acquirer.terminal.contract.security.LogRecord
import com.acquirer.terminal.simulator.ChipProfile
import com.acquirer.terminal.simulator.FakeDevice
import com.acquirer.terminal.simulator.FakeKernel
import com.acquirer.terminal.simulator.FakePrinter
import com.acquirer.terminal.simulator.FakeSystemDatasource

/**
 * Terminal simulado completo: o SDK real montado com fakes em cada módulo.
 *
 * É o ponto de entrada para o time do app desenvolver sem terminal e para os testes: cada módulo
 * recebe o datasource simulado e os handles (leitor, kernel, backend, sistema) ficam expostos.
 *
 * ```kotlin
 * val terminal = SimulatedTerminal()
 * terminal.start()
 * val session = terminal.sdk.startPayment(PaymentRequest(5_000, PaymentType.CREDIT))
 * ```
 */
class SimulatedTerminal(
    chip: ChipProfile = ChipProfile(),
    val config: TerminalConfig = FakeData.terminalConfig(),
    val tables: EmvTables = FakeData.tables(),
    /** Leitor simulado: define modelo, serial e capacidades (contato, aproximação) do terminal. */
    val device: FakeDevice = FakeDevice(),
) {
    val system = FakeSystemDatasource()
    val clock = system
    val ids = system
    val printerHardware = FakePrinter()
    val kernel = FakeKernel(chip)
    private val signer = HmacSigner("chave-de-simulacao-nao-usar-em-producao".toByteArray())
    val host = FakeHost(signer)
    val transactions = InMemoryTransactionDatasource()
    val outbox = InMemoryOutboxDatasource()
    val storage = InMemoryTerminalDatasource()

    /** Registros de log já filtrados, para asserções. */
    val log: List<LogRecord> get() = system.records

    val sdk: AcquirerPos = createAcquirerPos(
        AcquirerPosDependencies(
            device = device,
            printer = printerHardware,
            kernel = kernel,
            system = system,
            acquirer = host,
            transactions = transactions,
            outbox = outbox,
            terminal = storage,
        ),
    )

    /** Publica config e tabelas assinadas, como o backend faria. */
    fun publish(config: TerminalConfig = this.config, tables: EmvTables = this.tables) {
        host.publishConfig(TerminalConfigCodec.encode(config))
        host.publishTables(EmvTablesCodec.encode(tables), tables.version)
    }

    /** Publica e inicializa o SDK. */
    suspend fun start(): InitResult {
        publish()
        return sdk.initialize()
    }
}

/**
 * Ponto de entrada para o app em desenvolvimento: `AcquirerPos.create()` devolve um SDK com a máquina simulada,
 * já com a configuração publicada. Basta `import com.acquirer.pos.mockdata.create`.
 */
fun AcquirerPos.Companion.create(): AcquirerPos = SimulatedTerminal().apply { publish() }.sdk
