package com.acquirer.pos.tests.modules.terminal

import com.acquirer.pos.modules.payment.terminal.data.datasource.InMemoryTerminalDatasource

import com.acquirer.pos.tests.testing.FixedClock

import com.acquirer.pos.tests.testing.*

import com.acquirer.terminal.contract.system.SystemDatasource

import com.acquirer.terminal.contract.emv.Hex
import com.acquirer.pos.modules.payment.terminal.data.model.EmvTablesCodec
import com.acquirer.pos.modules.payment.terminal.data.model.TerminalConfigCodec
import com.acquirer.pos.modules.payment.terminal.data.repository.TerminalRepositoryImpl
import com.acquirer.pos.modules.payment.terminal.domain.entity.CapkConfig
import com.acquirer.pos.modules.payment.terminal.domain.entity.EmvTables
import com.acquirer.pos.modules.payment.terminal.domain.entity.Limits
import com.acquirer.pos.modules.payment.terminal.domain.entity.MerchantInfo
import com.acquirer.pos.modules.payment.terminal.domain.entity.TerminalConfig
import com.acquirer.pos.modules.payment.terminal.domain.entity.Timeouts
import com.acquirer.pos.modules.payment.terminal.domain.usecase.CapkPolicy
import com.acquirer.terminal.contract.PaymentType
import com.acquirer.pos.modules.acquirer.domain.entity.SignedPayload
import java.security.MessageDigest
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * SSoT do terminal (ARCHITECTURE §4): um único caminho de escrita e valores derivados que não são
 * guardados. Os testes usam um storage em memória para provar o que foi persistido.
 */
class TerminalRepositorySsotTest {

    private val today = LocalDate.of(2026, 12, 1)
    private val clock = FixedClock(java.time.LocalDate.of(2026, 12, 1).atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli())

    private val config = TerminalConfig(
        version = 17,
        merchant = MerchantInfo("Loja Teste", "12345678000199", "5411"),
        enabledTypes = setOf(PaymentType.CREDIT),
        limits = Limits(maxAmount = 1_000_000, maxInstallments = 12),
        timeouts = Timeouts(cardMillis = 30_000, pinMillis = 30_000, hostMillis = 30_000),
        forceOnline = true,
        offlineApprovalAllowed = false,
        pendingReversalMaxAgeMillis = 3_600_000,
        minSdkVersion = "0.1.0",
        terminalCountryCode = "076",
        emvApplicationVersion = 1,
    )

    @Test
    fun `config written through the repository is the one restored after a restart`() = runBlocking {
        val storage = InMemoryTerminalDatasource()
        TerminalRepositoryImpl(storage, clock).commitConfig(SignedPayload(TerminalConfigCodec.encode(config), ByteArray(0)))

        // Reinício: outra instância, mesma fonte. Um único caminho de escrita manteve os dois alinhados.
        val restarted = TerminalRepositoryImpl(storage, clock)
        restarted.restore()
        assertEquals(config, restarted.current.config)
    }

    @Test
    fun `usable CAPKs are derived from the stored tables and the date, and the stored data is not rewritten`() = runBlocking {
        val storage = InMemoryTerminalDatasource()
        val repository = TerminalRepositoryImpl(storage, clock)
        val tables = EmvTables(version = 42, aids = emptyList(), capks = listOf(capk(LocalDate.of(2026, 12, 2))))
        repository.commitTables(SignedPayload(EmvTablesCodec.encode(tables), ByteArray(0)))
        repository.restore()

        val dayOne = CapkPolicy.usable(repository.current.tables, LocalDate.of(2026, 12, 1))
        assertEquals(1, dayOne.tables!!.capks.size)
        assertTrue("CAPK_EXPIRING" in dayOne.warnings)

        // Mesmos dados guardados, outra data: a CAPK sai de uso sem nenhum sync.
        val dayThree = CapkPolicy.usable(repository.current.tables, LocalDate.of(2026, 12, 3))
        assertEquals(0, dayThree.tables!!.capks.size)
        assertTrue("CAPK_EXPIRED" in dayThree.warnings)

        // A derivação não reescreve a fonte: a tabela guardada continua com a CAPK.
        assertEquals(1, EmvTablesCodec.decode(storage.currentTables()!!.body).capks.size)
    }

    private fun capk(expiration: LocalDate): CapkConfig {
        val rid = Hex.decode("A000000004")
        val modulus = ByteArray(128) { (it + 3).toByte() }
        val exponent = Hex.decode("03")
        val digest = MessageDigest.getInstance("SHA-1")
        digest.update(rid)
        digest.update(0xEF.toByte())
        digest.update(modulus)
        digest.update(exponent)
        return CapkConfig(rid, 0xEF, modulus, exponent, expiration, digest.digest())
    }
}
