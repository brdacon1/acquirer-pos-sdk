// Montagem: cria os módulos e expõe createAcquirerPos. Quem usa é a distribuição, não o app.
dependencies {
    api(project(":pos-sdk:contract"))
    api(project(":sdk-terminal:terminal-contract"))
    api(project(":pos-sdk:modules:acquirer"))
    api(project(":pos-sdk:modules:payment"))
    api(project(":sdk-terminal:modules:device"))
    implementation(libs.kotlinx.coroutines.core)
}
