package com.kotlinfoundation.koko.di

import org.koin.core.module.Module

/** Only local storage and native discovery bindings; no account, analytics, or cloud setup. */
expect val nearbyPlatformModule: Module
