plugins {
    alias(libs.plugins.multiplatform).apply(false)
    alias(libs.plugins.compose.compiler).apply(false)
    alias(libs.plugins.compose).apply(false)
    alias(libs.plugins.android.application).apply(false)
    alias(libs.plugins.android.kotlin.multiplatform.library).apply(false)
    alias(libs.plugins.buildConfig).apply(false)
    alias(libs.plugins.kotlinx.serialization).apply(false)
    alias(libs.plugins.room).apply(false)
    alias(libs.plugins.ksp).apply(false)
    alias(libs.plugins.spotless)
}

val ktlintVersion = libs.versions.ktlint.get()

// Include the convention plugin build as well as runtime/test sources in subprojects.
spotless {
    kotlin {
        target(fileTree("build-logic/src") { include("**/*.kt") })
        ktlint(ktlintVersion)
            .setEditorConfigPath(rootProject.file(".editorconfig"))
    }
    kotlinGradle {
        target(
            files("build.gradle.kts", "settings.gradle.kts", "build-logic/build.gradle.kts", "build-logic/settings.gradle.kts"),
            fileTree("build-logic/src") { include("**/*.gradle.kts") },
        )
        ktlint(ktlintVersion)
            .setEditorConfigPath(rootProject.file(".editorconfig"))
    }
}

subprojects {
    apply(plugin = "com.diffplug.spotless")

    configure<com.diffplug.gradle.spotless.SpotlessExtension> {
        kotlin {
            target(
                fileTree("src") {
                    include("**/*.kt")
                    exclude("**/generated/**")
                },
            )
            ktlint(ktlintVersion)
                .setEditorConfigPath(rootProject.file(".editorconfig"))
        }
        kotlinGradle {
            target(file("build.gradle.kts"))
            ktlint(ktlintVersion)
                .setEditorConfigPath(rootProject.file(".editorconfig"))
        }
    }

    plugins.withType<org.jetbrains.kotlin.gradle.plugin.KotlinBasePlugin> {
        extensions
            .findByType<org.jetbrains.kotlin.gradle.dsl.KotlinProjectExtension>()
            ?.jvmToolchain(17)
    }
}
