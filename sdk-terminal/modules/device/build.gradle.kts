// Leitor de cartão e kernel EMV: um módulo com seus datasources (fabricante ou simulado).
sourceSets {
    main {
        kotlin.srcDirs(".")
        kotlin.exclude("**/*.kts", "build/**")
    }
}

dependencies {
    api(project(":sdk-terminal:terminal-contract"))
    implementation(libs.kotlinx.coroutines.core)
}
