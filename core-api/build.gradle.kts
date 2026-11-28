/**
 * Pure Kotlin contracts shared by the protocol core and any head-unit surface.
 *
 * No Android or Compose dependency is allowed here: the architecture test fails if one appears.
 * Keeping the API in its own module makes that boundary a build dependency rather than a review
 * convention.
 */
plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    jvmToolchain(21)
}
