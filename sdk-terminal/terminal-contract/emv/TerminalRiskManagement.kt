package com.acquirer.terminal.contract.emv

/**
 * Gerenciamento de risco do terminal (EMV 4.4 Book 3, §10.6). Cada função devolve o efeito
 * na TVR; quem chama liga os bits. Nenhuma delas toca em hardware ou rede.
 */
object TerminalRiskManagement {

    /**
     * Floor limit (§10.6.1). [cumulativeLogAmount] é a soma já registrada para o mesmo PAN
     * (anti split-sales). Acima ou igual ao limite → ir online.
     */
    fun exceedsFloorLimit(amount: Long, floorLimit: Long, cumulativeLogAmount: Long = 0L): Boolean =
        amount + cumulativeLogAmount >= floorLimit

    /**
     * Seleção aleatória (§10.6.2). [randomPercent] é um inteiro em 1..99 gerado pelo chamador.
     * Transações acima do floor limit não passam por aqui (já vão online pelo floor).
     */
    fun isRandomlySelected(amount: Long, params: RandomSelection, randomPercent: Int): Boolean {
        require(randomPercent in 1..99) { "número aleatório deve estar em 1..99" }
        if (params.floorLimit == 0L || amount >= params.floorLimit) return false

        val targetPercent = if (amount < params.thresholdValue) {
            params.targetPercent.toDouble()
        } else {
            // Seleção enviesada: interpola entre target e max-target (fórmula da nota 16).
            val range = (params.floorLimit - params.thresholdValue).toDouble()
            val factor = (amount - params.thresholdValue) / range
            (params.maxTargetPercent - params.targetPercent) * factor + params.targetPercent
        }
        return randomPercent <= targetPercent
    }

    /**
     * Verificação de velocidade (§10.6.3). [atc] e [lastOnlineAtc] vêm de GET DATA.
     * Se qualquer um faltar, ou ATC <= Last Online ATC, ambos os limites são marcados.
     */
    fun checkVelocity(
        atc: Int?,
        lastOnlineAtc: Int?,
        lowerLimit: Int,
        upperLimit: Int,
    ): VelocityResult {
        require(upperLimit >= lowerLimit) { "limite superior menor que o inferior" }
        val newCard = lastOnlineAtc == 0
        if (atc == null || lastOnlineAtc == null || atc <= lastOnlineAtc) {
            return VelocityResult(lowerExceeded = true, upperExceeded = true, newCard = newCard)
        }
        val difference = atc - lastOnlineAtc
        return VelocityResult(
            lowerExceeded = difference > lowerLimit,
            upperExceeded = difference > upperLimit,
            newCard = newCard,
        )
    }
}

data class RandomSelection(
    /** Target Percentage (0..99). */
    val targetPercent: Int,
    /** Threshold Value para seleção enviesada: zero ou positivo e menor que o floor. */
    val thresholdValue: Long,
    /** Maximum Target Percentage (0..99 e >= targetPercent). */
    val maxTargetPercent: Int,
    val floorLimit: Long,
) {
    init {
        require(targetPercent in 0..99) { "target fora de 0..99" }
        require(maxTargetPercent in 0..99 && maxTargetPercent >= targetPercent) { "max-target inválido" }
        require(thresholdValue >= 0 && (floorLimit == 0L || thresholdValue < floorLimit)) { "threshold inválido" }
    }
}

data class VelocityResult(val lowerExceeded: Boolean, val upperExceeded: Boolean, val newCard: Boolean) {
    fun applyTo(tvr: Tvr) {
        if (lowerExceeded) tvr.set(TvrBit.LOWER_CONSECUTIVE_OFFLINE_LIMIT_EXCEEDED)
        if (upperExceeded) tvr.set(TvrBit.UPPER_CONSECUTIVE_OFFLINE_LIMIT_EXCEEDED)
        if (newCard) tvr.set(TvrBit.NEW_CARD)
    }
}
