package com.acquirer.terminal.contract.system

import com.acquirer.terminal.contract.security.LogRecord
import com.acquirer.terminal.contract.TransactionId
import java.time.LocalDate

/** Fonte de dados do sistema. Produção: relógio e aleatoriedade do dispositivo. Simulação: [FakeSystemDatasource]. */
interface SystemDatasource {
    fun nowMillis(): Long
    fun today(): LocalDate
    fun newTransactionId(): TransactionId
    fun nextInt(fromInclusive: Int, toInclusive: Int): Int
    fun log(record: LogRecord)
}
