package com.kotlinfoundation.koko.root

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import com.kotlinfoundation.koko.designsystem.theme.AppTheme
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleNearbyDemo
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleScreen
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleViewModel
import org.koin.compose.viewmodel.koinViewModel

/** Huddle's accountless root; the optional visual fixture never starts radios or saves work. */
@Composable
fun App(nearbyDemo: Boolean = false) {
    AppTheme(isDarkMode = true) {
        HuddleStartup {
            if (nearbyDemo) {
                HuddleNearbyDemo(showProfileOnLaunch = AppConfiguration.REPLAY_PROFILE_SETUP_ON_LAUNCH)
            } else {
                val owner =
                    remember {
                        object : ViewModelStoreOwner {
                            override val viewModelStore = ViewModelStore()
                        }
                    }
                DisposableEffect(owner) {
                    onDispose { owner.viewModelStore.clear() }
                }
                HuddleScreen(viewModel = koinViewModel<HuddleViewModel>(viewModelStoreOwner = owner))
            }
        }
    }
}
