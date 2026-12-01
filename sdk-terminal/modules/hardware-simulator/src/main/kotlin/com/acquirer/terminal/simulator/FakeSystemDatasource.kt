package com.acquirer.terminal.simulator

import com.acquirer.terminal.contract.system.SystemDatasource

import com.acquirer.terminal.contract.security.LogRecord
import com.acquirer.terminal.contract.TransactionId
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Random
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/**
 * Sistema simulado: relógio controlável, ids sequenciais, aleatoriedade determinística e log em memória.
 * [records] guarda os logs para asserções (ex.: nenhum PAN em claro).
 */
class FakeSystemDatasource : SystemDatasource {
    /** 1 de dezembro de 2026, meio-dia no fuso local. */
    var millis: Long = LocalDate.of(2026, 12, 1).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    val records = CopyOnWriteArrayList<LogRecord>()
    private val counter = AtomicInteger(0)
    private val random = Random(42)

    override fun nowMillis(): Long = millis
    override fun today(): LocalDate = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()
    override fun newTransactionId(): TransactionId =
        TransactionId("00000000-0000-4000-8000-%012d".format(counter.incrementAndGet()))
    override fun nextInt(fromInclusive: Int, toInclusive: Int): Int = fromInclusive + random.nextInt(toInclusive - fromInclusive + 1)
    override fun log(record: LogRecord) {
        records += record
    }

    /** Avança o relógio: lote e log batem com os timestamps. */
    fun advance(milliseconds: Long) {
        millis += milliseconds
    }
}
