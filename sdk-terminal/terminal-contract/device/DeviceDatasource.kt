package com.acquirer.terminal.contract.device

import com.acquirer.terminal.contract.device.IntegrityVerdict

import com.acquirer.terminal.contract.DeviceInfo
import com.acquirer.terminal.contract.EntryMode
import com.acquirer.terminal.contract.Outcome

/**
 * Fonte de dados do leitor. Produção: SDK do fabricante (Sunmi, Ingenico). Simulação: [FakeDevice].
 */
interface DeviceDatasource {
    suspend fun waitCard(modes: Set<EntryMode>, timeoutMillis: Long): Outcome<EntryMode>
    suspend fun waitRemoval()

    /**
     * Lê a senha no PIN pad do terminal. Devolve os dígitos, ou null se o cliente cancelou.
     * A senha nunca passa pelo app: é lida pelo PIN pad e entregue só ao kernel.
     */
    suspend fun readPin(attemptsLeft: Int?): Outcome<String?>
    fun cancelWait()
    fun info(): DeviceInfo
    suspend fun integrity(): IntegrityVerdict
}
