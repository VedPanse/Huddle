package com.kotlinfoundation.koko.root

/** Product behavior configured at compile time; no accounts or cloud service keys are required. */
object AppConfiguration {
    /** Optional prototype override; normal launches request setup only when no local profile exists. */
    const val REPLAY_PROFILE_SETUP_ON_LAUNCH = false
}
