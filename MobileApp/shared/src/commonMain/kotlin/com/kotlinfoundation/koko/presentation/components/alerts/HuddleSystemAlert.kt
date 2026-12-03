package com.kotlinfoundation.koko.presentation.components.alerts

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf

/** Immutable copy for one application-level alert; showing it never grants an OS permission. */
data class HuddleSystemAlert(
    val key: String,
    val title: String,
    val message: String,
    val primaryLabel: String,
    val secondaryLabel: String,
)

enum class HuddleAlertResult { PRIMARY, SECONDARY }

/** Platform UI boundary. Cancellation must dismiss its owned alert without invoking either action. */
fun interface HuddleSystemAlertPresenter {
    suspend fun present(alert: HuddleSystemAlert): HuddleAlertResult
}

/** Pure screens/previews use the shared alert rendering; only the lifecycle entry installs native UI. */
val LocalHuddleSystemAlertPresenter = staticCompositionLocalOf<HuddleSystemAlertPresenter?> { null }

@Composable
expect fun rememberHuddleSystemAlertPresenter(): HuddleSystemAlertPresenter
