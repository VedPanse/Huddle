package com.kotlinfoundation.koko.designsystem.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.FontFamily

/** Apple resolves sans-serif to its system UI face. Android uses the bundled Inter family. */
expect val HuddleFontFamily: FontFamily

// Default Material 3 typography values
private val baseline = Typography()

internal val materialAppTypography =
        Typography(
            displayLarge = baseline.displayLarge.copy(fontFamily = HuddleFontFamily),
            displayMedium = baseline.displayMedium.copy(fontFamily = HuddleFontFamily),
            displaySmall = baseline.displaySmall.copy(fontFamily = HuddleFontFamily),
            headlineLarge = baseline.headlineLarge.copy(fontFamily = HuddleFontFamily),
            headlineMedium = baseline.headlineMedium.copy(fontFamily = HuddleFontFamily),
            headlineSmall = baseline.headlineSmall.copy(fontFamily = HuddleFontFamily),
            titleLarge = baseline.titleLarge.copy(fontFamily = HuddleFontFamily),
            titleMedium = baseline.titleMedium.copy(fontFamily = HuddleFontFamily),
            titleSmall = baseline.titleSmall.copy(fontFamily = HuddleFontFamily),
            bodyLarge = baseline.bodyLarge.copy(fontFamily = HuddleFontFamily),
            bodyMedium = baseline.bodyMedium.copy(fontFamily = HuddleFontFamily),
            bodySmall = baseline.bodySmall.copy(fontFamily = HuddleFontFamily),
            labelLarge = baseline.labelLarge.copy(fontFamily = HuddleFontFamily),
            labelMedium = baseline.labelMedium.copy(fontFamily = HuddleFontFamily),
            labelSmall = baseline.labelSmall.copy(fontFamily = HuddleFontFamily),
        )
