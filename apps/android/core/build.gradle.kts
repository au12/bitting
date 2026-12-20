// The platform-free part of the Android app: the secret catalog, GitHub's REST API and its secret encryption
// (libsodium sealed box), keystore creation and checks, Apple file checks and the notes files. Plain JVM, so the
// tests run anywhere and can check keystores against the JDK's own keytool.
plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.serialization")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    api("org.bouncycastle:bcprov-jdk18on:1.87")
    api("org.bouncycastle:bcpkix-jdk18on:1.87")
    testImplementation(kotlin("test"))
}

tasks.test {
    useJUnitPlatform()
    val fixtures = file("src/test/fixtures")
    // The fixtures are inputs: without this, Gradle calls the tests up to date after a fixture changes and skips them.
    inputs.dir(fixtures).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("fixtures")
    systemProperty("bitting.fixtures", fixtures.absolutePath)
    testLogging { events("failed", "skipped"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}
