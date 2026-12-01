// Pagamento: transação, terminal, venda e lote, em subpastas de feature. Depende do backend e dos módulos do terminal.
dependencies {
    api(project(":pos-sdk:modules:acquirer"))
    api(project(":sdk-terminal:terminal-contract"))
    api(project(":sdk-terminal:modules:device"))
    implementation(libs.kotlinx.coroutines.core)
}
