package com.acquirer.terminal.contract.emv

/**
 * Máscara de bits de N bytes. Índice de byte 0-based, máscara como inteiro (ex.: 0x80).
 * Usada por TVR, TSI e pelos Action Codes (IAC/TAC), que têm o mesmo formato (doc §10.7).
 */
class ByteMask private constructor(private val data: ByteArray) {

    val size: Int get() = data.size

    fun isSet(index: Int, mask: Int): Boolean = (data[index].toInt() and mask) != 0

    fun set(index: Int, mask: Int) {
        data[index] = (data[index].toInt() or mask).toByte()
    }

    /** True se algum bit em comum estiver ligado nas duas máscaras. */
    fun intersects(other: ByteMask): Boolean {
        require(size == other.size) { "máscaras de tamanhos diferentes" }
        return data.indices.any { (data[it].toInt() and other.data[it].toInt()) != 0 }
    }

    fun toBytes(): ByteArray = data.copyOf()

    fun toHex(): String = Hex.encode(data)

    fun copy(): ByteMask = ByteMask(data.copyOf())

    override fun equals(other: Any?): Boolean = other is ByteMask && data.contentEquals(other.data)

    override fun hashCode(): Int = data.contentHashCode()

    override fun toString(): String = toHex()

    companion object {
        fun of(bytes: ByteArray): ByteMask = ByteMask(bytes.copyOf())

        fun zeros(size: Int): ByteMask = ByteMask(ByteArray(size))

        fun ones(size: Int): ByteMask = ByteMask(ByteArray(size) { 0xFF.toByte() })
    }
}

/** Bits da TVR (Terminal Verification Results, tag 95). Annex C5, Table 46. */
enum class TvrBit(val byteIndex: Int, val mask: Int, val meaning: String) {
    OFFLINE_DATA_AUTH_NOT_PERFORMED(0, 0x80, "Autenticação offline não realizada"),
    SDA_FAILED(0, 0x40, "SDA falhou"),
    ICC_DATA_MISSING(0, 0x20, "Dados do ICC ausentes"),
    CARD_ON_EXCEPTION_FILE(0, 0x10, "Cartão no arquivo de exceção do terminal"),
    DDA_FAILED(0, 0x08, "DDA falhou"),
    CDA_FAILED(0, 0x04, "CDA falhou"),
    SDA_SELECTED(0, 0x02, "SDA selecionado"),
    XDA_SELECTED(0, 0x01, "XDA selecionado"),

    ICC_TERMINAL_VERSION_DIFFERENT(1, 0x80, "Versões de aplicação do ICC e do terminal diferentes"),
    EXPIRED_APPLICATION(1, 0x40, "Aplicação expirada"),
    APPLICATION_NOT_EFFECTIVE(1, 0x20, "Aplicação ainda não vigente"),
    SERVICE_NOT_ALLOWED(1, 0x10, "Serviço não permitido para este produto de cartão"),
    NEW_CARD(1, 0x08, "Cartão novo"),

    CARDHOLDER_VERIFICATION_NOT_SUCCESSFUL(2, 0x80, "Verificação do portador não bem-sucedida"),
    UNRECOGNISED_CVM(2, 0x40, "CVM não reconhecido"),
    PIN_TRY_LIMIT_EXCEEDED(2, 0x20, "Limite de tentativas de PIN excedido"),
    PIN_REQUIRED_PAD_NOT_PRESENT(2, 0x10, "PIN requerido e PIN pad ausente ou com defeito"),
    PIN_REQUIRED_NOT_ENTERED(2, 0x08, "PIN requerido, PIN pad presente, mas PIN não digitado"),
    ONLINE_CVM_CAPTURED(2, 0x04, "CVM online capturado"),

    TRANSACTION_EXCEEDS_FLOOR_LIMIT(3, 0x80, "Transação excede o floor limit"),
    LOWER_CONSECUTIVE_OFFLINE_LIMIT_EXCEEDED(3, 0x40, "Limite inferior de offline consecutivo excedido"),
    UPPER_CONSECUTIVE_OFFLINE_LIMIT_EXCEEDED(3, 0x20, "Limite superior de offline consecutivo excedido"),
    TRANSACTION_SELECTED_RANDOMLY(3, 0x10, "Transação selecionada aleatoriamente para online"),
    MERCHANT_FORCED_ONLINE(3, 0x08, "Lojista forçou a transação online"),

    DEFAULT_TDOL_USED(4, 0x80, "TDOL padrão usado"),
    ISSUER_AUTHENTICATION_FAILED(4, 0x40, "Autenticação do emissor falhou"),
    SCRIPT_FAILED_BEFORE_FINAL_GENERATE_AC(4, 0x20, "Script falhou antes do GENERATE AC final"),
    SCRIPT_FAILED_AFTER_FINAL_GENERATE_AC(4, 0x10, "Script falhou após o GENERATE AC final"),
    CA_ECC_KEY_MISSING(4, 0x04, "Chave ECC da CA ausente"),
    ECC_KEY_RECOVERY_FAILED(4, 0x02, "Recuperação da chave ECC falhou"),
}

/** Terminal Verification Results: 5 bytes, uma flag por bit de [TvrBit]. */
class Tvr private constructor(internal val mask: ByteMask) {

    constructor() : this(ByteMask.zeros(SIZE))

    fun set(bit: TvrBit) = mask.set(bit.byteIndex, bit.mask)

    fun isSet(bit: TvrBit): Boolean = mask.isSet(bit.byteIndex, bit.mask)

    fun setAll(bits: Collection<TvrBit>) = bits.forEach { set(it) }

    fun activeBits(): List<TvrBit> = TvrBit.entries.filter { isSet(it) }

    fun intersects(actionCode: ByteMask): Boolean = mask.intersects(actionCode)

    fun toHex(): String = mask.toHex()

    fun toBytes(): ByteArray = mask.toBytes()

    fun copy(): Tvr = Tvr(mask.copy())

    override fun toString(): String = "TVR=${toHex()}"

    companion object {
        const val SIZE = 5

        fun fromBytes(bytes: ByteArray): Tvr {
            require(bytes.size == SIZE) { "TVR deve ter $SIZE bytes" }
            return Tvr(ByteMask.of(bytes))
        }
    }
}

/** Bits da TSI (Transaction Status Information, tag 9B). Annex C6, Table 47. */
enum class TsiBit(val byteIndex: Int, val mask: Int, val meaning: String) {
    OFFLINE_DATA_AUTH_PERFORMED(0, 0x80, "Autenticação offline realizada"),
    CARDHOLDER_VERIFICATION_PERFORMED(0, 0x40, "Verificação do portador realizada"),
    CARD_RISK_MANAGEMENT_PERFORMED(0, 0x20, "Gerenciamento de risco do cartão realizado"),
    ISSUER_AUTHENTICATION_PERFORMED(0, 0x10, "Autenticação do emissor realizada"),
    TERMINAL_RISK_MANAGEMENT_PERFORMED(0, 0x08, "Gerenciamento de risco do terminal realizado"),
    SCRIPT_PROCESSING_PERFORMED(0, 0x04, "Processamento de script realizado"),
}

/** Transaction Status Information: 2 bytes, o terminal marca as etapas que executou. */
class Tsi private constructor(private val mask: ByteMask) {

    constructor() : this(ByteMask.zeros(SIZE))

    fun set(bit: TsiBit) = mask.set(bit.byteIndex, bit.mask)

    fun isSet(bit: TsiBit): Boolean = mask.isSet(bit.byteIndex, bit.mask)

    fun toHex(): String = mask.toHex()

    fun toBytes(): ByteArray = mask.toBytes()

    companion object {
        const val SIZE = 2
    }
}

/**
 * Códigos de ação (Issuer Action Code e Terminal Action Code, doc §10.7).
 * Mesmo formato da TVR: cada bit ligado diz "se esta condição ocorrer, faça X".
 */
class ActionCode(val mask: ByteMask) {
    companion object {
        /** Sem código configurado: nenhum bit ligado (valor padrão do TAC). */
        fun none(): ActionCode = ActionCode(ByteMask.zeros(Tvr.SIZE))

        /** Todos os bits ligados (valor padrão de IAC-Online e IAC-Default quando ausentes). */
        fun all(): ActionCode = ActionCode(ByteMask.ones(Tvr.SIZE))

        fun of(bytes: ByteArray): ActionCode {
            require(bytes.size == Tvr.SIZE) { "action code deve ter ${Tvr.SIZE} bytes" }
            return ActionCode(ByteMask.of(bytes))
        }
    }
}

/** Trio de códigos de ação de um emissor (IAC) ou de uma adquirente (TAC). */
data class ActionCodeSet(
    val denial: ActionCode,
    val online: ActionCode,
    val default: ActionCode,
) {
    companion object {
        /**
         * Padrão do IAC quando ausente no cartão (doc §10.7):
         * Denial = zeros; Online e Default = todos os bits ligados.
         */
        fun issuerDefaults(): ActionCodeSet = ActionCodeSet(ActionCode.none(), ActionCode.all(), ActionCode.all())

        /** Padrão do TAC quando ausente no terminal: tudo zero. */
        fun terminalDefaults(): ActionCodeSet = ActionCodeSet(ActionCode.none(), ActionCode.none(), ActionCode.none())
    }
}
