
package com.acquirer.terminal.device.data.repository

import com.acquirer.terminal.device.domain.repository.DeviceRepository
import com.acquirer.terminal.device.domain.repository.CardRepository
import com.acquirer.terminal.device.domain.repository.KernelRepository
import com.acquirer.terminal.contract.kernel.HostEmvResult
import com.acquirer.terminal.contract.kernel.KernelAid
import com.acquirer.terminal.contract.kernel.KernelCallbacks
import com.acquirer.terminal.contract.kernel.KernelCapk
import com.acquirer.terminal.contract.kernel.KernelStartRequest
import com.acquirer.terminal.contract.EntryMode
import com.acquirer.terminal.contract.Outcome

/** Cartão = leitor (device) + kernel. Não conhece tabelas do terminal: quem traduz é o módulo terminal. */
class CardRepositoryImpl(
    private val device: DeviceRepository,
    private val kernel: KernelRepository,
) : CardRepository {
    override suspend fun waitCard(modes: Set<EntryMode>, timeoutMillis: Long): Outcome<EntryMode> =
        device.waitCard(modes, timeoutMillis)
    override suspend fun waitRemoval(): Outcome<Unit> = device.waitRemoval()
    override fun cancelWait() = device.cancelWait()
    override suspend fun loadTables(aids: List<KernelAid>, capks: List<KernelCapk>): List<String> =
        when (kernel.loadTables(aids, capks)) {
            is Outcome.Ok -> emptyList()
            is Outcome.Failed -> listOf("KERNEL_LOAD_FAILED")
        }
    override suspend fun start(request: KernelStartRequest, callbacks: KernelCallbacks) =
        kernel.start(request, callbacks)
    override suspend fun complete(result: HostEmvResult) = kernel.complete(result)
}
