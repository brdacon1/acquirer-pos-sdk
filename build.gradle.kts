import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension

plugins {
    alias(libs.plugins.kotlin.jvm) apply false
}

// As saídas do Gradle ficam fora das pastas de código, em .build/<caminho do módulo>.
allprojects {
    layout.buildDirectory.set(rootProject.layout.projectDirectory.dir(".build/" + path.removePrefix(":").replace(":", "/").ifEmpty { "root" }))
}

subprojects {
    group = "com.acquirer.pos"
    version = "0.1.0-SNAPSHOT"

    repositories {
        mavenCentral()
    }

    pluginManager.apply("org.jetbrains.kotlin.jvm")

    // Bytecode Java 17: compatível com Android (SDKs de Sunmi/Ingenico) e com JDKs mais novos.
    extensions.configure<JavaPluginExtension> {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    extensions.configure<KotlinJvmProjectExtension> {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
            allWarningsAsErrors.set(true)
        }
    }

    tasks.withType<Test>().configureEach {
        useJUnitPlatform()
    }
}
