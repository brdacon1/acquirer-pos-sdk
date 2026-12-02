package com.acquirer.pos.modules.payment.terminal.domain.entity

import com.acquirer.terminal.contract.PaymentType

data class MerchantInfo(val name: String, val taxId: String, val mcc: String)

/**
 * Limites de venda. [contactlessMaxAmount] habilita aproximação até esse valor (centavos).
 * Nulo: aproximação desligada no terminal. Acima do limite, só contato.
 */
data class Limits(val maxAmount: Long, val maxInstallments: Int, val contactlessMaxAmount: Long? = null)

data class Timeouts(val cardMillis: Long, val pinMillis: Long, val hostMillis: Long)

/**
 * Configuração remota do terminal (doc §4.2). Vem assinada e é guardada como recebida.
 * Logs e feature flags extras ficam para a fase de observabilidade.
 */
data class TerminalConfig(
    val version: Int,
    val merchant: MerchantInfo,
    val enabledTypes: Set<PaymentType>,
    val limits: Limits,
    val timeouts: Timeouts,
    /** Política: ir online em toda venda (liga o bit "Merchant forced transaction online"). */
    val forceOnline: Boolean,
    /** Aprovação offline pelo chip. Desligada: TAC/IAC Default recusam em caso de falha online. */
    val offlineApprovalAllowed: Boolean,
    /** Reversões pendentes além desse tempo bloqueiam novas vendas (PendingSync, doc §6.4). */
    val pendingReversalMaxAgeMillis: Long,
    /** Abaixo dessa versão, o terminal fica BLOCKED até atualizar (doc §12.1). */
    val minSdkVersion: String,
    val terminalCountryCode: String,
    val emvApplicationVersion: Int,
)
