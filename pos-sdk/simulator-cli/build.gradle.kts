// App de simulação independente: o SDK roda sozinho, sem Android nem o app do adquirente.
// Usa só a fachada pública (contract + simulation).
plugins {
    application
}

application {
    mainClass.set("com.acquirer.pos.cli.MainKt")
}

dependencies {
    implementation(project(":pos-sdk:contract"))
    implementation(project(":pos-sdk:simulation"))
    implementation(libs.kotlinx.coroutines.core)
}
