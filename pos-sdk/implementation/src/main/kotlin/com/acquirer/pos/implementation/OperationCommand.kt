package com.acquirer.pos.implementation

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex

/**
 * Command da fachada (equivalente ao `Command` do app Flutter): executa uma ação assíncrona com
 * exclusão mútua e expõe `running`. Uma operação por vez; a segunda recebe o `onBusy` (doc §3.5).
 * `running` é o único dado de "ocupado": o estado BUSY é derivado dele, nunca armazenado.
 */
internal class OperationCommand {
    private val mutex = Mutex()
    private val runningState = MutableStateFlow(false)

    val running: StateFlow<Boolean> = runningState.asStateFlow()

    suspend fun <T> run(onBusy: () -> T, action: suspend () -> T): T {
        if (!mutex.tryLock()) return onBusy()
        runningState.value = true
        try {
            return action()
        } finally {
            runningState.value = false
            mutex.unlock()
        }
    }
}
