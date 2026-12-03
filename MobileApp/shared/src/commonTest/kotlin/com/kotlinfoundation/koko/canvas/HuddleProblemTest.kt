package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleProblem
import com.kotlinfoundation.koko.presentation.screens.huddle.huddleProblem
import kotlin.test.Test
import kotlin.test.assertEquals

class HuddleProblemTest {
    @Test
    fun `Bluetooth errors select actionable copy without exposing native diagnostics`() {
        assertEquals(HuddleProblem.BLUETOOTH_OFF, huddleProblem("Turn on Bluetooth to find people nearby."))
        assertEquals(HuddleProblem.BLUETOOTH_PERMISSION, huddleProblem("Bluetooth access denied."))
        assertEquals(HuddleProblem.NEARBY, huddleProblem("Bluetooth advertising failed: NSError 17"))
        assertEquals(HuddleProblem.NEARBY, huddleProblem("The nearby helper exited (1)."))
        assertEquals(HuddleProblem.OTHER, huddleProblem("java.lang.IllegalStateException: unexpected internal value"))
    }
}
