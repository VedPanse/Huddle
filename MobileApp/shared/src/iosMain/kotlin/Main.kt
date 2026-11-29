import androidx.compose.ui.window.ComposeUIViewController
import com.kotlinfoundation.koko.root.App
import platform.UIKit.UIViewController

/** Native SwiftUI host for the shared Huddle application. */
fun createHuddleViewController(): UIViewController = ComposeUIViewController { App() }
