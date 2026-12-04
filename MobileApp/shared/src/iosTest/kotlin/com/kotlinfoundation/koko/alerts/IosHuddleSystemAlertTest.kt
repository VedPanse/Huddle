package com.kotlinfoundation.koko.alerts

import com.kotlinfoundation.koko.presentation.components.alerts.HuddleAlertResult
import com.kotlinfoundation.koko.presentation.components.alerts.HuddleSystemAlert
import com.kotlinfoundation.koko.presentation.components.alerts.IosAlertSession
import kotlinx.coroutines.runBlocking
import platform.UIKit.UIAlertAction
import platform.UIKit.UIAlertActionStyleCancel
import platform.UIKit.UIAlertActionStyleDefault
import platform.UIKit.UIAlertController
import platform.UIKit.UIAlertControllerStyleAlert
import platform.UIKit.UIUserInterfaceStyle.UIUserInterfaceStyleDark
import platform.UIKit.UIViewController
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class IosHuddleSystemAlertTest {
    @Test
    fun `a permission alert reaches UIKit presentation without replacing its reserved delegate`() =
        runBlocking {
            val host = UnattachedAlertHost()
            val session =
                IosAlertSession(
                    host,
                    HuddleSystemAlert("bluetooth", "Allow Bluetooth", "Find people nearby.", "Allow", "Not now"),
                )

            // A detached host models presentation failure without a foreground app or any Bluetooth access.
            // The production path must reach presentViewController; the former delegate assignment aborts first.
            assertEquals(HuddleAlertResult.SECONDARY, session.awaitResult())
            val alert = assertNotNull(host.alert)
            assertEquals(UIAlertControllerStyleAlert, alert.preferredStyle)
            assertEquals(UIUserInterfaceStyleDark, alert.overrideUserInterfaceStyle)
            assertEquals("Allow Bluetooth", alert.title)
            assertEquals("Find people nearby.", alert.message)
            val actions = alert.actions.filterIsInstance<UIAlertAction>()
            assertEquals(listOf("Allow", "Not now"), actions.map { it.title })
            assertEquals(listOf(UIAlertActionStyleDefault, UIAlertActionStyleCancel), actions.map { it.style })
            assertEquals(actions.first(), alert.preferredAction)
            session.dismiss()
        }

    private class UnattachedAlertHost : UIViewController(nibName = null, bundle = null) {
        var alert: UIAlertController? = null

        override fun presentViewController(
            viewControllerToPresent: UIViewController,
            animated: Boolean,
            completion: (() -> Unit)?,
        ) {
            alert = viewControllerToPresent as UIAlertController
            completion?.invoke()
        }
    }
}
