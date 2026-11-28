/**
 * Pure projection-protocol code: wire framing and touch decoding.
 *
 * No Android dependency is available here. Keeping the protocol in its own JVM module makes the
 * boundary a build dependency rather than a review convention.
 */
plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    testImplementation(libs.junit)
}
