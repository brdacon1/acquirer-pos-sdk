package com.acquirer.terminal.simulator

import com.acquirer.terminal.contract.kernel.KernelDatasource

import com.acquirer.terminal.contract.emv.ActionCode
import com.acquirer.terminal.contract.emv.ActionCodeSet
import com.acquirer.terminal.contract.emv.Bcd
import com.acquirer.terminal.contract.emv.CryptogramInfoData
import com.acquirer.terminal.contract.emv.CryptogramType
import com.acquirer.terminal.contract.emv.Decision
import com.acquirer.terminal.contract.emv.Tags
import com.acquirer.terminal.contract.emv.TerminalActionAnalysis
import com.acquirer.terminal.contract.emv.TerminalRiskManagement
import com.acquirer.terminal.contract.emv.Tlv
import com.acquirer.terminal.contract.emv.TlvNode
import com.acquirer.terminal.contract.emv.Hex
import com.acquirer.terminal.contract.emv.Tvr
import com.acquirer.terminal.contract.emv.TvrBit
import com.acquirer.terminal.contract.EntryMode
import com.acquirer.terminal.contract.FailureReason
import com.acquirer.terminal.contract.Outcome
import com.acquirer.terminal.contract.kernel.CardApplication
import com.acquirer.terminal.contract.kernel.CardSnapshot
import com.acquirer.terminal.contract.kernel.HostEmvResult
import com.acquirer.terminal.contract.kernel.KernelAid
import com.acquirer.terminal.contract.kernel.KernelCallbacks
import com.acquirer.terminal.contract.kernel.KernelCapk
import com.acquirer.terminal.contract.kernel.KernelOutcome
import com.acquirer.terminal.contract.kernel.KernelStart
import com.acquirer.terminal.contract.kernel.KernelStartRequest

/** Comportamento do cartão simulado. Padrões: cartão válido que aprova após ARQC. */
data class ChipProfile(
    val aidHex: String = "A0000000041010",
    /** Segunda aplicação no cartão: quando existe, o kernel pede ao app que escolha (AID selection). */
    val secondaryAidHex: String? = null,
    val brand: String = "MASTERCARD",
    val maskedPan: String = "541333******0012",
    /** IAC do emissor, gravado no cartão. Padrão: Denial zero, Online e Default todos 1. */
    val issuerActionCodes: ActionCodeSet = ActionCodeSet(ActionCode.none(), ActionCode.all(), ActionCode.all()),
    /** Falhas simuladas de autenticação/vigência que viram bits da TVR. */
    val tvrEffects: List<TvrBit> = emptyList(),
    /** Cartão bloqueado: start() recusa. */
    val blocked: Boolean = false,
    /** Cartão recusa a transação no segundo GENERATE AC, mesmo após o host aprovar. */
    val refusesAfterHostApproval: Boolean = false,
    /** Cartão sai do leitor antes do segundo GENERATE AC: kernel devolve CardRemoved. */
    val removedBeforeFinalGenerateAc: Boolean = false,
    /**
     * Senha do cartão (online PIN) para vendas com chip. Null: o cartão não pede senha.
     * Só vale para [EntryMode.CHIP]: aproximação segue sem CVM, como num cartão real.
     */
    val pin: String? = null,
    /** Tentativas de senha antes de bloquear. */
    val pinAttempts: Int = 3,
)

/**
 * Kernel EMV simulado. Usa a TAA e o gerenciamento de risco do núcleo para decidir, então
 * o comportamento segue o §10.7 da spec. Não é certificado e não deve ser usado em produção.
 */
class FakeKernel(private val profile: ChipProfile = ChipProfile()) : KernelDatasource {

    private var aids: List<KernelAid> = emptyList()
    private var lastTvr: Tvr? = null
    private var lastIssuer: ActionCodeSet? = null
    private var lastTerminal: ActionCodeSet? = null

    override suspend fun loadTables(aids: List<KernelAid>, capks: List<KernelCapk>): Outcome<Unit> {
        this.aids = aids
        return Outcome.Ok(Unit)
    }

    override suspend fun start(request: KernelStartRequest, callbacks: KernelCallbacks): KernelStart {
        if (profile.blocked) return KernelStart.Finished(KernelOutcome.Failed(FailureReason.CardBlocked))
        // Com uma aplicação só, o kernel seleciona sem perguntar (como em qualquer chip real).
        val options = listOfNotNull(profile.aidHex, profile.secondaryAidHex)
            .mapIndexed { index, hex -> CardApplication(profile.brand, hex, priority = index + 1) }
        val chosenIndex = if (options.size == 1) {
            0
        } else {
            callbacks.selectApplication(options) ?: return KernelStart.Finished(KernelOutcome.Failed(FailureReason.Cancelled))
        }
        val chosenAid = options[chosenIndex].aid
        val aid = aids.firstOrNull { Hex.encode(it.aid) == chosenAid }
            ?: return KernelStart.Finished(KernelOutcome.Failed(FailureReason.CardNotSupported))

        // CVM antes da análise de ações, como no EMV. O resultado vai para o 9F34 (CVM Results).
        val pin = profile.pin
        val cvmResults = if (request.entryMode == EntryMode.CHIP && pin != null) {
            verifyPin(callbacks, pin, profile.pinAttempts)?.let { reason ->
                return KernelStart.Finished(KernelOutcome.Failed(reason))
            }
            CVM_PIN_ONLINE_SUCCESS
        } else {
            CVM_NONE
        }

        val tvr = Tvr()
        profile.tvrEffects.forEach { tvr.set(it) }
        if (request.forceOnline) tvr.set(TvrBit.MERCHANT_FORCED_ONLINE)
        if (TerminalRiskManagement.exceedsFloorLimit(request.amount, aid.floorLimit)) {
            tvr.set(TvrBit.TRANSACTION_EXCEEDS_FLOOR_LIMIT)
        }

        val issuer = profile.issuerActionCodes
        val terminal = ActionCodeSet(ActionCode.of(aid.tacDenial), ActionCode.of(aid.tacOnline), ActionCode.of(aid.tacDefault))
        lastTvr = tvr
        lastIssuer = issuer
        lastTerminal = terminal

        // Decisão da TAA: AAC recusa offline; TC/ARQC seguem para online (política do SDK).
        if (TerminalActionAnalysis.firstDecision(tvr, issuer, terminal, canGoOnline = true) == Decision.AAC) {
            return KernelStart.Finished(KernelOutcome.Declined(cryptogram(CryptogramType.AAC)))
        }

        return KernelStart.Online(
            CardSnapshot(
                maskedPan = profile.maskedPan,
                aid = Hex.decode(chosenAid),
                brand = profile.brand,
                entryMode = request.entryMode,
                emvData = emvData(request, tvr, cvmResults),
            ),
        )
    }

    override suspend fun complete(result: HostEmvResult): KernelOutcome {
        val tvr = lastTvr ?: return KernelOutcome.Failed(FailureReason.Vendor("NO_SESSION"))
        val issuer = lastIssuer ?: return KernelOutcome.Failed(FailureReason.Vendor("NO_SESSION"))
        val terminal = lastTerminal ?: return KernelOutcome.Failed(FailureReason.Vendor("NO_SESSION"))
        return when (result) {
            is HostEmvResult.Declined -> KernelOutcome.Declined(cryptogram(CryptogramType.AAC))
            HostEmvResult.UnableToGoOnline -> when (TerminalActionAnalysis.defaultDecision(tvr, issuer, terminal)) {
                Decision.TC -> KernelOutcome.Approved(cryptogram(CryptogramType.TC))
                else -> KernelOutcome.Declined(cryptogram(CryptogramType.AAC))
            }
            is HostEmvResult.Approved -> when {
                profile.removedBeforeFinalGenerateAc -> KernelOutcome.Failed(FailureReason.CardRemoved)
                profile.refusesAfterHostApproval -> KernelOutcome.Declined(cryptogram(CryptogramType.AAC))
                else -> KernelOutcome.Approved(cryptogram(CryptogramType.TC))
            }
        }
    }

    private fun cryptogram(type: CryptogramType): ByteArray {
        val cid = CryptogramInfoData.encode(type)
        return ByteArray(8) { i -> (cid + i).toByte() }
    }

    /** DE 55 com os campos mínimos do §3 do guia (ARQC, TVR, valor, moeda, etc.). */
    /**
     * Pede a senha até acertar, cancelar ou esgotar as tentativas. Devolve null se verificou,
     * ou a falha que encerra a venda. Cada tentativa errada reemite EnterPin com as tentativas restantes.
     */
    private suspend fun verifyPin(callbacks: KernelCallbacks, expected: String, attempts: Int): FailureReason? {
        var left = attempts
        while (true) {
            val typed = callbacks.requestPin(left) ?: return FailureReason.Cancelled
            if (typed == expected) return null
            left--
            if (left <= 0) return FailureReason.PinBlocked
        }
    }

    /** DE 55 com os campos mínimos do §3 do guia (ARQC, TVR, valor, moeda, etc.). */
    private fun emvData(request: KernelStartRequest, tvr: Tvr, cvmResults: ByteArray): ByteArray {
        val nodes = listOf(
            TlvNode.primitive(Tags.APPLICATION_CRYPTOGRAM, cryptogram(CryptogramType.ARQC)),
            TlvNode.primitive(Tags.CRYPTOGRAM_INFORMATION_DATA, byteArrayOf(CryptogramInfoData.encode(CryptogramType.ARQC).toByte())),
            TlvNode.primitive(Tags.ATC, byteArrayOf(0x00, 0x01)),
            TlvNode.primitive(Tags.UNPREDICTABLE_NUMBER, Hex.decode("12345678")),
            TlvNode.primitive(Tags.TVR, tvr.toBytes()),
            TlvNode.primitive(Tags.TRANSACTION_DATE, Hex.decode("261201")),
            TlvNode.primitive(Tags.TRANSACTION_TYPE, Hex.decode("00")),
            TlvNode.primitive(Tags.AMOUNT_AUTHORISED, Bcd.encode(request.amount, 6)),
            TlvNode.primitive(Tags.TRANSACTION_CURRENCY, Bcd.encode(986, 2)),
            TlvNode.primitive(Tags.AIP, Hex.decode("5800")),
            TlvNode.primitive(Tags.ISSUER_APPLICATION_DATA, Hex.decode("06010A03A0000000")),
            TlvNode.primitive(Tags.TERMINAL_COUNTRY_CODE, Bcd.encode(76, 2)),
            TlvNode.primitive(Tags.TERMINAL_CAPABILITIES, Hex.decode("E0F8C8")),
            TlvNode.primitive(Tags.CVM_RESULTS, cvmResults),
        )
        return Tlv.encode(nodes)
    }

    private companion object {
        /** Sem CVM realizado (valor original do simulador: 3F 00 00). */
        val CVM_NONE = byteArrayOf(0x3F, 0x00, 0x00)

        /** PIN online cifrado verificado: método 02, condição 00 (always), resultado 02 (successful). */
        val CVM_PIN_ONLINE_SUCCESS = byteArrayOf(0x02, 0x00, 0x02)
    }
}
