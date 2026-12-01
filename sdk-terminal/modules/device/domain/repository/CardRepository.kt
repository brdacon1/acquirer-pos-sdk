
package com.acquirer.terminal.device.domain.repository

import com.acquirer.terminal.contract.kernel.HostEmvResult
import com.acquirer.terminal.contract.kernel.KernelAid
import com.acquirer.terminal.contract.kernel.KernelCallbacks
import com.acquirer.terminal.contract.kernel.KernelCapk
import com.acquirer.terminal.contract.kernel.KernelOutcome
import com.acquirer.terminal.contract.kernel.KernelStart
import com.acquirer.terminal.contract.kernel.KernelStartRequest
import com.acquirer.terminal.contract.EntryMode
import com.acquirer.terminal.contract.Outcome

/** Leitor de cartão somado ao kernel EMV. É a única porta de acesso ao chip para os usecases. */
interface CardRepository {
    suspend fun waitCard(modes: Set<EntryMode>, timeoutMillis: Long): Outcome<EntryMode>
    suspend fun waitRemoval(): Outcome<Unit>
    fun cancelWait()
    /** Carrega AIDs e CAPKs no kernel. Devolve avisos (vazio se ok). */
    suspend fun loadTables(aids: List<KernelAid>, capks: List<KernelCapk>): List<String>
    suspend fun start(request: KernelStartRequest, callbacks: KernelCallbacks): Outcome<KernelStart>
    suspend fun complete(result: HostEmvResult): Outcome<KernelOutcome>
}
