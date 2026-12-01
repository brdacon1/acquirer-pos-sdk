
package com.acquirer.terminal.device.data.repository

import com.acquirer.terminal.device.domain.repository.KernelRepository
import com.acquirer.terminal.contract.kernel.HostEmvResult
import com.acquirer.terminal.contract.kernel.KernelAid
import com.acquirer.terminal.contract.kernel.KernelCallbacks
import com.acquirer.terminal.contract.kernel.KernelCapk
import com.acquirer.terminal.contract.kernel.KernelDatasource
import com.acquirer.terminal.contract.kernel.KernelStartRequest
import com.acquirer.terminal.contract.flatten
import com.acquirer.terminal.contract.guard

class KernelRepositoryImpl(private val datasource: KernelDatasource) : KernelRepository {
    override suspend fun loadTables(aids: List<KernelAid>, capks: List<KernelCapk>) =
        guard { datasource.loadTables(aids, capks) }.flatten()
    override suspend fun start(request: KernelStartRequest, callbacks: KernelCallbacks) =
        guard { datasource.start(request, callbacks) }
    override suspend fun complete(result: HostEmvResult) = guard { datasource.complete(result) }
}
