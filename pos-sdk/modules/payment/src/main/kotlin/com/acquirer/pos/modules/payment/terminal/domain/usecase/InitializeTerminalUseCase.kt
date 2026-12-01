package com.acquirer.pos.modules.payment.terminal.domain.usecase

import com.acquirer.terminal.contract.Outcome

import com.acquirer.pos.modules.payment.terminal.data.model.loadEmvTables

import com.acquirer.terminal.contract.device.IntegrityVerdict
import com.acquirer.terminal.device.domain.repository.DeviceRepository
import com.acquirer.terminal.system.domain.entity.CoreServices

import com.acquirer.terminal.contract.Failure
import com.acquirer.terminal.device.domain.repository.CardRepository
import com.acquirer.pos.modules.payment.terminal.domain.entity.CoreState
import com.acquirer.pos.modules.payment.terminal.domain.entity.InitResult
import com.acquirer.pos.modules.payment.terminal.domain.repository.TerminalRemoteRepository
import com.acquirer.pos.modules.payment.terminal.domain.repository.TerminalRepository
import com.acquirer.pos.modules.payment.transaction.domain.usecase.RecoverTransactionsUseCase
import com.acquirer.terminal.contract.DeviceCapability
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Inicialização do terminal (doc §4): integridade → dispositivo → recovery → configuração →
 * tabelas → kernel → READY. Idempotente: chamadas concorrentes esperam a primeira.
 */
class InitializeTerminalUseCase(
    private val services: CoreServices,
    private val device: DeviceRepository,
    private val terminal: TerminalRepository,
    private val remote: TerminalRemoteRepository,
    private val cards: CardRepository,
    private val recovery: RecoverTransactionsUseCase,
) {
    private val initLock = Mutex()

    suspend operator fun invoke(): InitResult = initLock.withLock {
        val cached = terminal.current.initResult
        if (cached != null && cached !is InitResult.Failed) return cached
        terminal.setStatus(CoreState.INITIALIZING)
        run().also { terminal.recordInit(it) }
    }

    private suspend fun run(): InitResult {
        when (val verdict = device.checkIntegrity()) {
            is Outcome.Failed -> return block("INTEGRITY_CHECK_FAILED")
            is Outcome.Ok -> when (val v = verdict.value) {
                is IntegrityVerdict.Compromised -> return block(v.reason)
                IntegrityVerdict.Trusted -> Unit
            }
        }
        val info = when (val r = device.info()) {
            is Outcome.Ok -> r.value
            is Outcome.Failed -> return block("DEVICE_INFO_UNAVAILABLE")
        }
        if (!info.tamperFree) return block("TAMPER_DETECTED")
        if (DeviceCapability.CONTACT !in info.capabilities) {
            terminal.setStatus(CoreState.NOT_INITIALIZED)
            return InitResult.Failed(Failure.CardNotSupported)
        }

        val report = recovery.run()
        services.logger.event(
            "recovery_done",
            "count" to report.failedNotSent,
            "reason" to "reversals=${report.reversalsScheduled},confirmations=${report.confirmationsScheduled}",
        )

        // Começa pelo último estado válido guardado (funciona offline), depois busca o novo.
        terminal.restore()
        val configFetch = remote.fetchConfig(info.serial)
        configFetch.payload?.let { terminal.commitConfig(it) }
        val config = terminal.current.config ?: run {
            terminal.setStatus(CoreState.NOT_INITIALIZED)
            return InitResult.Failed(Failure.NotInitialized)
        }
        if (!isVersionAtLeast(services.sdkVersion, config.minSdkVersion)) return block("SDK_VERSION_BLOCKED")

        val tablesFetch = remote.fetchTables(info.serial, terminal.current.tables?.version ?: 0)
        tablesFetch.payload?.let { terminal.commitTables(it) }
        val usable = CapkPolicy.usable(terminal.current.tables, services.clock.today())
        val kernelWarnings = cards.loadEmvTables(usable.tables, config.terminalCountryCode)

        terminal.markSynced()
        terminal.setStatus(CoreState.READY)
        return InitResult.Ready(configFetch.warnings + tablesFetch.warnings + usable.warnings + kernelWarnings)
    }

    private fun block(reason: String): InitResult {
        terminal.setStatus(CoreState.BLOCKED, blockedReason = reason)
        return InitResult.Blocked(reason)
    }
}
