package com.kotlinfoundation.koko.drawing

import com.kotlinfoundation.koko.domain.model.drawing.RoomInvite
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class RoomInviteTest {
    @Test
    fun `private and loopback IPv4 invitations round trip without DNS`() {
        listOf(
            "10.0.0.1",
            "172.16.0.1",
            "172.31.255.254",
            "192.168.1.42",
            "169.254.1.1",
            "127.0.0.1",
        ).forEach { address ->
            val invite = RoomInvite(address, 45454, token)

            assertEquals(invite, RoomInvite.parse(invite.asConnectionText()))
            assertEquals(invite, RoomInvite.parse("  ${invite.asConnectionText()}\n"))
        }
    }

    @Test
    fun `public and non unicast destinations cannot be supplied as a local invitation`() {
        listOf(
            "8.8.8.8",
            "1.1.1.1",
            "172.15.255.255",
            "172.32.0.1",
            "192.169.0.1",
            "0.0.0.0",
            "224.0.0.1",
            "255.255.255.255",
        ).forEach { address ->
            assertFailsWith<IllegalArgumentException> { RoomInvite(address, 45454, token) }
        }
    }

    @Test
    fun `incomplete ambiguous and signed IPv4 octets are rejected`() {
        listOf(
            "10.0.1",
            "10.0.0.1.2",
            "10..0.1",
            "10.0.0.256",
            "10.0.0.-1",
            "10.0.0.+1",
            "10.0.0.-0",
            "010.0.0.1",
            "192.168.001.1",
            "localhost",
            "::1",
        ).forEach { address ->
            assertFailsWith<IllegalArgumentException> { RoomInvite(address, 45454, token) }
        }
    }

    @Test
    fun `ports and room credentials are validated at construction`() {
        listOf(0, -1, 65536).forEach { port ->
            assertFailsWith<IllegalArgumentException> { RoomInvite("10.0.0.1", port, token) }
        }
        listOf("", "a".repeat(31), "a".repeat(33), "A".repeat(32), "g".repeat(32)).forEach { credential ->
            assertFailsWith<IllegalArgumentException> { RoomInvite("10.0.0.1", 45454, credential) }
        }
        assertEquals(1, RoomInvite("10.0.0.1", 1, token).port)
        assertEquals(65535, RoomInvite("10.0.0.1", 65535, token).port)
    }

    @Test
    fun `only complete Huddle invitations are accepted`() {
        listOf(
            "",
            "10.0.0.1:45454",
            "http://10.0.0.1:45454/$token",
            "ws://10.0.0.1:45454/room",
            "huddle://10.0.0.1:45454/",
            "huddle://10.0.0.1:45454/$token?other=true",
            "huddle://10.0.0.1:45454/$token/extra",
            "huddle://10.0.0.1:99999999999999999999/$token",
            "huddle://8.8.8.8:45454/$token",
        ).forEach { text ->
            assertFailsWith<IllegalArgumentException> { RoomInvite.parse(text) }
        }
    }

    @Test
    fun `diagnostic representation excludes the admission credential`() {
        val invite = RoomInvite("192.168.1.42", 45454, token)

        assertFalse(invite.toString().contains(token))
        assertEquals("huddle://192.168.1.42:45454/$token", invite.asConnectionText())
    }

    private val token = "0123456789abcdef0123456789abcdef"
}
