// Contrato do terminal: vocabulário e os datasources que cada fabricante (ou simulador) implementa.
sourceSets {
    main {
        kotlin.srcDirs(".")
        kotlin.exclude("**/*.kts", "build/**")
    }
}

dependencies {
    api(libs.kotlinx.coroutines.core)
}
