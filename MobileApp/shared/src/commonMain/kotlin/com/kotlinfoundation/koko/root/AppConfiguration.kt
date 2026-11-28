package com.kotlinfoundation.koko.root

/** Product behavior configured at compile time; no accounts or cloud service keys are required. */
object AppConfiguration {
    /** Review the saved name/photo/planet on each fresh prototype launch without erasing data. */
    const val REPLAY_PROFILE_SETUP_ON_LAUNCH = true
}
