@file:OptIn(ExperimentalWasmDsl::class)

import org.gradle.process.ExecOperations
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import javax.inject.Inject

plugins {
    alias(libs.plugins.multiplatform)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.compose)
}

abstract class OfflineDistributionServices
    @Inject
    constructor(
        val operations: ExecOperations,
    )

// Fingerprint the final distribution, including dependency workers, Wasm and Compose resources.
// Keep preparation inside Sync so its tracked output is the actual installable application.
tasks.withType<Sync>().matching { it.name in setOf("jsBrowserDistribution", "wasmJsBrowserDistribution") }.configureEach {
    val prepareScript = layout.projectDirectory.file("scripts/prepare-offline.mjs").asFile
    val workerTemplate = layout.projectDirectory.file("src/webMain/resources/sw.js").asFile
    val services = objects.newInstance(OfflineDistributionServices::class.java)
    inputs.files(prepareScript, workerTemplate)
    doLast {
        val directory = (this as Sync).destinationDir
        services.operations
            .exec {
                commandLine("node", prepareScript.absolutePath, directory.absolutePath)
            }.assertNormalExitValue()
    }
}

kotlin {

    js {
        browser()
        binaries.executable()
    }

    wasmJs {
        outputModuleName.set("webApp")
        // Cross-origin isolation headers live in webpack.config.d/ —
        // a commonWebpackConfig {} block is a Gradle script object reference and cannot be
        // serialized by the configuration cache.
        browser()
        binaries.executable()
    }

    sourceSets {
        webMain.dependencies {
            implementation(projects.shared)
        }
    }
}
