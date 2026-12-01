package com.acquirer.terminal.contract.emv

/** Pedido ao chip no GENERATE AC: TC (aprova offline), ARQC (vai online) ou AAC (nega). */
enum class Decision { TC, ARQC, AAC }

/**
 * Análise de ação do terminal (EMV 4.4 Book 3, §10.7).
 *
 * Compara a TVR com IAC (emissor, no cartão) e TAC (adquirente, no terminal), nesta ordem:
 * 1. Denial: qualquer bit em comum → AAC (sem tentar online).
 * 2. Online: qualquer bit em comum → ARQC. Senão → TC, sujeito à decisão final do chip.
 * 3. Default: usado quando o online não foi possível → AAC, senão TC.
 *
 * Decisão offline não é final: o chip pode devolver ARQC ou AAC no GENERATE AC.
 */
object TerminalActionAnalysis {

    /**
     * Primeira decisão. [canGoOnline] = terminal capaz de online (todo POS da adquirente).
     * Terminal offline-only segue a opção 2 do §10.7: pula Online e vai ao Default.
     */
    fun firstDecision(
        tvr: Tvr,
        issuer: ActionCodeSet,
        terminal: ActionCodeSet,
        canGoOnline: Boolean,
    ): Decision {
        if (tvr.intersects(issuer.denial.mask) || tvr.intersects(terminal.denial.mask)) {
            return Decision.AAC
        }
        if (!canGoOnline) return defaultDecision(tvr, issuer, terminal)
        if (tvr.intersects(issuer.online.mask) || tvr.intersects(terminal.online.mask)) {
            return Decision.ARQC
        }
        return Decision.TC
    }

    /** Decisão quando o terminal não consegue ir online (ou é offline-only). */
    fun defaultDecision(tvr: Tvr, issuer: ActionCodeSet, terminal: ActionCodeSet): Decision =
        if (tvr.intersects(issuer.default.mask) || tvr.intersects(terminal.default.mask)) {
            Decision.AAC
        } else {
            Decision.TC
        }

    /**
     * Padrão recomendado de TAC-Online e TAC-Default (§10.7, nota 18): estes bits devem ser 1
     * para que um cartão com IAC zerado não consiga aprovar tudo offline.
     */
    fun recommendedTerminalProtection(): ActionCodeSet {
        val protectedBits = Tvr()
        protectedBits.setAll(
            listOf(
                TvrBit.OFFLINE_DATA_AUTH_NOT_PERFORMED,
                TvrBit.SDA_FAILED,
                TvrBit.DDA_FAILED,
                TvrBit.CDA_FAILED,
                TvrBit.ECC_KEY_RECOVERY_FAILED,
                TvrBit.CA_ECC_KEY_MISSING,
            ),
        )
        val code = ActionCode.of(protectedBits.toBytes())
        return ActionCodeSet(ActionCode.none(), code, code)
    }
}
