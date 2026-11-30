/**
 * Pure Kotlin contracts shared by the protocol core and any head-unit surface.
 *
 * No Android or Compose dependency is allowed here: the architecture test fails if one appears.
 * Keeping the API in its own module makes that boundary a build dependency rather than a review
 * convention. The JSON bridge to a WebView renderer lives here too, so its wire format can be
 * tested on the JVM without Android stubs.
 */
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.junit)
}
