package com.acquirer.pos.modules.payment.domain.usecase

import com.acquirer.pos.modules.payment.domain.entity.Business
import com.acquirer.terminal.contract.Failure
import com.acquirer.pos.modules.payment.domain.entity.SaleRequest
import com.acquirer.pos.modules.payment.terminal.domain.entity.TerminalConfig
import com.acquirer.terminal.contract.PaymentType

/**
 * Validação na fachada: falha rápida, sem tocar em hardware (doc §3.3).
 * Devolve o primeiro problema encontrado, ou null se o pedido é válido.
 */
object RequestValidation {

    fun validate(request: SaleRequest, config: TerminalConfig): Failure? {
        if (request.amount <= 0) return Failure.InvalidRequest("amount")
        if (request.amount > config.limits.maxAmount) return Failure.InvalidRequest("amount")
        if (request.type !in config.enabledTypes) return Failure.InvalidRequest("type")
        if (request.installments < 1) return Failure.InvalidRequest("installments")
        when (request.type) {
            PaymentType.CREDIT -> if (request.installments > config.limits.maxInstallments) {
                return Failure.InvalidRequest("installments")
            }
            PaymentType.DEBIT, PaymentType.VOUCHER -> if (request.installments != 1) {
                return Failure.InvalidRequest("installments")
            }
        }
        val reference = request.externalReference
        if (reference != null && (reference.isBlank() || reference.length > Business.MAX_EXTERNAL_REFERENCE)) {
            return Failure.InvalidRequest("externalReference")
        }
        return null
    }
}
