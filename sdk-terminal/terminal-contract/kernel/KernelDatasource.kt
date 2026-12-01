package com.acquirer.terminal.contract.kernel

import com.acquirer.terminal.contract.kernel.KernelAid
import com.acquirer.terminal.contract.kernel.KernelCapk
import com.acquirer.terminal.contract.kernel.HostEmvResult
import com.acquirer.terminal.contract.kernel.KernelCallbacks
import com.acquirer.terminal.contract.kernel.KernelOutcome
import com.acquirer.terminal.contract.kernel.KernelStart
import com.acquirer.terminal.contract.kernel.KernelStartRequest

import com.acquirer.terminal.contract.Outcome

/** Fonte de dados do kernel EMV do fabricante. Simulação: [FakeKernel]. */
interface KernelDatasource {
    suspend fun loadTables(aids: List<KernelAid>, capks: List<KernelCapk>): Outcome<Unit>
    suspend fun start(request: KernelStartRequest, callbacks: KernelCallbacks): KernelStart
    suspend fun complete(result: HostEmvResult): KernelOutcome
}
