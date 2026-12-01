package com.acquirer.pos.implementation

import com.acquirer.terminal.contract.kernel.CardApplication as CoreCardApplication

import com.acquirer.pos.modules.payment.domain.entity.PaymentHooks
import com.acquirer.pos.sdk.AppSelectionAnswer
import com.acquirer.pos.sdk.PaymentEvent
import com.acquirer.pos.sdk.PaymentResult
import com.acquirer.pos.sdk.PaymentSession
import com.acquirer.terminal.contract.kernel.CardApplication
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

internal class PaymentSessionImpl(
    scope: CoroutineScope,
    private val cancelWait: () -> Unit,
    body: suspend (PaymentHooks) -> PaymentResult,
) : PaymentSession {

    private val channel = Channel<PaymentEvent>(Channel.UNLIMITED)
    private val cancelRequested = AtomicBoolean(false)
    private val pendingSelection = AtomicReference<CompletableDeferred<Int?>?>(null)

    private val hooks = PaymentHooks(
        emit = { event -> channel.trySend(event.toPublic()) },
        chooseApplication = { options -> chooseApplication(options) },
        isCancelRequested = { cancelRequested.get() },
    )

    private val outcome: Deferred<PaymentResult> = scope.async { body(hooks) }

    override val events: Flow<PaymentEvent> = channel.receiveAsFlow()

    init {
        outcome.invokeOnCompletion { channel.close() }
    }

    override suspend fun await(): PaymentResult = outcome.await()

    override fun answer(selection: AppSelectionAnswer) {
        pendingSelection.get()?.complete(selection.index)
    }

    override fun cancel() {
        cancelRequested.set(true)
        pendingSelection.get()?.complete(null)
        cancelWait()
    }

    private suspend fun chooseApplication(options: List<CoreCardApplication>): Int? {
        val answer = CompletableDeferred<Int?>()
        pendingSelection.set(answer)
        try {
            // Registrado antes de checar o cancelamento: um cancel concorrente nunca fica sem destinatário.
            if (cancelRequested.get()) answer.complete(null)
            channel.trySend(PaymentEvent.SelectApplication(options.map { it.toPublic() }))
            return answer.await()
        } finally {
            pendingSelection.set(null)
        }
    }
}
