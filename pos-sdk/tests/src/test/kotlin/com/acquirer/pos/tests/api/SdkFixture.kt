package com.acquirer.pos.tests.api

import com.acquirer.pos.sdk.*
import com.acquirer.pos.mockdata.*

import com.acquirer.pos.tests.testing.*

import com.acquirer.pos.mockdata.SimulatedTerminal
import com.acquirer.pos.sdk.AcquirerPos
import com.acquirer.pos.sdk.PaymentRequest
import com.acquirer.pos.sdk.PaymentResult
import com.acquirer.pos.sdk.PaymentSession

import com.acquirer.pos.modules.payment.terminal.domain.entity.TerminalConfig
import com.acquirer.pos.modules.payment.terminal.domain.entity.CapkConfig
import com.acquirer.pos.modules.payment.terminal.domain.entity.EmvTables
import com.acquirer.pos.mockdata.FakeData
import kotlinx.coroutines.withTimeout
import java.time.LocalDate

/** Terminal de teste: o mesmo terminal simulado de `terminal-simulator`. */
internal typealias SdkFixture = SimulatedTerminal

internal const val TEST_AID = FakeData.AID
internal const val TEST_SECONDARY_AID = FakeData.SECONDARY_AID

internal fun testConfig(
    minSdkVersion: String = "0.1.0",
    pendingReversalMaxAgeMillis: Long = 3_600_000,
    hostMillis: Long = 500,
    version: Int = 17,
): TerminalConfig = FakeData.terminalConfig(minSdkVersion, pendingReversalMaxAgeMillis, hostMillis, version)

internal fun testCapk(expiration: LocalDate = LocalDate.of(2030, 12, 31), checksumOk: Boolean = true): CapkConfig =
    FakeData.capk(expiration, checksumOk)

internal fun testTables(version: Int = 42, capks: List<CapkConfig> = listOf(FakeData.capk())): EmvTables =
    FakeData.tables(version, capks)

/** Pagamento com timeout de segurança para que um teste travado falhe em vez de pendurar. */
internal suspend fun AcquirerPos.pay(
    amount: Long = 5_000,
    type: PaymentType = PaymentType.CREDIT,
    installments: Int = 1,
    externalReference: String? = null,
): PaymentResult = withTimeout(10_000) {
    startPayment(PaymentRequest(amount, type, installments, externalReference)).await()
}

internal suspend fun PaymentSession.awaitResult(): PaymentResult = withTimeout(10_000) { await() }
