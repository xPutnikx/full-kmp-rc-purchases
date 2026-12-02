@file:OptIn(ExperimentalWasmDsl::class)

import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
    alias(libs.plugins.androidLint)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

kotlin {
    jvmToolchain(21)

    jvm()
    js().browser()
    wasmJs().browser()

    androidLibrary {
        namespace = "com.bearminds.purchases"
        compileSdk = 36
        minSdk = 24
    }

    sourceSets {
        // Enable ExperimentalForeignApi for all Apple platforms
        named {
            it.lowercase().let { n -> n.startsWith("ios") || n.startsWith("macos") }
        }.configureEach {
            languageSettings {
                optIn("kotlinx.cinterop.ExperimentalForeignApi")
            }
        }
    }

    // For iOS targets, this is also where you should
    // configure native binary output. For more information, see:
    // https://kotlinlang.org/docs/multiplatform-build-native-binaries.html#build-xcframeworks

    // A step-by-step guide on how to include this library in an XCode
    // project can be found here:
    // https://developer.android.com/kotlin/multiplatform/migrate
    val xcfName = "purchasesKit"
    listOf(
        iosArm64(),
        iosX64(),
        iosSimulatorArm64(),
        macosArm64(),
        watchosArm64(),
        watchosArm32(),
        tvosArm64(),
        tvosSimulatorArm64()
    ).forEach {
        it.binaries.framework {
            baseName = xcfName
            isStatic = true
        }
    }

    // Source set declarations.
    // Declaring a target automatically creates a source set with the same name. By default, the
    // Kotlin Gradle Plugin creates additional source sets that depend on each other, since it is
    // common to share sources between related targets.
    // See: https://kotlinlang.org/docs/multiplatform-hierarchy.html
    sourceSets {
        commonMain {
            dependencies {
                implementation(libs.kotlin.stdlib)

                // Compose
                implementation(compose.runtime)
                implementation(compose.ui)

                // Koin
                implementation(libs.koin.core)
            }
        }

        commonTest {
            dependencies {
                implementation(libs.kotlin.test)
            }
        }

        androidMain {
            dependencies {
                implementation(libs.revenuecat.kmp.android.core)
                implementation(libs.revenuecat.android)
                implementation(libs.koin.android)
            }
        }

        iosMain {
            dependencies {
                implementation(libs.revenuecat.kmp.ios.core)
                implementation(libs.revenuecat.kmp.ios.ui)
                implementation(libs.revenuecat.kmp.ios.either)
                implementation(libs.revenuecat.kmp.ios.result)
            }
        }
        // iosMain and macosMain come from Kotlin's default hierarchy template
    }
}


afterEvaluate {
    configurations.matching {
        it.name.contains("tvos", ignoreCase = true) ||
                it.name.contains("watchos", ignoreCase = true)
    }.configureEach {
        exclude(group = "org.jetbrains.compose.ui", module = "ui")
    }

    // Exclude Amazon Appstore SDK globally - we only use Google Play
    configurations.configureEach {
        exclude(group = "com.revenuecat.purchases", module = "purchases-store-amazon")
        exclude(group = "com.amazon.device", module = "amazon-appstore-sdk")
    }
}