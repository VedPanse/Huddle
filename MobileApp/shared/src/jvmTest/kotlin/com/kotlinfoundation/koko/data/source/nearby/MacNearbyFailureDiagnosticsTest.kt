package com.kotlinfoundation.koko.data.source.nearby

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull

/** Native status diagnostics never interpolate free-form errors, profiles, payloads or endpoints. */
class MacNearbyFailureDiagnosticsTest {
    @Test
    fun `CONNECT status parses separately from its unchanged user-facing message`() {
        val event =
            assertIs<NearbyTransportEvent.Failure>(
                MacNearbyLineProtocol.decode(
                    """{"type":"failure","endpoint":"peer","message":"Bluetooth connection failed. Try again.","native_domain":"com.google.nearby.connections.error","native_code":8}"""
                        .encodeToByteArray(),
                ),
            )
        assertEquals("Bluetooth connection failed. Try again.", event.message)
        assertEquals("com.google.nearby.connections.error", event.nativeDomain)
        assertEquals(8L, event.nativeCode)
        assertEquals("native_failure domain=com.google.nearby.connections.error code=8", macNearbyFailureDiagnostic(event))
    }

    @Test
    fun `diagnostic formatter discards endpoint and every part of free-form native error text`() {
        val event =
            NearbyTransportEvent.Failure(
                message = "private-profile-name resume-credential payload-bytes (com.google.nearby.ble.error error 999)",
                endpointId = "private-endpoint-id",
                nativeDomain = "CBErrorDomain",
                nativeCode = -7,
            )
        val diagnostic = macNearbyFailureDiagnostic(event)
        assertEquals("native_failure domain=CBErrorDomain code=-7", diagnostic)
        listOf("private-profile-name", "resume-credential", "payload-bytes", "private-endpoint-id", "999").forEach {
            assertFalse(diagnostic.contains(it))
        }
    }

    @Test
    fun `unknown or oversized domains cannot smuggle arbitrary text into diagnostics`() {
        listOf("private-profile-id", "name and endpoint", "CBErrorDomain-private-profile", "a".repeat(1000)).forEach { domain ->
            val event =
                assertIs<NearbyTransportEvent.Failure>(
                    MacNearbyLineProtocol.decode(
                        """{"type":"failure","message":"Generic failure.","native_domain":"$domain","native_code":9}""".encodeToByteArray(),
                    ),
                )
            assertNull(event.nativeDomain)
            assertEquals("native_failure domain=unclassified code=9", macNearbyFailureDiagnostic(event))
        }
        val forged = NearbyTransportEvent.Failure("Secret", nativeDomain = "private-profile-id", nativeCode = 10)
        assertEquals("native_failure domain=unclassified code=10", macNearbyFailureDiagnostic(forged))
    }

    @Test
    fun `legacy failure lines remain supported without scraping numbers from their messages`() {
        val event =
            assertIs<NearbyTransportEvent.Failure>(
                MacNearbyLineProtocol.decode(
                    """{"type":"failure","message":"Connection failed (CBErrorDomain error 42)."}""".encodeToByteArray(),
                ),
            )
        assertNull(event.nativeDomain)
        assertNull(event.nativeCode)
        assertEquals("native_failure domain=unclassified code=unknown", macNearbyFailureDiagnostic(event))
    }
}
