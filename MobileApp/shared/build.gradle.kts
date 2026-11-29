@file:OptIn(ExperimentalKotlinGradlePluginApi::class)

import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType

plugins {
    alias(libs.plugins.multiplatform)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.compose)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.buildConfig)
    alias(libs.plugins.kotlinx.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
    alias(libs.plugins.roborazzi)
}

kotlin {
    applyDefaultHierarchyTemplate {
        common {
            group("mobile") {
                group("ios")
                // Match by platformType so the new AGP 9 KMP library Android target is included.
                withCompilations { it.target.platformType == KotlinPlatformType.androidJvm }
            }

            group("nonMobile") {
                withJs()
                withWasmJs()
                withJvm()
            }

            group("nonWeb") {
                group("ios")
                withCompilations { it.target.platformType == KotlinPlatformType.androidJvm }
                withJvm()
            }
        }
    }

    android {
        namespace = "com.kotlinfoundation.koko.shared"
        compileSdk =
            libs.versions.android.compileSdk
                .get()
                .toInt()
        minSdk =
            libs.versions.android.minSdk
                .get()
                .toInt()
        androidResources { enable = true }
        compilerOptions {
            jvmTarget = JvmTarget.JVM_17
        }
        withHostTest { isIncludeAndroidResources = true }
    }

    listOf(
        iosArm64(),
        iosSimulatorArm64(),
    ).forEach {
        it.binaries.framework {
            baseName = "Shared"
            isStatic = true
            // Explicit bundle id for crash symbolication; silences the "Cannot infer a bundle ID" link warning.
            binaryOption("bundleId", "com.kotlinfoundation.koko.shared")
        }
    }

    jvm()
    // Browser codecs need real browser APIs. Enable their opt-in headless checks locally with
    // -Phuddle.webTests=true; ordinary source/build gates do not require Chrome in CI.
    val browserTestsEnabled = providers.gradleProperty("huddle.webTests").map(String::toBoolean).getOrElse(false)
    js {
        browser {
            testTask {
                enabled = browserTestsEnabled
                useKarma { useChromeHeadless() }
            }
        }
    }
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        browser {
            testTask {
                enabled = browserTestsEnabled
                useKarma { useChromeHeadless() }
            }
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(projects.designsystem)
            api(libs.compose.runtime)
            api(libs.compose.ui)
            api(libs.koin.core)
            implementation(libs.compose.foundation)
            implementation(libs.liquid)
            implementation(libs.compose.material3)
            implementation(libs.compose.components.resources)
            implementation(libs.compose.ui.tooling.preview)
            implementation(libs.napier)
            implementation(libs.room.runtime)
            implementation(libs.sqlite.async)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.ktor.core)
            implementation(libs.ktor.client.websockets)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.koin.compose)
            implementation(libs.koin.compose.viewmodel)
            implementation(libs.navigationevent.compose)
            implementation(libs.lifecyle.runtime)
            implementation(libs.uuid)
            implementation(libs.coil.compose)
            implementation(libs.kotlinx.datetime)
            implementation(libs.androidx.lifecycle.viewmodel)
            implementation(libs.filekit.core)
            implementation(libs.filekit.dialogs)
        }

        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.compose.uiTest)
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.ktor.client.mock)
        }

        // Android host tests run on the JVM via Robolectric. Roborazzi snapshots
        // every @Preview discovered by ComposablePreviewScanner.
        getByName("androidHostTest") {
            dependencies {
                implementation(libs.junit)
                implementation(libs.robolectric)
                implementation(libs.roborazzi)
                implementation(libs.roborazzi.compose)
                implementation(libs.roborazzi.junit.rule)
                implementation(libs.roborazzi.compose.preview.scanner.support)
                implementation(libs.composable.preview.scanner.android)
                implementation(libs.androidx.uitest.junit4)
                implementation(libs.androidx.uitest.testManifest)
            }
        }

        androidMain.dependencies {
            implementation(libs.google.nearby)
            implementation(libs.androidx.activityCompose)
            implementation(libs.kotlinx.coroutines.android)
            implementation(libs.ktor.client.okhttp)
            implementation(libs.koin.android)
        }

        iosMain.dependencies {
            implementation(libs.ktor.client.darwin)
        }

        jvmMain.dependencies {
            implementation(libs.ktor.server.core)
            implementation(libs.ktor.server.cio)
            implementation(libs.ktor.server.websockets)
            implementation(libs.kotlinx.coroutinesSwing)
            implementation(libs.ktor.client.okhttp)
        }

        getByName("jvmTest") {
            dependencies {
                // Headless Compose and real PNG tests need Skiko's native runtime on the host OS.
                implementation(compose.desktop.currentOs)
            }
        }

        getByName("nonWebMain") {
            dependencies {
                implementation(libs.sqlite.bundled)
            }
        }

        getByName("webMain") {
            dependencies {
                implementation(libs.ktor.client.js)
                implementation(libs.sqlite.web)
                implementation(npm("@sqlite.org/sqlite-wasm", "3.50.1-build1"))
                implementation(npm("sqlite-wasm-worker", project.file("sqlite-wasm-worker")))
            }
        }
    }
}

compose.resources {
    packageOfResClass = "com.kotlinfoundation.koko.generated.resources"
}

roborazzi {
    outputDir.set(layout.projectDirectory.dir("src/androidHostTest/snapshots"))
}

// Propagate `-PgenerateStoreScreenshots=true` to the test JVM as a system property so
// StoreScreenshotGeneratorTest's parameter list opens up. Without the flag the test
// is a no-op, keeping PR-check runs fast.
tasks.withType<Test>().configureEach {
    systemProperty(
        "generateStoreScreenshots",
        providers.gradleProperty("generateStoreScreenshots").orElse("false").get(),
    )

    // Run tests on JDK 21 while everything still COMPILES against 17 (jvmToolchain(17)).
    // Robolectric loads real dependency bytecode, and filekit >= 0.14 ships Java 21 class
    // files (major 65). On a 17 test JVM the preview scanner dies with
    // `UnsupportedClassVersionError: io/github/vinceglb/filekit/PlatformFile`, which takes
    // out the whole Roborazzi run. The foojay resolver in settings.gradle.kts provisions
    // the JDK automatically, so no manual install is needed.
    javaLauncher.set(
        javaToolchains.launcherFor {
            languageVersion.set(JavaLanguageVersion.of(21))
        },
    )
}

tasks.register("generateStoreScreenshots") {
    group = "huddle"
    description = "Render every @Preview @StoreScreenshot into distribution/store_screenshots/."
    dependsOn("recordRoborazziAndroidHostTest")
}

dependencies {
    add("kspAndroid", libs.room.compiler)
    add("kspIosArm64", libs.room.compiler)
    add("kspIosSimulatorArm64", libs.room.compiler)
    add("kspJvm", libs.room.compiler)
    add("kspWasmJs", libs.room.compiler)
    add("kspJs", libs.room.compiler)

    // Compose UI tooling — runtime-only artifact for inspecting the composition tree at runtime.
    // Per the JetBrains KMP-library AGP 9 skill, `androidRuntimeClasspath` keeps it off compile.
    "androidRuntimeClasspath"(libs.compose.uiTooling)
}

room3 {
    schemaDirectory("$projectDir/schemas")
}

buildConfig {
    packageName("com.kotlinfoundation.koko.common")
    buildConfigField("DEBUG", providers.gradleProperty("isDebugBuild").orNull?.toBoolean() ?: false)
}
