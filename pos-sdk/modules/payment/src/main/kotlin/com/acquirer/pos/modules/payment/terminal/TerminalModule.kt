package com.acquirer.pos.modules.payment.terminal

import com.acquirer.pos.modules.acquirer.data.datasource.AcquirerDatasource
import com.acquirer.terminal.system.domain.entity.CoreServices
import com.acquirer.pos.modules.payment.terminal.data.datasource.TerminalDatasource
import com.acquirer.pos.modules.payment.terminal.data.repository.TerminalRemoteRepositoryImpl
import com.acquirer.pos.modules.payment.terminal.data.repository.TerminalRepositoryImpl
import com.acquirer.pos.modules.payment.terminal.domain.repository.TerminalRemoteRepository
import com.acquirer.pos.modules.payment.terminal.domain.repository.TerminalRepository
import com.acquirer.pos.modules.payment.terminal.domain.usecase.GetDiagnosticsUseCase
import com.acquirer.pos.modules.payment.terminal.domain.usecase.InitializeTerminalUseCase
import com.acquirer.pos.modules.payment.terminal.domain.usecase.ShutdownTerminalUseCase
import com.acquirer.pos.modules.payment.terminal.domain.usecase.SyncTerminalUseCase
import com.acquirer.pos.modules.payment.transaction.TransactionModule
import com.acquirer.terminal.device.DeviceBinds
import com.acquirer.terminal.device.KernelBinds

/** Terminal: configuração, tabelas, estado, inicialização, sincronismo e diagnóstico. */
class TerminalModule(
    storage: TerminalDatasource,
    acquirer: AcquirerDatasource,
    device: DeviceBinds,
    kernel: KernelBinds,
    services: CoreServices,
    transaction: TransactionModule,
) {
    val repository: TerminalRepository = TerminalRepositoryImpl(storage, services.clock)
    val remote: TerminalRemoteRepository = TerminalRemoteRepositoryImpl(acquirer)

    val initialize by lazy {
        InitializeTerminalUseCase(services, device.repository, repository, remote, kernel.cards, transaction.recovery)
    }
    val sync by lazy {
        SyncTerminalUseCase(services, device.repository, repository, remote, kernel.cards, transaction.drainer)
    }
    val shutdown by lazy { ShutdownTerminalUseCase(repository, kernel.cards) }
    val diagnostics by lazy { GetDiagnosticsUseCase(services, repository, transaction.outbox) }
}
