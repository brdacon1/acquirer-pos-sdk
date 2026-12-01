// Distribuição com dados fixos: o app em desenvolvimento depende só do contrato; o resto é implementação.
dependencies {
    api(project(":pos-sdk:contract"))
    implementation(project(":pos-sdk:implementation"))
    implementation(project(":pos-sdk:modules:acquirer"))
    implementation(project(":pos-sdk:modules:payment"))
    implementation(project(":sdk-terminal:terminal-contract"))
    implementation(project(":sdk-terminal:modules:device"))
    implementation(project(":sdk-terminal:modules:hardware-simulator"))
    implementation(libs.kotlinx.coroutines.core)
}
