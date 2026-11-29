@file:OptIn(ExperimentalRoborazziApi::class)

package com.kotlinfoundation.koko.screenshot

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.InternalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziComposeOptions
import com.github.takahirom.roborazzi.RoborazziComposePreviewTestCategory
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.composeTestRule
import com.github.takahirom.roborazzi.inspectionMode
import com.github.takahirom.roborazzi.manualAdvance
import com.github.takahirom.roborazzi.previewDevice
import com.kotlinfoundation.koko.util.StoreScreenshot
import org.junit.Rule
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import sergio.sastre.composable.preview.scanner.android.AndroidComposablePreviewScanner
import sergio.sastre.composable.preview.scanner.android.AndroidPreviewInfo
import sergio.sastre.composable.preview.scanner.core.preview.ComposablePreview
import sergio.sastre.composable.preview.scanner.core.preview.getAnnotation

/**
 * Regression screenshot tests — snapshots every `@Preview` under [PACKAGE_ROOT]
 * EXCEPT those tagged with [StoreScreenshot] (those are storefront assets handled
 * by [StoreScreenshotGeneratorTest]).
 *
 * - Local refresh: `./gradlew :shared:recordRoborazziAndroidHostTest`.
 * - PR check: `./gradlew :shared:verifyRoborazziAndroidHostTest`.
 *
 * Goldens land under `shared/src/androidHostTest/snapshots/`. The `@Preview` import
 * MUST be `androidx.compose.ui.tooling.preview.Preview` — the deprecated JetBrains
 * one is not discovered.
 */
@OptIn(InternalRoborazziApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// Robolectric lacks RenderEffect.createRuntimeShaderEffect's native binding. Capture the real
// Android 12 blur/tint fallback; CanvasGlassRenderingTest separately exercises native Skia glass.
@Config(application = android.app.Application::class, manifest = Config.NONE, sdk = [32])
class PreviewScreenshotTest(
    private val preview: ComposablePreview<AndroidPreviewInfo>,
) {
    @get:Rule
    val composeRule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule()

    @Category(RoborazziComposePreviewTestCategory::class)
    @Test
    fun snapshot() {
        @Suppress("UNCHECKED_CAST")
        val ruleForOptions =
            composeRule as
                AndroidComposeTestRule<ActivityScenarioRule<out ComponentActivity>, *>

        // Pair `previewDevice` with `composeTestRule` so Roborazzi sizes the activity window before
        // rendering. Without a device spec Robolectric falls back to its legacy default screen
        // (~320x470dp — a 2010-era mdpi phone), which renders every screen cramped and clips
        // anything taller off the captured bitmap. A `@Preview(device = ...)` alone does NOT fix
        // that: Robolectric never reads the annotation unless it's applied here.
        val deviceSpec = preview.previewInfo.device.takeIf { it.isNotBlank() } ?: DEFAULT_DEVICE_SPEC
        val composeOptions =
            RoborazziComposeOptions {
                composeTestRule(ruleForOptions)
                previewDevice(deviceSpec)
                if (preview.declaringClass.contains(".screens.huddle.") || preview.declaringClass.contains(".components.huddle.") ||
                    preview.declaringClass.contains(".components.canvas.")
                ) {
                    // Huddle uses bundled fonts and layered canvas surfaces. Capture a settled
                    // inspection frame, rather than racing the first composition/draw pass.
                    inspectionMode(true)
                    manualAdvance(composeRule, 300L)
                }
            }
        preview.captureRoboImage(
            filePath = "src/androidHostTest/snapshots/${preview.declaringClass}_${preview.methodName}.png",
            roborazziComposeOptions = composeOptions,
        )
    }

    companion object {
        private const val PACKAGE_ROOT = "com.kotlinfoundation.koko"
        private const val GENERATE_STOREFRONT_FLAG = "generateStoreScreenshots"

        /**
         * Screen size used when a `@Preview` doesn't name a device — a typical modern phone
         * (roughly Pixel 5). Set `@Preview(device = "spec:width=...")` on an individual preview to
         * render it at a different size, e.g. a tablet.
         */
        private const val DEFAULT_DEVICE_SPEC = "spec:width=411dp,height=891dp,dpi=420"

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun previews(): List<ComposablePreview<AndroidPreviewInfo>> {
            val isRoborazziTask =
                System.getProperty("roborazzi.test.record") == "true" ||
                    System.getProperty("roborazzi.test.verify") == "true" ||
                    System.getProperty("roborazzi.test.compare") == "true"
            if (!isRoborazziTask) return emptyList()

            // When the storefront generator runs (`./scripts/generate_store_screenshots.sh`),
            // skip the regression set so only @StoreScreenshot-tagged previews render.
            if (System.getProperty(GENERATE_STOREFRONT_FLAG) == "true") return emptyList()

            return AndroidComposablePreviewScanner()
                .scanPackageTrees(PACKAGE_ROOT)
                .includePrivatePreviews()
                .includeAnnotationInfoForAllOf(StoreScreenshot::class.java)
                .getPreviews()
                .filter { it.getAnnotation<StoreScreenshot>() == null }
        }
    }
}
