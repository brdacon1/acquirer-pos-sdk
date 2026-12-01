// Contrato público do SDK de pagamento: AcquirerPos, PaymentSession, modelos e a impressora. Nada do terminal.
// Superfície pública: toda declaração precisa de modificador de visibilidade explícito.
kotlin {
    explicitApi()
}

dependencies {
    api(libs.kotlinx.coroutines.core)
}
