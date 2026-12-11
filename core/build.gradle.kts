plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    api(libs.kotlinx.coroutines.core)
    api(libs.kotlinx.serialization.json)
    api(libs.okhttp)
    implementation(libs.okhttp.coroutines)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
}

tasks.test {
    // Set AURRAL_TEST_URL, AURRAL_TEST_USER and AURRAL_TEST_PASSWORD to run
    // LiveServerTest against a real Aurral; without them it is skipped.
    listOf("AURRAL_TEST_URL", "AURRAL_TEST_USER", "AURRAL_TEST_PASSWORD").forEach { name ->
        System.getenv(name)?.let { environment(name, it) }
    }
    testLogging { events("passed", "skipped", "failed"); showStandardStreams = false }
}
