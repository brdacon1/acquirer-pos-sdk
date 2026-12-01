dependencies {
    testImplementation(project(":pos-sdk:implementation"))
    testImplementation(project(":pos-sdk:contract"))
    testImplementation(project(":pos-sdk:mock-data"))
    testImplementation(project(":sdk-terminal:terminal-contract"))
    testImplementation(project(":sdk-terminal:modules:hardware-simulator"))
    testImplementation(project(":sdk-terminal:modules:device"))
    testImplementation(project(":pos-sdk:modules:acquirer"))
    testImplementation(project(":pos-sdk:modules:payment"))
    testImplementation(kotlin("test"))
    testImplementation(libs.kotlinx.coroutines.test)
}
