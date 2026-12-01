package com.acquirer.pos.modules.payment.terminal.domain.usecase

import com.acquirer.pos.modules.payment.terminal.domain.entity.CapkConfig
import com.acquirer.pos.modules.payment.terminal.domain.entity.EmvTables
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Tabelas utilizáveis hoje e os avisos desta data. Derivado: nunca é guardado. */
data class UsableTables(val tables: EmvTables?, val warnings: List<String>)

/**
 * Política de CAPK (doc §5): vencida ou com checksum inválido não é carregada;
 * próxima do vencimento gera alerta mas continua utilizável.
 */
object CapkPolicy {
    const val EXPIRY_ALERT_DAYS = 30L

    fun usable(tables: EmvTables?, today: LocalDate): UsableTables {
        if (tables == null) return UsableTables(null, listOf("NO_TABLES"))
        val warnings = mutableListOf<String>()
        val usable = mutableListOf<CapkConfig>()
        for (capk in tables.capks) {
            when {
                capk.expiration.isBefore(today) -> warnings += "CAPK_EXPIRED"
                !capk.checksumMatches() -> warnings += "CAPK_BAD_CHECKSUM"
                else -> {
                    if (ChronoUnit.DAYS.between(today, capk.expiration) <= EXPIRY_ALERT_DAYS) warnings += "CAPK_EXPIRING"
                    usable += capk
                }
            }
        }
        return UsableTables(tables.copy(capks = usable), warnings)
    }
}
