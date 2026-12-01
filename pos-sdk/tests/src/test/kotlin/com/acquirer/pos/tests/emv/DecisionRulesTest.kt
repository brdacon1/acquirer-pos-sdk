package com.acquirer.pos.tests.emv

import com.acquirer.pos.tests.testing.*

import com.acquirer.terminal.contract.emv.ActionCode
import com.acquirer.terminal.contract.emv.ActionCodeSet
import com.acquirer.terminal.contract.emv.CryptogramInfoData
import com.acquirer.terminal.contract.emv.CryptogramType
import com.acquirer.terminal.contract.emv.Decision
import com.acquirer.terminal.contract.emv.ProcessingRestrictions
import com.acquirer.terminal.contract.emv.RandomSelection
import com.acquirer.terminal.contract.emv.RestrictionInput
import com.acquirer.terminal.contract.emv.TerminalActionAnalysis
import com.acquirer.terminal.contract.emv.TerminalRiskManagement
import com.acquirer.terminal.contract.emv.TransactionKind
import com.acquirer.terminal.contract.emv.Tvr
import com.acquirer.terminal.contract.emv.TvrBit
import com.acquirer.terminal.contract.emv.VelocityResult

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** §10.7 (Terminal Action Analysis), Annex C9.3 (CID) e §10.4 (restrições de processamento). */
class DecisionRulesTest {

    private val issuerDefault = ActionCodeSet.issuerDefaults()
    private val terminalOnlineAll = ActionCodeSet(ActionCode.none(), ActionCode.all(), ActionCode.all())

    @Test
    fun `any TVR bit sends an online-capable terminal online with default codes`() {
        for (bit in TvrBit.entries) {
            val tvr = Tvr().also { it.set(bit) }
            assertEquals(Decision.ARQC, TerminalActionAnalysis.firstDecision(tvr, issuerDefault, terminalOnlineAll, canGoOnline = true), bit.name)
        }
    }

    @Test
    fun `empty TVR with default codes asks for TC`() {
        assertEquals(Decision.TC, TerminalActionAnalysis.firstDecision(Tvr(), issuerDefault, terminalOnlineAll, canGoOnline = true))
    }

    @Test
    fun `denial code wins over online code`() {
        val tvr = Tvr().also { it.set(TvrBit.SDA_FAILED) }
        val issuer = ActionCodeSet(
            denial = ActionCode.of(Tvr().also { it.set(TvrBit.SDA_FAILED) }.toBytes()),
            online = ActionCode.all(),
            default = ActionCode.all(),
        )
        assertEquals(Decision.AAC, TerminalActionAnalysis.firstDecision(tvr, issuer, terminalOnlineAll, canGoOnline = true))
    }

    @Test
    fun `online code missing from both sides means TC even with TVR bits`() {
        val tvr = Tvr().also { it.set(TvrBit.NEW_CARD) }
        val issuer = ActionCodeSet(ActionCode.none(), ActionCode.none(), ActionCode.none())
        val terminal = ActionCodeSet.terminalDefaults()
        assertEquals(Decision.TC, TerminalActionAnalysis.firstDecision(tvr, issuer, terminal, canGoOnline = true))
    }

    @Test
    fun `offline only terminal uses default codes`() {
        val tvr = Tvr().also { it.set(TvrBit.CDA_FAILED) }
        val issuer = ActionCodeSet(ActionCode.none(), ActionCode.none(), ActionCode.all())
        assertEquals(Decision.AAC, TerminalActionAnalysis.firstDecision(tvr, issuer, ActionCodeSet.terminalDefaults(), canGoOnline = false))
        assertEquals(Decision.TC, TerminalActionAnalysis.firstDecision(Tvr(), issuer, ActionCodeSet.terminalDefaults(), canGoOnline = false))
    }

    @Test
    fun `default decision applies when online is impossible`() {
        val tvr = Tvr().also { it.set(TvrBit.DDA_FAILED) }
        val protection = TerminalActionAnalysis.recommendedTerminalProtection()
        assertEquals(Decision.AAC, TerminalActionAnalysis.defaultDecision(tvr, ActionCodeSet.issuerDefaults(), protection))
        assertEquals(Decision.TC, TerminalActionAnalysis.defaultDecision(Tvr(), ActionCodeSet.issuerDefaults(), protection))
    }

    @Test
    fun `terminal protection stops a card whose issuer codes are all zero`() {
        // Nota 18 do §10.7: cartão com IAC zerado não pode aprovar tudo offline.
        val fraudulentCard = ActionCodeSet(ActionCode.none(), ActionCode.none(), ActionCode.none())
        val tvr = Tvr().also { it.set(TvrBit.SDA_FAILED) }
        val protection = TerminalActionAnalysis.recommendedTerminalProtection()

        assertEquals(Decision.ARQC, TerminalActionAnalysis.firstDecision(tvr, fraudulentCard, protection, canGoOnline = true))
        assertEquals(Decision.AAC, TerminalActionAnalysis.defaultDecision(tvr, fraudulentCard, protection))
    }

    @Test
    fun `CID decodes type, advice and reason`() {
        assertEquals(CryptogramType.ARQC, CryptogramInfoData.parse(0x80).type)
        assertEquals(CryptogramType.TC, CryptogramInfoData.parse(0x40).type)
        assertEquals(CryptogramType.AAC, CryptogramInfoData.parse(0x00).type)
        assertEquals(CryptogramType.RFU, CryptogramInfoData.parse(0xC0).type)

        val info = CryptogramInfoData.parse(0x8B) // ARQC, advice (b4), motivo 3
        assertTrue(info.adviceRequired)
        assertEquals(3, info.reasonCode)
        assertFalse(CryptogramInfoData.parse(0x80).adviceRequired)
    }

    @Test
    fun `CID encode is the inverse of parse`() {
        val cid = CryptogramInfoData.encode(CryptogramType.TC, adviceRequired = true, reasonCode = 2)
        assertEquals(0x4A, cid)
        assertEquals(CryptogramType.TC, CryptogramInfoData.parse(cid).type)
        assertFailsWith<IllegalArgumentException> { CryptogramInfoData.encode(CryptogramType.RFU) }
    }

    @Test
    fun `floor limit compares amount plus recent log`() {
        assertTrue(TerminalRiskManagement.exceedsFloorLimit(100, 100))
        assertFalse(TerminalRiskManagement.exceedsFloorLimit(99, 100))
        assertTrue(TerminalRiskManagement.exceedsFloorLimit(60, 100, cumulativeLogAmount = 40))
        // Floor zero (política do Brasil): toda venda vai online.
        assertTrue(TerminalRiskManagement.exceedsFloorLimit(1, 0))
    }

    @Test
    fun `random selection below threshold uses the target percentage`() {
        val params = RandomSelection(targetPercent = 50, thresholdValue = 0, maxTargetPercent = 90, floorLimit = 1000)
        assertTrue(TerminalRiskManagement.isRandomlySelected(10, params, randomPercent = 50))
        assertFalse(TerminalRiskManagement.isRandomlySelected(10, params, randomPercent = 51))
        // Acima do floor, o floor já manda para online: seleção aleatória nem é avaliada.
        assertFalse(TerminalRiskManagement.isRandomlySelected(1000, params, randomPercent = 1))
    }

    @Test
    fun `biased random selection interpolates toward the maximum target`() {
        // Fator (550-100)/(1000-100) = 0,5 -> alvo = (90-10)*0,5 + 10 = 50
        val params = RandomSelection(targetPercent = 10, thresholdValue = 100, maxTargetPercent = 90, floorLimit = 1000)
        assertTrue(TerminalRiskManagement.isRandomlySelected(550, params, randomPercent = 50))
        assertFalse(TerminalRiskManagement.isRandomlySelected(550, params, randomPercent = 51))
    }

    @Test
    fun `velocity checking follows section 10 6 3`() {
        val exact = TerminalRiskManagement.checkVelocity(atc = 3, lastOnlineAtc = 0, lowerLimit = 3, upperLimit = 5)
        assertEquals(VelocityResult(lowerExceeded = false, upperExceeded = false, newCard = true), exact)

        val overLower = TerminalRiskManagement.checkVelocity(atc = 6, lastOnlineAtc = 0, lowerLimit = 3, upperLimit = 5)
        assertEquals(VelocityResult(lowerExceeded = true, upperExceeded = true, newCard = true), overLower)

        val betweenLimits = TerminalRiskManagement.checkVelocity(atc = 105, lastOnlineAtc = 100, lowerLimit = 3, upperLimit = 10)
        assertEquals(VelocityResult(lowerExceeded = true, upperExceeded = false, newCard = false), betweenLimits)

        val missingAtc = TerminalRiskManagement.checkVelocity(atc = null, lastOnlineAtc = 5, lowerLimit = 3, upperLimit = 5)
        assertEquals(VelocityResult(lowerExceeded = true, upperExceeded = true, newCard = false), missingAtc)

        val replay = TerminalRiskManagement.checkVelocity(atc = 5, lastOnlineAtc = 9, lowerLimit = 3, upperLimit = 5)
        assertTrue(replay.lowerExceeded && replay.upperExceeded)
    }

    @Test
    fun `random selection rejects a random number outside 1 to 99`() {
        val params = RandomSelection(targetPercent = 10, thresholdValue = 0, maxTargetPercent = 10, floorLimit = 100)
        assertFailsWith<IllegalArgumentException> { TerminalRiskManagement.isRandomlySelected(1, params, 0) }
    }

    @Test
    fun `processing restrictions set bits for version, dates and usage`() {
        val today = LocalDate.of(2026, 12, 1)
        fun input(
            iccVersion: Int? = 1,
            usage: ByteArray? = null,
            issuer: String? = "076",
            isAtm: Boolean = false,
            kind: TransactionKind = TransactionKind.PURCHASE,
            cashback: Boolean = false,
            effective: LocalDate? = null,
            expiration: LocalDate? = null,
        ) = RestrictionInput(
            iccApplicationVersion = iccVersion,
            terminalApplicationVersion = 1,
            applicationUsageControl = usage,
            issuerCountryCode = issuer,
            terminalCountryCode = "076",
            isAtm = isAtm,
            kind = kind,
            hasCashback = cashback,
            today = today,
            effectiveDate = effective,
            expirationDate = expiration,
        )

        fun evaluate(i: RestrictionInput) = Tvr().also { ProcessingRestrictions.apply(i, it) }.activeBits()

        assertEquals(listOf(TvrBit.ICC_TERMINAL_VERSION_DIFFERENT), evaluate(input(iccVersion = 2)))
        assertEquals(listOf(TvrBit.EXPIRED_APPLICATION), evaluate(input(expiration = LocalDate.of(2026, 11, 30))))
        assertEquals(listOf(TvrBit.APPLICATION_NOT_EFFECTIVE), evaluate(input(effective = LocalDate.of(2027, 1, 1))))

        // Usage control: domestic goods (0x20) + terminais que não são ATM (0x01)
        val domesticGoods = byteArrayOf(0x21, 0x00)
        assertTrue(evaluate(input(usage = domesticGoods)).isEmpty())
        // Só para ATMs: em um POS comum, o serviço não é permitido
        assertEquals(listOf(TvrBit.SERVICE_NOT_ALLOWED), evaluate(input(usage = byteArrayOf(0x02, 0x00))))
        // Compra internacional sem bit internacional
        assertEquals(listOf(TvrBit.SERVICE_NOT_ALLOWED), evaluate(input(usage = domesticGoods, issuer = "840")))
        // Cashback doméstico exige o bit de byte 2
        assertEquals(listOf(TvrBit.SERVICE_NOT_ALLOWED), evaluate(input(usage = domesticGoods, cashback = true)))
        assertTrue(evaluate(input(usage = byteArrayOf(0x21, 0x80.toByte()), cashback = true)).isEmpty())
    }

    @Test
    fun `usage control with wrong size is reported as missing data`() {
        val tvr = Tvr()
        ProcessingRestrictions.apply(
            RestrictionInput(1, 1, byteArrayOf(0x01), "076", "076", false, TransactionKind.PURCHASE, false, LocalDate.of(2026, 1, 1), null, null),
            tvr,
        )
        assertTrue(tvr.isSet(TvrBit.ICC_DATA_MISSING))
    }
}
