package com.acquirer.pos.tests.testing

import com.acquirer.terminal.contract.kernel.KernelAid
import com.acquirer.terminal.contract.kernel.KernelCapk
import com.acquirer.pos.modules.payment.terminal.data.datasource.InMemoryTerminalDatasource

import com.acquirer.terminal.contract.device.IntegrityVerdict
import com.acquirer.terminal.device.domain.repository.DeviceRepository
import com.acquirer.terminal.system.domain.entity.CoreServices
import com.acquirer.terminal.contract.system.SystemDatasource
import com.acquirer.terminal.contract.security.LogRecord

import com.acquirer.terminal.contract.emv.Bcd
import com.acquirer.terminal.contract.emv.CryptogramInfoData
import com.acquirer.terminal.contract.emv.CryptogramType
import com.acquirer.terminal.contract.emv.Hex
import com.acquirer.terminal.contract.emv.Tags
import com.acquirer.terminal.contract.emv.Tlv
import com.acquirer.terminal.contract.emv.TlvNode
import com.acquirer.terminal.device.domain.repository.CardRepository
import com.acquirer.pos.modules.payment.terminal.data.model.EmvTablesCodec
import com.acquirer.pos.modules.payment.terminal.data.model.TerminalConfigCodec
import com.acquirer.pos.modules.payment.terminal.data.repository.TerminalRepositoryImpl
import com.acquirer.pos.modules.payment.terminal.domain.entity.AidConfig
import com.acquirer.pos.modules.payment.terminal.domain.entity.CapkConfig
import com.acquirer.pos.modules.payment.terminal.domain.entity.CoreState
import com.acquirer.pos.modules.payment.terminal.domain.entity.EmvTables
import com.acquirer.pos.modules.payment.terminal.domain.entity.Fetched
import com.acquirer.pos.modules.payment.terminal.domain.entity.Limits
import com.acquirer.pos.modules.payment.terminal.domain.entity.MerchantInfo
import com.acquirer.pos.modules.payment.terminal.domain.entity.TerminalConfig
import com.acquirer.pos.modules.payment.terminal.domain.entity.Timeouts
import com.acquirer.pos.modules.payment.terminal.domain.repository.TerminalRemoteRepository
import com.acquirer.terminal.contract.security.SecureLogger
import com.acquirer.terminal.contract.DeviceCapability
import com.acquirer.terminal.contract.DeviceInfo
import com.acquirer.terminal.contract.EntryMode
import com.acquirer.terminal.contract.Outcome
import com.acquirer.terminal.contract.PaymentType
import com.acquirer.terminal.contract.TransactionId
import com.acquirer.terminal.contract.kernel.CardSnapshot
import com.acquirer.terminal.contract.kernel.HostEmvResult
import com.acquirer.terminal.contract.kernel.KernelCallbacks
import com.acquirer.terminal.contract.kernel.KernelOutcome
import com.acquirer.terminal.contract.kernel.KernelStart
import com.acquirer.terminal.contract.kernel.KernelStartRequest
import com.acquirer.pos.modules.acquirer.domain.entity.AuthorizationRequest
import com.acquirer.pos.modules.acquirer.domain.entity.AuthorizationResponse
import com.acquirer.pos.modules.acquirer.data.datasource.AcquirerDatasource
import com.acquirer.pos.modules.acquirer.domain.entity.BatchReconciliation
import com.acquirer.pos.modules.acquirer.domain.entity.BatchSummary
import com.acquirer.pos.modules.acquirer.domain.entity.CancellationRequest
import com.acquirer.pos.modules.acquirer.domain.entity.HostCall
import com.acquirer.pos.modules.acquirer.domain.entity.RemoteStatus
import com.acquirer.pos.modules.acquirer.domain.entity.ReversalRequest
import com.acquirer.pos.modules.acquirer.domain.entity.SignedPayload
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking

/** Dublês em memória para testar usecases sem hardware, rede ou storage real. */

class FixedClock(var millis: Long = 1_800_000_000_000L) : SystemDatasource {
    val records = mutableListOf<LogRecord>()
    private val counter = AtomicInteger(0)

    override fun nowMillis(): Long = millis

    override fun today(): LocalDate = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()

    override fun newTransactionId(): TransactionId =
        TransactionId("00000000-0000-4000-8000-%012d".format(counter.incrementAndGet()))

    override fun nextInt(fromInclusive: Int, toInclusive: Int): Int = fromInclusive

    override fun log(record: LogRecord) {
        records += record
    }
}

fun services(clock: SystemDatasource) = CoreServices(clock, clock, SecureLogger({ clock.log(it) }, { clock.nowMillis() }), "0.1.0")

class StubAcquirer : AcquirerDatasource {
    val calls = mutableListOf<String>()
    val authorizations = mutableListOf<AuthorizationRequest>()
    val reversals = mutableListOf<ReversalRequest>()
    val confirmations = mutableListOf<TransactionId>()
    var authorizeResult: HostCall<AuthorizationResponse> = HostCall.Ok(approvedResponse())
    val reverseResults = ArrayDeque<HostCall<Unit>>()
    var confirmResult: HostCall<Unit> = HostCall.Ok(Unit)

    override suspend fun authorize(request: AuthorizationRequest): HostCall<AuthorizationResponse> {
        calls += "authorize"
        authorizations += request
        return authorizeResult
    }

    override suspend fun cancel(request: CancellationRequest): HostCall<Unit> = HostCall.NotSent

    override suspend fun confirm(transactionId: TransactionId): HostCall<Unit> {
        calls += "confirm"
        confirmations += transactionId
        return confirmResult
    }

    override suspend fun reverse(request: ReversalRequest): HostCall<Unit> {
        calls += "reverse"
        reversals += request
        return reverseResults.removeFirstOrNull() ?: HostCall.Ok(Unit)
    }

    override suspend fun status(transactionId: TransactionId): HostCall<RemoteStatus> = HostCall.NotSent

    override suspend fun closeBatch(summary: BatchSummary): HostCall<BatchReconciliation> = HostCall.NotSent
    override suspend fun fetchConfig(serial: String): HostCall<SignedPayload> = HostCall.NotSent
    override suspend fun fetchEmvTables(serial: String, currentVersion: Int): HostCall<SignedPayload?> = HostCall.NotSent
    override fun verify(body: ByteArray, signature: ByteArray): Boolean = true
}

fun approvedResponse(hostNsu: String = "9001") = AuthorizationResponse(
    approved = true,
    responseCode = "00",
    hostNsu = hostNsu,
    authorizationCode = "123456",
    issuerAuthenticationData = ByteArray(8) { 0x5A },
    issuerScripts = emptyList(),
)

class StubDevice(private var deviceInfo: DeviceInfo = defaultInfo()) : DeviceRepository {
    var integrity: IntegrityVerdict = IntegrityVerdict.Trusted
    var waitCardResult: Outcome<EntryMode> = Outcome.Ok(EntryMode.CHIP)
    var waits = 0
    var removals = 0
    var cancels = 0

    override suspend fun waitCard(modes: Set<EntryMode>, timeoutMillis: Long): Outcome<EntryMode> {
        waits++
        return waitCardResult
    }

    override suspend fun waitRemoval(): Outcome<Unit> {
        removals++
        return Outcome.Ok(Unit)
    }

    override fun cancelWait() {
        cancels++
    }

    override suspend fun readPin(attemptsLeft: Int?): Outcome<String?> = Outcome.Ok(null)

    override fun info(): Outcome<DeviceInfo> = Outcome.Ok(deviceInfo)
    override suspend fun checkIntegrity(): Outcome<IntegrityVerdict> = Outcome.Ok(integrity)

    fun replaceInfo(info: DeviceInfo) {
        deviceInfo = info
    }

    companion object {
        fun defaultInfo() = DeviceInfo(
            serial = "T-1",
            model = "Teste",
            firmware = "1.0",
            kernelVersion = "k-1",
            tamperFree = true,
            capabilities = setOf(DeviceCapability.CONTACT),
        )
    }
}

class StubCards(private val amount: Long) : CardRepository {
    var waitCardResult: Outcome<EntryMode> = Outcome.Ok(EntryMode.CHIP)
    var waits = 0
    var removals = 0
    var startCalls = 0
    var loadTablesCalls = 0
    var loadWarnings: List<String> = emptyList()
    var refusesAfterApproval = false
    val completions = mutableListOf<HostEmvResult>()

    override suspend fun waitCard(modes: Set<EntryMode>, timeoutMillis: Long): Outcome<EntryMode> {
        waits++
        return waitCardResult
    }

    override suspend fun waitRemoval(): Outcome<Unit> {
        removals++
        return Outcome.Ok(Unit)
    }

    override fun cancelWait() = Unit

    override suspend fun loadTables(aids: List<KernelAid>, capks: List<KernelCapk>): List<String> {
        loadTablesCalls++
        return loadWarnings
    }

    override suspend fun start(request: KernelStartRequest, callbacks: KernelCallbacks): Outcome<KernelStart> {
        startCalls++
        return Outcome.Ok(KernelStart.Online(
            CardSnapshot(
                maskedPan = "541333******0012",
                aid = Hex.decode(TEST_AID),
                brand = "MASTERCARD",
                entryMode = EntryMode.CHIP,
                emvData = validEmvData(amount),
            ),
        ))
    }

    override suspend fun complete(result: HostEmvResult): Outcome<KernelOutcome> {
        completions += result
        return Outcome.Ok(
            when (result) {
                is HostEmvResult.Approved ->
                    if (refusesAfterApproval) KernelOutcome.Declined(null) else KernelOutcome.Approved(ByteArray(8))
                else -> KernelOutcome.Declined(null)
            },
        )
    }
}

class FakeRemote(
    var config: Fetched = Fetched(null, emptyList()),
    var tables: Fetched = Fetched(null, emptyList()),
) : TerminalRemoteRepository {
    override suspend fun fetchConfig(serial: String): Fetched = config

    override suspend fun fetchTables(serial: String, currentVersion: Int): Fetched = tables
}

const val TEST_AID = "A0000000041010"

fun testConfig(minSdkVersion: String = "0.1.0") = TerminalConfig(
    version = 17,
    merchant = MerchantInfo("Loja Teste", "12345678000199", "5411"),
    enabledTypes = setOf(PaymentType.CREDIT, PaymentType.DEBIT),
    limits = Limits(maxAmount = 10_000_000, maxInstallments = 12),
    timeouts = Timeouts(cardMillis = 2_000, pinMillis = 2_000, hostMillis = 500),
    forceOnline = true,
    offlineApprovalAllowed = false,
    pendingReversalMaxAgeMillis = 3_600_000,
    minSdkVersion = minSdkVersion,
    terminalCountryCode = "076",
    emvApplicationVersion = 1,
)

fun testCapk(expiration: LocalDate = LocalDate.of(2030, 12, 31), checksumOk: Boolean = true): CapkConfig {
    val rid = Hex.decode("A000000004")
    val modulus = ByteArray(128) { (it + 3).toByte() }
    val exponent = Hex.decode("03")
    val digest = MessageDigest.getInstance("SHA-1")
    digest.update(rid)
    digest.update(0xEF.toByte())
    digest.update(modulus)
    digest.update(exponent)
    return CapkConfig(rid, 0xEF, modulus, exponent, expiration, if (checksumOk) digest.digest() else ByteArray(20))
}

fun testTables(version: Int = 42): EmvTables = EmvTables(
    version = version,
    aids = listOf(
        AidConfig(
            aid = Hex.decode(TEST_AID),
            brand = "MASTERCARD",
            floorLimit = 0,
            tacDenial = ByteArray(5),
            tacOnline = ByteArray(5) { 0xFF.toByte() },
            tacDefault = ByteArray(5) { 0xFF.toByte() },
        ),
    ),
    capks = listOf(testCapk()),
)

/** DE 55 válido: ARQC, valor e moeda iguais ao pedido, todos os campos obrigatórios. */
fun validEmvData(amount: Long): ByteArray = Tlv.encode(
    listOf(
        TlvNode.primitive(Tags.APPLICATION_CRYPTOGRAM, ByteArray(8) { 1 }),
        TlvNode.primitive(Tags.CRYPTOGRAM_INFORMATION_DATA, byteArrayOf(CryptogramInfoData.encode(CryptogramType.ARQC).toByte())),
        TlvNode.primitive(Tags.ATC, byteArrayOf(0, 1)),
        TlvNode.primitive(Tags.UNPREDICTABLE_NUMBER, ByteArray(4) { 2 }),
        TlvNode.primitive(Tags.TVR, ByteArray(5)),
        TlvNode.primitive(Tags.TRANSACTION_DATE, Hex.decode("261201")),
        TlvNode.primitive(Tags.TRANSACTION_TYPE, Hex.decode("00")),
        TlvNode.primitive(Tags.AMOUNT_AUTHORISED, Bcd.encode(amount, 6)),
        TlvNode.primitive(Tags.TRANSACTION_CURRENCY, Bcd.encode(986, 2)),
        TlvNode.primitive(Tags.AIP, Hex.decode("5800")),
        TlvNode.primitive(Tags.ISSUER_APPLICATION_DATA, ByteArray(8) { 3 }),
        TlvNode.primitive(Tags.TERMINAL_COUNTRY_CODE, Hex.decode("0076")),
        TlvNode.primitive(Tags.TERMINAL_CAPABILITIES, Hex.decode("E0F8C8")),
    ),
)

/** Terminal pronto: config e tabelas guardadas, status READY. */
fun readyTerminal(clock: SystemDatasource): TerminalRepositoryImpl {
    val terminal = TerminalRepositoryImpl(InMemoryTerminalDatasource(), clock)
    runBlocking {
        terminal.commitConfig(SignedPayload(TerminalConfigCodec.encode(testConfig()), ByteArray(0)))
        terminal.commitTables(SignedPayload(EmvTablesCodec.encode(testTables()), ByteArray(0)))
    }
    terminal.setStatus(CoreState.READY)
    return terminal
}
