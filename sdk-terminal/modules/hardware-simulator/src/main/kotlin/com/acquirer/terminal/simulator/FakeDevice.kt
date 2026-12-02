package com.acquirer.terminal.simulator

import com.acquirer.terminal.contract.device.DeviceDatasource

import com.acquirer.terminal.contract.device.IntegrityVerdict

import com.acquirer.terminal.contract.DeviceCapability
import com.acquirer.terminal.contract.DeviceInfo
import com.acquirer.terminal.contract.EntryMode
import com.acquirer.terminal.contract.FailureReason
import com.acquirer.terminal.contract.Outcome
import kotlinx.coroutines.CompletableDeferred
import java.util.ArrayDeque

/**
 * Leitor simulado.
 *
 * - Roteiro: cada `waitCard` consome um item ([script]); sem roteiro, lê cartão com chip.
 * - Modo de espera: [holdCards] deixa o `waitCard` aguardando até [insertCard] ou [cancelWait],
 *   como um leitor real. Permite testar cancelamento e concorrência sem depender de tempo.
 */
class FakeDevice(
    private var deviceInfo: DeviceInfo = DeviceInfo(
        serial = "FAKE-0001",
        model = "FakePOS",
        firmware = "1.0.0",
        kernelVersion = "fake-kernel-1.0",
        tamperFree = true,
        capabilities = setOf(DeviceCapability.CONTACT, DeviceCapability.MAGSTRIPE, DeviceCapability.PIN_PAD),
    ),
) : DeviceDatasource {
    /** Veredito de integridade simulado: troque para testar root ou depurador. */
    var integrityVerdict: IntegrityVerdict = IntegrityVerdict.Trusted

    private val lock = Any()
    private val roteiro = ArrayDeque<Outcome<EntryMode>>()
    private var holdCards = false
    private var waiting: CompletableDeferred<Outcome<EntryMode>>? = null
    private var pendingCancel = false
    private var presented: EntryMode? = null
    private var pendingPin: CompletableDeferred<String?>? = null
    private var presentedPin: String? = null
    private var removals = 0
    private var waits = 0

    fun script(vararg outcomes: Outcome<EntryMode>) = synchronized(lock) {
        outcomes.forEach { roteiro.addLast(it) }
    }

    fun holdNextCards(enabled: Boolean) = synchronized(lock) { holdCards = enabled }

    /**
     * Simula o cliente apresentando o cartão (aproximar ou inserir).
     * Se o SDK ainda não está esperando, o cartão fica apresentado e o próximo `waitCard` o recebe:
     * a tela pode mostrar o botão antes de o SDK começar a esperar, sem perder o toque.
     */
    fun insertCard(mode: EntryMode = EntryMode.CHIP) {
        val pending = synchronized(lock) {
            if (waiting == null) presented = mode
            waiting
        }
        pending?.complete(Outcome.Ok(mode))
    }

    fun replaceInfo(info: DeviceInfo) = synchronized(lock) { deviceInfo = info }

    /** Quantas vezes o cartão foi retirado (para asserções de teste). */
    val removalCount: Int get() = synchronized(lock) { removals }

    /** Quantas vezes o SDK pediu um cartão. */
    val waitCount: Int get() = synchronized(lock) { waits }

    override suspend fun waitCard(modes: Set<EntryMode>, timeoutMillis: Long): Outcome<EntryMode> {
        val deferred = CompletableDeferred<Outcome<EntryMode>>()
        val immediate: Outcome<EntryMode>? = synchronized(lock) {
            waits++
            if (pendingCancel) {
                pendingCancel = false
                return Outcome.Failed(FailureReason.Cancelled)
            }
            when {
                roteiro.isNotEmpty() -> roteiro.pollFirst()
                presented != null -> {
                    val mode = checkNotNull(presented)
                    presented = null
                    Outcome.Ok(mode)
                }
                holdCards -> {
                    waiting = deferred
                    null
                }
                else -> Outcome.Ok(EntryMode.CHIP)
            }
        }
        val result = immediate ?: try {
            deferred.await()
        } finally {
            synchronized(lock) { if (waiting === deferred) waiting = null }
        }
        if (result is Outcome.Ok && result.value !in modes) return Outcome.Failed(FailureReason.CardNotSupported)
        return result
    }

    override suspend fun waitRemoval() {
        synchronized(lock) { removals++ }
    }

    /**
     * PIN pad simulado. O cliente digita a senha (a tela de simulação chama [submitPin]).
     * Se o SDK ainda não está pedindo, a senha fica guardada até o próximo [readPin], como o cartão.
     */
    fun submitPin(digits: String) {
        val pending = synchronized(lock) {
            if (pendingPin == null) presentedPin = digits
            pendingPin
        }
        pending?.complete(digits)
    }

    override suspend fun readPin(attemptsLeft: Int?): Outcome<String?> {
        val deferred = CompletableDeferred<String?>()
        val immediate: String? = synchronized(lock) {
            val buffered = presentedPin
            if (buffered != null) {
                presentedPin = null
            } else {
                pendingPin = deferred
            }
            buffered
        }
        if (immediate != null) return Outcome.Ok(immediate)
        return try {
            Outcome.Ok(deferred.await())
        } finally {
            synchronized(lock) { if (pendingPin === deferred) pendingPin = null }
        }
    }

    override fun cancelWait() {
        val (pending, pin) = synchronized(lock) {
            if (waiting == null) pendingCancel = true
            waiting to pendingPin
        }
        pending?.complete(Outcome.Failed(FailureReason.Cancelled))
        pin?.complete(null)
    }

    override suspend fun integrity(): IntegrityVerdict = integrityVerdict

    override fun info(): DeviceInfo = synchronized(lock) { deviceInfo }
}
