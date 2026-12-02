
package com.acquirer.terminal.device.domain.repository

import com.acquirer.terminal.contract.device.IntegrityVerdict
import com.acquirer.terminal.contract.DeviceInfo
import com.acquirer.terminal.contract.EntryMode
import com.acquirer.terminal.contract.Outcome

/** Leitor de cartão e estado físico do terminal, visto pelo domínio. Toda chamada devolve [Outcome]. */
interface DeviceRepository {
    /** Espera um cartão em um dos modos permitidos. Retorna o modo usado. */
    suspend fun waitCard(modes: Set<EntryMode>, timeoutMillis: Long): Outcome<EntryMode>
    /** Espera o cartão sair do leitor. Cartão já removido também é sucesso. */
    suspend fun waitRemoval(): Outcome<Unit>
    /** Senha no PIN pad; null se o cliente cancelou. Os dígitos não saem do terminal. */
    suspend fun readPin(attemptsLeft: Int?): Outcome<String?>
    /** Interrompe [waitCard] em andamento. */
    fun cancelWait()
    fun info(): Outcome<DeviceInfo>
    suspend fun checkIntegrity(): Outcome<IntegrityVerdict>
}
