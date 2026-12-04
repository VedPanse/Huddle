import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask
import java.util.Properties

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
val macSigningIdentity =
    providers
        .environmentVariable("HUDDLE_MAC_SIGNING_IDENTITY")
        .orElse(
            providers.fileContents(rootProject.layout.projectDirectory.file("local.properties")).asText.map { text ->
                Properties().apply { load(text.reader()) }.getProperty("huddle.macSigningIdentity", "")
            },
        ).getOrElse("")
        .trim()
val buildNearbyMacHelper by tasks.registering(Exec::class) {
    group = "compose desktop"
    description = "Builds and signs Huddle's local macOS Bluetooth helper."
    enabled = hostIsMac
    workingDir(nativeHelperDirectory)
    commandLine("/bin/bash", nativeHelperDirectory.file("scripts/build-helper.sh").asFile.absolutePath, "debug")
    if (macSigningIdentity.isNotEmpty()) environment("HUDDLE_MAC_SIGNING_IDENTITY", macSigningIdentity)
    inputs.property("macSigningIdentity", macSigningIdentity)
    inputs.files(
        nativeHelperDirectory.file("Package.swift"),
        nativeHelperDirectory.file("Package.resolved"),
        nativeHelperDirectory.file("Info.plist"),
    )
    inputs.dir(nativeHelperDirectory.dir("Sources"))
    inputs.file(nativeHelperDirectory.file("scripts/build-helper.sh"))
    inputs.file(rootProject.file("scripts/prepare_nearby_apple_sdk.py"))
    inputs.dir(rootProject.file("nearby-apple-patches"))
    inputs.file(rootProject.file("branding/icons/huddle-macos.icns"))
    outputs.dir(nativeHelperDirectory.dir("build/HuddleNearbyHelper.app"))
    outputs.dir(nativeHelperDirectory.dir("build/app-resources"))
}

val desktopRadioDirectory = rootProject.layout.projectDirectory.dir("nearby-gatt")
val desktopRadioHost =
    when {
        System.getProperty("os.name").startsWith("Windows", ignoreCase = true) -> "windows"
        System.getProperty("os.name").equals("Linux", ignoreCase = true) -> "linux"
        else -> null
    }
val buildDesktopRadio by tasks.registering(Exec::class) {
    group = "compose desktop"
    description = "Packages the offline Bluetooth helper for the current Windows or Linux host."
    enabled = desktopRadioHost != null
    workingDir(desktopRadioDirectory)
    commandLine(if (desktopRadioHost == "windows") "python" else "python3", "package_bridge.py")
    inputs.files(fileTree(desktopRadioDirectory) { include("*.py", "*.txt", "*LICENSE*") })
    inputs.dir(rootProject.file("nearby-security/src"))
    inputs.file(rootProject.file("nearby-security/pom.xml"))
    outputs.dir(desktopRadioDirectory.dir("build/app-resources/${desktopRadioHost.orEmpty()}"))
}

tasks.matching { it.name in setOf("run", "prepareAppResources", "createDistributable", "createReleaseDistributable") }.configureEach {
    if (hostIsMac) dependsOn(buildNearbyMacHelper)
    if (desktopRadioHost != null) dependsOn(buildDesktopRadio)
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
            if (desktopRadioHost != null) appResourcesRootDir.set(desktopRadioDirectory.dir("build/app-resources"))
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
        val appBundle =
            layout.buildDirectory
                .dir("compose/binaries/$distribution/app/Huddle.app")
                .get()
                .asFile
        val developmentSigner =
            rootProject.layout.projectDirectory
                .file("scripts/sign_macos_dev.sh")
                .asFile
        val developmentIdentity = macSigningIdentity
        inputs.property("macSigningIdentity", developmentIdentity)
        inputs.file(developmentSigner)
        inputs.dir(nativeHelperDirectory.dir("build/app-resources/macos"))
        outputs.upToDateWhen { helperExecutable.canExecute() }
        doLast {
            check(helperExecutable.isFile && helperExecutable.setExecutable(true, false)) {
                "Could not make the bundled Huddle nearby helper executable."
            }
            if (developmentIdentity.isNotEmpty()) {
                val signing =
                    ProcessBuilder("/bin/bash", developmentSigner.absolutePath, appBundle.absolutePath, developmentIdentity)
                        .inheritIO()
                        .start()
                check(signing.waitFor() == 0) { "Could not sign Huddle with the configured development identity." }
            }
        }
    }
}

tasks.matching { desktopRadioHost != null && it.name in setOf("createDistributable", "createReleaseDistributable") }.configureEach {
    // A rebuilt helper must invalidate the app image even when all Kotlin classes are unchanged.
    inputs.dir(desktopRadioDirectory.dir("build/app-resources/$desktopRadioHost"))
    if (desktopRadioHost == "linux") {
        val distribution = if (name == "createReleaseDistributable") "main-release" else "main"
        val nearby = layout.buildDirectory.dir("compose/binaries/$distribution/app/Huddle/lib/app/resources/nearby")
        val launcherConfig = layout.buildDirectory.file("compose/binaries/$distribution/app/Huddle/lib/app/Huddle.cfg")
        doLast {
            // Debian's launcher can otherwise discover the Bluetooth helper's smaller JVM first.
            val config = launcherConfig.get().asFile
            val section = "[Application]"
            val runtime = "app.runtime=\$APPDIR/../runtime"
            val lines = config.readLines()
            check(section in lines) { "Missing jpackage application section." }
            if (runtime !in lines) {
                val updated = lines.filterNot { it.startsWith("app.runtime=") }.toMutableList()
                updated.add(updated.indexOf(section) + 1, runtime)
                config.writeText(updated.joinToString("\n", postfix = "\n"))
            }
            // The Compose resource copy can drop Unix executable bits.
            listOf("huddle-nearby-bridge", "runtime/bin/java").forEach { relative ->
                val executable = nearby.get().file(relative).asFile
                check(executable.isFile && executable.setExecutable(true, false)) { "Could not enable $relative in the app image." }
            }
        }
    }
}

// Install the same Linux image that was checked above, including its executable Bluetooth resources.
if (desktopRadioHost == "linux") {
    tasks.withType<AbstractJPackageTask>().matching { it.targetFormat == TargetFormat.Deb }.configureEach {
        val imageTask = if (name == "packageReleaseDeb") "createReleaseDistributable" else "createDistributable"
        val image = tasks.named<AbstractJPackageTask>(imageTask)
        appImage.set(image.flatMap { it.destinationDir.dir("Huddle") })
    }
}
