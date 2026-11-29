package com.kotlinfoundation.koko.data.source.nearby

/** Creates an independent native session for each repository; simulator capability stays explicit. */
interface IosNearbyDriverFactory {
    val isSupported: Boolean

    fun create(): NativeNearbyDriver
}

/** Installed by the Swift application before Koin starts. Installing it never starts native radios. */
object IosNearbyPlatform {
    private var driverFactory: IosNearbyDriverFactory? = null

    // Swift calls this entry point from iosApp.swift before Koin starts; Kotlin-only usage analysis cannot see that call.
    @Suppress("unused")
    fun configure(factory: IosNearbyDriverFactory) {
        check(driverFactory == null) { "iOS Nearby has already been configured." }
        driverFactory = factory
    }

    internal fun createTransport(): NearbyTransport =
        driverFactory?.takeIf { it.isSupported }?.let {
            NativeNearbyTransport(it.create(), kotlinx.coroutines.Dispatchers.Main.immediate)
        } ?: UnsupportedNearbyTransport()
}
