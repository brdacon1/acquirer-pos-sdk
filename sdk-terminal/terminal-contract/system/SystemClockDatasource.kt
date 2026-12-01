package com.acquirer.terminal.contract.system

import com.acquirer.terminal.contract.security.LogRecord
import com.acquirer.terminal.contract.TransactionId
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.ThreadLocalRandom

/** Implementação real: relógio do sistema, UUID v4 e aleatoriedade do JVM. [onLog] recebe os registros. */
class SystemClockDatasource(
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val onLog: (LogRecord) -> Unit = {},
) : SystemDatasource {
    override fun nowMillis(): Long = System.currentTimeMillis()
    override fun today(): LocalDate = LocalDate.now(zone)
    override fun newTransactionId(): TransactionId = TransactionId(UUID.randomUUID().toString())
    override fun nextInt(fromInclusive: Int, toInclusive: Int): Int =
        ThreadLocalRandom.current().nextInt(fromInclusive, toInclusive + 1)
    override fun log(record: LogRecord) = onLog(record)
}
