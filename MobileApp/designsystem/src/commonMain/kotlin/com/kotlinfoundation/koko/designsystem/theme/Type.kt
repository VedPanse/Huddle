package com.kotlinfoundation.koko.designsystem.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import com.kotlinfoundation.koko.designsystem.generated.resources.UiRes
import com.kotlinfoundation.koko.designsystem.generated.resources.poppins_bold
import com.kotlinfoundation.koko.designsystem.generated.resources.poppins_medium
import com.kotlinfoundation.koko.designsystem.generated.resources.poppins_regular
import com.kotlinfoundation.koko.designsystem.generated.resources.poppins_semibold
import org.jetbrains.compose.resources.Font

private val fontFamily
    @Composable get() =
        FontFamily(
            Font(
                UiRes.font.poppins_regular,
                FontWeight.Normal,
                FontStyle.Normal,
            ),
            Font(
                UiRes.font.poppins_medium,
                FontWeight.Medium,
                FontStyle.Normal,
            ),
            Font(
                UiRes.font.poppins_semibold,
                FontWeight.SemiBold,
                FontStyle.Normal,
            ),
            Font(
                UiRes.font.poppins_bold,
                FontWeight.Bold,
                FontStyle.Normal,
            ),
        )

// Default Material 3 typography values
private val baseline = Typography()

internal val materialAppTypography
    @Composable
    get() =
        Typography(
            displayLarge = baseline.displayLarge.copy(fontFamily = fontFamily),
            displayMedium = baseline.displayMedium.copy(fontFamily = fontFamily),
            displaySmall = baseline.displaySmall.copy(fontFamily = fontFamily),
            headlineLarge = baseline.headlineLarge.copy(fontFamily = fontFamily),
            headlineMedium = baseline.headlineMedium.copy(fontFamily = fontFamily),
            headlineSmall = baseline.headlineSmall.copy(fontFamily = fontFamily),
            titleLarge = baseline.titleLarge.copy(fontFamily = fontFamily),
            titleMedium = baseline.titleMedium.copy(fontFamily = fontFamily),
            titleSmall = baseline.titleSmall.copy(fontFamily = fontFamily),
            bodyLarge = baseline.bodyLarge.copy(fontFamily = fontFamily),
            bodyMedium = baseline.bodyMedium.copy(fontFamily = fontFamily),
            bodySmall = baseline.bodySmall.copy(fontFamily = fontFamily),
            labelLarge = baseline.labelLarge.copy(fontFamily = fontFamily),
            labelMedium = baseline.labelMedium.copy(fontFamily = fontFamily),
            labelSmall = baseline.labelSmall.copy(fontFamily = fontFamily),
        )
