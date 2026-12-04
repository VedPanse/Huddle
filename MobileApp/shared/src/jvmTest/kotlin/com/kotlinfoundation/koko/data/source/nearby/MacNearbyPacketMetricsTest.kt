package com.kotlinfoundation.koko.data.source.nearby

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MacNearbyPacketMetricsTest {
    @Test
    fun `channel trial accepts only the exact fixed records`() {
        for (record in listOf("trial=baseline", "trial=candidate", "encrypted=gatt", "encrypted=l2cap")) {
            val line = "huddle_channel $record"
            assertEquals(line, macNearbyPacketMetric(line))
            assertNull(macNearbyPacketMetric("$line endpoint=personal"))
        }
        assertNull(macNearbyPacketMetric("huddle_channel encrypted=unknown"))
    }

    @Test
    fun `only the fixed size only overlay record is forwarded`() {
        val line = "huddle_weave role=peripheral phase=negotiated offered_bytes=0 negotiated_bytes=185 current_bytes=185"
        assertEquals(line, macNearbyPacketMetric(line))
        assertNull(macNearbyPacketMetric("peer-name $line"))
        assertNull(macNearbyPacketMetric("$line peer-id=private"))
        assertNull(macNearbyPacketMetric(line.replace("185", "185\nsecret")))
        assertNull(macNearbyPacketMetric(line.replace("peripheral", "arbitrary-user-text")))
        assertNull(macNearbyPacketMetric(line.replace("185", "123456789")))
    }
}
