package com.acquirer.terminal.contract.emv

/**
 * Tags EMV usadas pelo SDK. Nomes e números conforme EMV 4.4 Book 3, Annex A.
 * Só o subconjunto que o núcleo lê ou valida; o restante passa opaco pelo kernel.
 */
object Tags {
    val AID = Tag("4F")                       // Dedicated File name (AID)
    val PAN = Tag("5A")                       // Application PAN (sensível)
    val TRACK2_EQUIVALENT = Tag("57")         // Track 2 Equivalent Data (sensível, nunca vai ao host)
    val PAN_SEQUENCE = Tag("5F34")
    val EXPIRATION_DATE = Tag("5F24")
    val EFFECTIVE_DATE = Tag("5F25")
    val ISSUER_COUNTRY_CODE = Tag("5F28")
    val TRANSACTION_CURRENCY = Tag("5F2A")
    val AIP = Tag("82")                       // Application Interchange Profile
    val CVM_LIST = Tag("8E")
    val TVR = Tag("95")
    val TRANSACTION_DATE = Tag("9A")
    val TRANSACTION_TYPE = Tag("9C")
    val TSI = Tag("9B")
    val AMOUNT_AUTHORISED = Tag("9F02")
    val TERMINAL_COUNTRY_CODE = Tag("9F1A")
    val TERMINAL_CAPABILITIES = Tag("9F33")
    val TERMINAL_TYPE = Tag("9F35")
    val CVM_RESULTS = Tag("9F34")
    val UNPREDICTABLE_NUMBER = Tag("9F37")
    val ATC = Tag("9F36")
    val APPLICATION_CRYPTOGRAM = Tag("9F26")
    val CRYPTOGRAM_INFORMATION_DATA = Tag("9F27")
    val ISSUER_APPLICATION_DATA = Tag("9F10")
    val APPLICATION_VERSION_ICC = Tag("9F08")
    val APPLICATION_VERSION_TERMINAL = Tag("9F09")
    val ISSUER_ACTION_CODE_DEFAULT = Tag("9F0D")
    val ISSUER_ACTION_CODE_DENIAL = Tag("9F0E")
    val ISSUER_ACTION_CODE_ONLINE = Tag("9F0F")
    val LOWER_CONSECUTIVE_OFFLINE_LIMIT = Tag("9F14")
    val UPPER_CONSECUTIVE_OFFLINE_LIMIT = Tag("9F23")
    val LAST_ONLINE_ATC = Tag("9F13")
    val ISSUER_AUTHENTICATION_DATA = Tag("91")  // ARPC
    val ISSUER_SCRIPT_TEMPLATE_1 = Tag("71")
    val ISSUER_SCRIPT_TEMPLATE_2 = Tag("72")
    val TRACK2_DATA = Tag("9F6B")              // Track 2 Data (sensível)
    val RESPONSE_CODE = Tag("8A")
    val APPLICATION_LABEL = Tag("50")

    /**
     * Tags que nunca podem aparecer no DE 55 enviado ao host.
     * PAN e trilha são proibidos pela regra "o SDK nunca vê PAN ou trilha em claro" (doc §0, princípio 4).
     */
    val FORBIDDEN_IN_ONLINE_DATA: Set<Tag> = setOf(PAN, TRACK2_EQUIVALENT, TRACK2_DATA)

    /**
     * Mínimo para autorização online, do guia de estudo (seção 3, "DE 55"). A lista exata por
     * bandeira vem das tabelas EMV; esta é a base que o núcleo sempre exige.
     */
    val REQUIRED_ONLINE_DATA: List<Tag> = listOf(
        APPLICATION_CRYPTOGRAM,
        CRYPTOGRAM_INFORMATION_DATA,
        ATC,
        UNPREDICTABLE_NUMBER,
        TVR,
        TRANSACTION_DATE,
        TRANSACTION_TYPE,
        AMOUNT_AUTHORISED,
        TRANSACTION_CURRENCY,
        AIP,
        ISSUER_APPLICATION_DATA,
        TERMINAL_COUNTRY_CODE,
        TERMINAL_CAPABILITIES,
    )
}
