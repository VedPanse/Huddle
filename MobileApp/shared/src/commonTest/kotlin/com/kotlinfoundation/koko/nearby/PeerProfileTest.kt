package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.repository.PeerProfileRepository
import com.kotlinfoundation.koko.data.source.local.dao.PeerProfileDao
import com.kotlinfoundation.koko.data.source.local.entity.PeerProfileEntity
import com.kotlinfoundation.koko.domain.model.PeerProfile
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PeerProfileTest {
    @Test
    fun `profile names and identifiers follow participant limits`() {
        assertFailsWith<IllegalArgumentException> { PeerProfile("bad id", "Alex") }
        assertFailsWith<IllegalArgumentException> { PeerProfile("alex", " ") }
        assertFailsWith<IllegalArgumentException> { PeerProfile("alex", "a".repeat(49)) }
        assertFailsWith<IllegalArgumentException> { PeerProfile("alex", "Alex\nSam") }
        assertFailsWith<IllegalArgumentException> { PeerProfile("alex", " Alex") }
    }

    @Test
    fun `thumbnail header dimensions and byte count are checked before any bitmap decode`() {
        PeerProfile("alex", "Alex", jpegHeader(192, 192))
        assertFailsWith<IllegalArgumentException> { PeerProfile("alex", "Alex", jpegHeader(193, 192)) }
        assertFailsWith<IllegalArgumentException> { PeerProfile("alex", "Alex", jpegHeader(192, 65535)) }
        assertFailsWith<IllegalArgumentException> { PeerProfile("alex", "Alex", List(16 * 1024 + 1) { 0 }) }
        assertFailsWith<IllegalArgumentException> { PeerProfile("alex", "Alex", listOf(1, 2, 3, 4)) }
        assertFailsWith<IllegalArgumentException> { PeerProfile("alex", "Alex", jpegHeader(100, 100).dropLast(2)) }
    }

    @Test
    fun `an absent profile stays absent until save and concurrent edits retain one identity`() =
        runTest {
            val dao = FakePeerProfileDao()
            val repository = PeerProfileRepository(dao, BackgroundExecutor(StandardTestDispatcher(testScheduler), reportError = {}))
            assertNull(repository.load().getOrThrow())
            val first = async { repository.save(" Alex ", emptyList()).getOrThrow() }
            val second = async { repository.save("Sam", emptyList()).getOrThrow() }
            assertEquals(first.await().id, second.await().id)
            assertEquals(0, dao.row.value?.slot)
            assertEquals("Sam", repository.load().getOrThrow()?.displayName)
            assertTrue(repository.save("", emptyList()).isFailure)
            assertEquals("Sam", repository.load().getOrThrow()?.displayName)
        }
}

internal class FakePeerProfileDao : PeerProfileDao {
    val row = MutableStateFlow<PeerProfileEntity?>(null)

    override suspend fun getOwn(): PeerProfileEntity? = row.value

    override fun observeOwn() = row

    override suspend fun upsert(entity: PeerProfileEntity) {
        row.value = entity
    }
}

/** A bounded JPEG header fixture; tests validation without invoking a platform decoder. */
internal fun jpegHeader(
    width: Int,
    height: Int,
): List<Byte> =
    listOf(
        0xff,
        0xd8,
        0xff,
        0xc0,
        0,
        17,
        8,
        height ushr 8,
        height and 255,
        width ushr 8,
        width and 255,
        3,
        1,
        0x11,
        0,
        2,
        0x11,
        0,
        3,
        0x11,
        0,
        0xff,
        0xda,
        0,
        12,
        3,
        1,
        0,
        2,
        0,
        3,
        0,
        0,
        63,
        0,
        1,
        0xff,
        0xd9,
    ).map(Int::toByte)
