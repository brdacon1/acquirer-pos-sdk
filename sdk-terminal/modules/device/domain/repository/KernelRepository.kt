
package com.acquirer.terminal.device.domain.repository

import com.acquirer.terminal.contract.kernel.HostEmvResult
import com.acquirer.terminal.contract.kernel.KernelAid
import com.acquirer.terminal.contract.kernel.KernelCallbacks
import com.acquirer.terminal.contract.kernel.KernelCapk
import com.acquirer.terminal.contract.kernel.KernelOutcome
import com.acquirer.terminal.contract.kernel.KernelStart
import com.acquirer.terminal.contract.kernel.KernelStartRequest
import com.acquirer.terminal.contract.Outcome

/** Kernel EMV do fabricante (L2), visto pelo domínio. Use [CardRepository] para o fluxo de venda. */
interface KernelRepository {
    suspend fun loadTables(aids: List<KernelAid>, capks: List<KernelCapk>): Outcome<Unit>
    suspend fun start(request: KernelStartRequest, callbacks: KernelCallbacks): Outcome<KernelStart>
    suspend fun complete(result: HostEmvResult): Outcome<KernelOutcome>
}
