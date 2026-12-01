package com.acquirer.pos.modules.payment.terminal.domain.usecase

/** "a.b.c" >= "x.y.z" comparando número a número. Valores malformados contam como 0. */
fun isVersionAtLeast(current: String, minimum: String): Boolean {
    fun parts(v: String): List<Int> = v.split('.').map { it.toIntOrNull() ?: 0 }
    val a = parts(current)
    val b = parts(minimum)
    for (i in 0 until maxOf(a.size, b.size)) {
        val x = a.getOrElse(i) { 0 }
        val y = b.getOrElse(i) { 0 }
        if (x != y) return x > y
    }
    return true
}
