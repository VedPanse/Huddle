package com.kotlinfoundation.koko.root

import androidx.lifecycle.ViewModelStore
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.kotlinfoundation.koko.data.source.local.AppDatabase
import com.kotlinfoundation.koko.data.source.local.DatabaseProvider
import com.kotlinfoundation.koko.data.source.nearby.NearbyTransport
import com.kotlinfoundation.koko.data.source.nearby.NearbyTransportEvent
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleViewModel
import com.kotlinfoundation.koko.presentation.screens.huddle.showsProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.koin.core.context.GlobalContext
import org.koin.core.context.loadKoinModules
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Exercises the real bootstrap/DI graph with temporary storage and a radio-free platform boundary. */
@OptIn(ExperimentalCoroutinesApi::class)
class HuddleBootstrapTest {
    @Test
    fun `offline bootstrap resolves the real app and profile setup without provider keys or radio startup`() =
        runBlocking {
            val directory = Files.createTempDirectory("huddle-bootstrap")
            val transport = BootstrapTransport()
            val store = ViewModelStore()
            var database: AppDatabase? = null
            Dispatchers.setMain(Dispatchers.Unconfined)
            try {
                AppInitializer.initialize { allowOverride(true) }
                loadKoinModules(
                    module {
                        single<DatabaseProvider> {
                            object : DatabaseProvider {
                                override fun provideAppDatabaseBuilder() =
                                    Room
                                        .databaseBuilder<AppDatabase>(
                                            directory.resolve("huddle.db").toString(),
                                        ).setDriver(BundledSQLiteDriver())
                            }
                        }
                        factory<NearbyTransport> { transport }
                    },
                )
                val koin = GlobalContext.get()
                val viewModel = koin.get<HuddleViewModel>()
                store.put("huddle", viewModel)
                database = koin.get()
                withTimeout(10_000) {
                    while (viewModel.uiState.value.nearby
                            ?.isLoadingProfile != false
                    ) {
                        delay(20)
                    }
                }
                assertTrue(viewModel.uiState.value.showsProfile())
                assertEquals(0, transport.starts.get())
                assertTrue(
                    viewModel.uiState.value.savedCanvases
                        .isEmpty(),
                )
                store.clear()
                withTimeout(10_000) { while (!transport.closed.get()) delay(20) }
            } finally {
                store.clear()
                database?.close()
                stopKoin()
                Dispatchers.resetMain()
                directory.toFile().deleteRecursively()
            }
        }
}

private class BootstrapTransport : NearbyTransport {
    val starts = AtomicInteger()
    val closed = AtomicBoolean()
    override val isSupported = true
    override val events = emptyFlow<NearbyTransportEvent>()

    override suspend fun start(endpointInfo: ByteArray) {
        starts.incrementAndGet()
    }

    override suspend fun connect(
        endpointId: String,
        endpointInfo: ByteArray,
    ) = Unit

    override suspend fun approve(endpointId: String) = Unit

    override suspend fun reject(endpointId: String) = Unit

    override suspend fun send(
        endpointId: String,
        bytes: ByteArray,
    ) = Unit

    override suspend fun disconnect(endpointId: String) = Unit

    override suspend fun stopDiscovery() = Unit

    override fun close() {
        closed.set(true)
    }
}
