package com.acquirer.pos.mockdata

import com.acquirer.pos.modules.payment.terminal.domain.entity.Limits
import com.acquirer.pos.modules.payment.terminal.domain.entity.MerchantInfo
import com.acquirer.pos.modules.payment.terminal.domain.entity.TerminalConfig
import com.acquirer.pos.modules.payment.terminal.domain.entity.Timeouts
import com.acquirer.terminal.contract.emv.ActionCode
import com.acquirer.pos.modules.payment.terminal.domain.entity.AidConfig
import com.acquirer.pos.modules.payment.terminal.domain.entity.CapkConfig
import com.acquirer.pos.modules.payment.terminal.domain.entity.EmvTables
import com.acquirer.terminal.contract.emv.Hex
import com.acquirer.terminal.contract.PaymentType
import java.security.MessageDigest
import java.time.LocalDate

/** Dados de exemplo: configuração, tabelas EMV e CAPK com checksum válido. */
object FakeData {
    const val AID = "A0000000041010"
    const val SECONDARY_AID = "A0000000043060"

    fun terminalConfig(
        minSdkVersion: String = "0.1.0",
        pendingReversalMaxAgeMillis: Long = 3_600_000,
        hostMillis: Long = 500,
        version: Int = 17,
        contactlessMaxAmount: Long? = null,
    ) = TerminalConfig(
        version = version,
        merchant = MerchantInfo("Loja Teste", "12345678000199", "5411"),
        enabledTypes = setOf(PaymentType.CREDIT, PaymentType.DEBIT, PaymentType.VOUCHER),
        limits = Limits(maxAmount = 10_000_000, maxInstallments = 12, contactlessMaxAmount = contactlessMaxAmount),
        timeouts = Timeouts(cardMillis = 2_000, pinMillis = 2_000, hostMillis = hostMillis),
        forceOnline = true,
        offlineApprovalAllowed = false,
        pendingReversalMaxAgeMillis = pendingReversalMaxAgeMillis,
        minSdkVersion = minSdkVersion,
        terminalCountryCode = "076",
        emvApplicationVersion = 1,
    )

    /** CAPK de teste. Com [checksumOk] falso, o checksum fica zerado (tabela inválida). */
    fun capk(expiration: LocalDate = LocalDate.of(2030, 12, 31), checksumOk: Boolean = true): CapkConfig {
        val rid = Hex.decode("A000000004")
        val modulus = ByteArray(128) { (it + 3).toByte() }
        val exponent = Hex.decode("03")
        val digest = MessageDigest.getInstance("SHA-1")
        digest.update(rid)
        digest.update(0xEF.toByte())
        digest.update(modulus)
        digest.update(exponent)
        return CapkConfig(
            rid = rid,
            index = 0xEF,
            modulus = modulus,
            exponent = exponent,
            expiration = expiration,
            checksum = if (checksumOk) digest.digest() else ByteArray(20),
        )
    }

    fun tables(version: Int = 42, capks: List<CapkConfig> = listOf(capk())): EmvTables = EmvTables(
        version = version,
        aids = listOf(
            AidConfig(
                aid = Hex.decode(AID),
                brand = "MASTERCARD",
                floorLimit = 0,
                tacDenial = ByteArray(5),
                tacOnline = ActionCode.all().mask.toBytes(),
                tacDefault = ActionCode.all().mask.toBytes(),
            ),
            AidConfig(
                aid = Hex.decode(SECONDARY_AID),
                brand = "VISA",
                floorLimit = 0,
                tacDenial = ByteArray(5),
                tacOnline = ActionCode.all().mask.toBytes(),
                tacDefault = ActionCode.all().mask.toBytes(),
            ),
        ),
        capks = capks,
    )
}
