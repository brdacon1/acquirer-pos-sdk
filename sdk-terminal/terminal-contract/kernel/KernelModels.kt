package com.acquirer.terminal.contract.kernel

import com.acquirer.terminal.contract.TransactionId

data class KernelAid(
    val aid: ByteArray,
    val tacDenial: ByteArray,
    val tacOnline: ByteArray,
    val tacDefault: ByteArray,
    val floorLimit: Long,
    val terminalCountryCode: String,
)

data class KernelCapk(
    val rid: ByteArray,
    val index: Int,
    val modulus: ByteArray,
    val exponent: ByteArray,
    val expirationYymmdd: String,
    val checksum: ByteArray,
)
