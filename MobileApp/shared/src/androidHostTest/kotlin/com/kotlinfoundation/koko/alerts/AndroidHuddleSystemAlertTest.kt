package com.kotlinfoundation.koko.alerts

import android.app.Activity
import android.app.AlertDialog
import android.app.Application
import android.os.Looper
import com.kotlinfoundation.koko.presentation.components.alerts.AndroidHuddleSystemAlertPresenter
import com.kotlinfoundation.koko.presentation.components.alerts.HuddleAlertResult
import com.kotlinfoundation.koko.presentation.components.alerts.HuddleSystemAlert
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Exercises actual platform dialog callbacks and cleanup, without requesting a device permission. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, manifest = Config.NONE, sdk = [32])
@OptIn(ExperimentalCoroutinesApi::class)
class AndroidHuddleSystemAlertTest {
    @Test
    fun primaryChoiceIsRetainedThroughTheNativeDismissCallback() =
        withActivity { activity ->
            val presenter = AndroidHuddleSystemAlertPresenter(activity)
            val result = async { presenter.present(request()) }
            runCurrent()
            val dialog = ShadowAlertDialog.getLatestAlertDialog()
            assertTrue(dialog.isShowing)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            runCurrent()
            assertEquals(HuddleAlertResult.PRIMARY, result.await())
            assertFalse(dialog.isShowing)
        }

    @Test
    fun systemBackCancellationReturnsTheSecondaryChoiceAndReleasesTheDialog() =
        withActivity { activity ->
            val presenter = AndroidHuddleSystemAlertPresenter(activity)
            val result = async { presenter.present(request()) }
            runCurrent()
            val dialog = ShadowAlertDialog.getLatestAlertDialog()
            dialog.cancel()
            // Dialog.cancel posts its listeners to the Android Handler, separately from coroutine work.
            shadowOf(Looper.getMainLooper()).idle()
            runCurrent()
            assertEquals(HuddleAlertResult.SECONDARY, result.await())
            assertFalse(dialog.isShowing)
        }

    @Test
    fun coroutineCancellationDismissesOnlyItsDialogAndALaterAlertStillWorks() =
        withActivity { activity ->
            val presenter = AndroidHuddleSystemAlertPresenter(activity)
            val cancelled = async { presenter.present(request()) }
            runCurrent()
            val first = ShadowAlertDialog.getLatestAlertDialog()
            cancelled.cancel()
            runCurrent()
            assertTrue(cancelled.isCancelled)
            assertFalse(first.isShowing)

            val next = async { presenter.present(request().copy(key = "next")) }
            runCurrent()
            val second = ShadowAlertDialog.getLatestAlertDialog()
            assertTrue(second.isShowing)
            presenter.close()
            runCurrent()
            assertEquals(HuddleAlertResult.SECONDARY, next.await())
            assertFalse(second.isShowing)
        }

    @Test
    fun anUnavailableActivityProducesNoPermissionAction() =
        withActivity {
            assertEquals(HuddleAlertResult.SECONDARY, AndroidHuddleSystemAlertPresenter(null).present(request()))
        }

    private fun withActivity(block: suspend TestScope.(Activity) -> Unit) =
        runTest {
            Dispatchers.setMain(StandardTestDispatcher(testScheduler))
            val controller = Robolectric.buildActivity(Activity::class.java).setup()
            try {
                block(controller.get())
            } finally {
                controller.pause().stop().destroy()
                Dispatchers.resetMain()
            }
        }

    private fun request() =
        HuddleSystemAlert(
            "bluetooth-access",
            "Allow Bluetooth for Huddle",
            "Allow Huddle to use Bluetooth in Settings.",
            "Open settings",
            "Not now",
        )
}
