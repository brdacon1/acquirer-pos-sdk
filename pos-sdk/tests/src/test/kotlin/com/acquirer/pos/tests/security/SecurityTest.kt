package com.acquirer.pos.tests.security

import com.acquirer.pos.tests.testing.FixedClock

import com.acquirer.pos.tests.testing.*

import com.acquirer.terminal.contract.system.SystemDatasource
import com.acquirer.terminal.contract.security.LogRecord

import com.acquirer.terminal.contract.security.Luhn
import com.acquirer.terminal.contract.security.PanDetector
import com.acquirer.terminal.contract.security.PanMasker
import com.acquirer.terminal.contract.security.SecureLogger

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** §12: PAN nunca em log, mascaramento 6+4 e lista branca de campos. */
class SecurityTest {

    private class Collector {
        val records = mutableListOf<LogRecord>()
        fun accept(record: LogRecord) {
            records += record
        }
    }

    private val clock = FixedClock(1_000L)

    @Test
    fun `Luhn validates the usual test card numbers`() {
        assertTrue(Luhn.isValid("4111111111111111"))
        assertFalse(Luhn.isValid("4111111111111112"))
        assertFalse(Luhn.isValid(""))
        assertFalse(Luhn.isValid("41111x1111111111"))
    }

    @Test
    fun `masking keeps six leading and four trailing digits`() {
        assertEquals("411111******1111", PanMasker.mask("4111111111111111"))
        assertEquals("411111******1111", PanMasker.mask("4111 1111 1111 1111"))
        assertFailsWith<IllegalArgumentException> { PanMasker.mask("1234") }
    }

    @Test
    fun `PAN detector recognises card numbers in text only`() {
        assertTrue(PanDetector.looksLikePan("4111 1111 1111 1111"))
        assertFalse(PanDetector.looksLikePan("1234"))
        // Números (ex.: timestamps) não são texto de PAN.
        assertFalse(PanDetector.looksLikePan(4111111111111111L))
    }

    @Test
    fun `logger drops fields outside the allowlist`() {
        val sink = Collector()
        SecureLogger(sink::accept, clock::nowMillis, strict = true).event("sale", "transactionId" to "t-1", "track2" to "4111111111111111")

        val record = sink.records.single()
        assertEquals(setOf("transactionId"), record.fields.keys)
    }

    @Test
    fun `logger in strict mode refuses a PAN in an allowed field`() {
        val sink = Collector()
        val logger = SecureLogger(sink::accept, clock::nowMillis, strict = true)
        assertFailsWith<IllegalStateException> { logger.event("sale", "amount" to "4111111111111111") }
        assertTrue(sink.records.isEmpty())
    }

    @Test
    fun `logger in production mode redacts a PAN in an allowed field`() {
        val sink = Collector()
        SecureLogger(sink::accept, clock::nowMillis).event("sale", "maskedPan" to "411111******1111", "amount" to "4111111111111111")

        val fields = sink.records.single().fields
        assertEquals("411111******1111", fields["maskedPan"])
        assertEquals("REDACTED", fields["amount"])
    }
}
