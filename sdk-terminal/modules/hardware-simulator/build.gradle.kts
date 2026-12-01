// Máquina simulada: implementa os datasources do terminal com fakes. Não vai para o app de produção.
dependencies {
    api(project(":sdk-terminal:modules:device"))
    implementation(libs.kotlinx.coroutines.core)
}
