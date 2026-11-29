import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm")
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.compose)
}

dependencies {
    implementation(projects.shared)
    implementation(compose.desktop.currentOs)
    implementation(libs.kotlinx.coroutinesSwing)
    implementation(libs.filekit.core)
}

// The native bridge is a bundled process, not a dynamically downloaded runtime dependency.
// Keep its build outside shared compilation so headless tests never need Swift or Bluetooth.
val hostIsMac = System.getProperty("os.name").lowercase().contains("mac")
val nativeHelperDirectory = rootProject.layout.projectDirectory.dir("nearby-macos")
val buildNearbyMacHelper by tasks.registering(Exec::class) {
    group = "compose desktop"
    description = "Builds and signs Huddle's local macOS Bluetooth helper."
    enabled = hostIsMac
    workingDir(nativeHelperDirectory)
    commandLine("/bin/bash", nativeHelperDirectory.file("scripts/build-helper.sh").asFile.absolutePath, "debug")
    inputs.files(
        nativeHelperDirectory.file("Package.swift"),
        nativeHelperDirectory.file("Package.resolved"),
        nativeHelperDirectory.file("Info.plist"),
    )
    inputs.dir(nativeHelperDirectory.dir("Sources"))
    inputs.file(nativeHelperDirectory.file("scripts/build-helper.sh"))
    outputs.dir(nativeHelperDirectory.dir("build/HuddleNearbyHelper.app"))
    outputs.dir(nativeHelperDirectory.dir("build/app-resources"))
}

tasks.matching { it.name in setOf("run", "prepareAppResources", "createDistributable", "createReleaseDistributable") }.configureEach {
    if (hostIsMac) dependsOn(buildNearbyMacHelper)
}

compose.desktop {
    application {
        mainClass = "com.kotlinfoundation.koko.MainKt"

        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            packageName = "Huddle"
            packageVersion = "1.0.0"
            modules("java.sql")
            if (hostIsMac) appResourcesRootDir.set(nativeHelperDirectory.dir("build/app-resources"))
            macOS {
                bundleID = "com.kotlinfoundation.koko"
                iconFile.set(rootProject.file("branding/icons/huddle-macos.icns"))
                infoPlist {
                    extraKeysRawXml =
                        """
                        <key>NSBluetoothAlwaysUsageDescription</key>
                        <string>Huddle uses Bluetooth to find people nearby and share your chosen public profile and drawings.</string>
                        """.trimIndent()
                }
            }
            windows {
                iconFile.set(rootProject.file("branding/icons/huddle.ico"))
            }
            linux {
                iconFile.set(rootProject.file("branding/icons/huddle-linux.png"))
            }
        }
    }
}

// jpackage's additional-resource copy retains the helper bytes/signature but drops its Unix
// executable bit. Restore that bit in the final app image before installers consume it.
tasks.matching { it.name in setOf("createDistributable", "createReleaseDistributable") }.configureEach {
    if (hostIsMac) {
        val distribution = if (name == "createReleaseDistributable") "main-release" else "main"
        val helperExecutable =
            layout.buildDirectory
                .file(
                    "compose/binaries/$distribution/app/Huddle.app/Contents/app/resources/nearby/" +
                        "HuddleNearbyHelper.app/Contents/MacOS/huddle-nearby-bridge",
                ).get()
                .asFile
        outputs.upToDateWhen { helperExecutable.canExecute() }
        doLast {
            check(helperExecutable.isFile && helperExecutable.setExecutable(true, false)) {
                "Could not make the bundled Huddle nearby helper executable."
            }
        }
    }
}
