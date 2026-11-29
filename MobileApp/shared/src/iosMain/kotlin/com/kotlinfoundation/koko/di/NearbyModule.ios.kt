package com.kotlinfoundation.koko.di

import com.kotlinfoundation.koko.data.source.local.DatabaseProvider
import com.kotlinfoundation.koko.data.source.local.DatabaseProviderImpl
import com.kotlinfoundation.koko.data.source.nearby.IosNearbyPlatform
import com.kotlinfoundation.koko.data.source.nearby.NearbyTransport
import org.koin.dsl.module

actual val nearbyPlatformModule =
    module {
        single<DatabaseProvider> { DatabaseProviderImpl() }
        factory<NearbyTransport> { IosNearbyPlatform.createTransport() }
    }
