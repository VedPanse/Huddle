package com.kotlinfoundation.koko.di

import com.kotlinfoundation.koko.data.source.local.DatabaseProvider
import com.kotlinfoundation.koko.data.source.local.DatabaseProviderImpl
import com.kotlinfoundation.koko.data.source.nearby.MacNearbyTransport
import com.kotlinfoundation.koko.data.source.nearby.NearbyTransport
import com.kotlinfoundation.koko.util.defaultAsyncDispatcher
import org.koin.dsl.module

actual val nearbyPlatformModule =
    module {
        single<DatabaseProvider> { DatabaseProviderImpl() }
        factory<NearbyTransport> { MacNearbyTransport(defaultAsyncDispatcher) }
    }
