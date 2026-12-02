// Fachada pública da simulação: o único módulo de simulação que o app importa. Os demais ficam em
// implementation, então não entram no classpath de quem consome. Assinaturas públicas usam só tipos do contrato.
kotlin {
    explicitApi()
}

dependencies {
    api(project(":pos-sdk:contract"))
    implementation(project(":pos-sdk:mock-data"))
    // Tipos que FakeData e SimulatedTerminal expõem (configuração, tabelas, host, device).
    implementation(project(":pos-sdk:modules:payment"))
    implementation(project(":pos-sdk:modules:acquirer"))
    implementation(project(":sdk-terminal:modules:device"))
    implementation(project(":sdk-terminal:terminal-contract"))
    implementation(project(":sdk-terminal:modules:hardware-simulator"))
}
