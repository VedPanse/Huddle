package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasHuddleLineageCodec
import kotlin.test.Test
import kotlin.test.assertFails
import kotlin.test.assertFalse

class CanvasLineageCodecPrivacyTest {
    @Test
    fun `malformed ancestry cannot copy arbitrary peer payload into diagnostics`() {
        val marker = "private-peer-payload-that-must-not-enter-diagnostics"
        val malformed = """{"schema_version":1,"ancestors":[],"unexpected":"$marker"}"""
        val failure = assertFails { CanvasHuddleLineageCodec.decode(malformed) }
        assertFalse(failure.message.orEmpty().contains(marker))
    }
}
