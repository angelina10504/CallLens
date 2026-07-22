package com.rdxindia.calltrack

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.rdxindia.calltrack.ui.navigation.CallTrackNavHost
import com.rdxindia.calltrack.ui.permissions.PermissionGate
import com.rdxindia.calltrack.ui.theme.CallTrackTheme

/**
 * WHAT THIS FILE DOES
 * -------------------
 * The app's only Activity. In a Compose app the Activity is a thin shell: it hosts the
 * Composable tree and does nothing else. There are no Fragments, no XML layouts, and no
 * findViewById.
 *
 * THE WHOLE UI IN FOUR LINES
 * --------------------------
 *   CallTrackTheme    — Material 3 colours and typography for everything inside
 *     PermissionGate  — blocks until READ_CALL_LOG is granted; starts CallStateMonitor
 *       CallTrackNavHost — bottom bar + the four screens
 *
 * KOTLIN NOTE — `ComponentActivity`, not `AppCompatActivity`. AppCompat exists to
 * back-port Material *View* widgets; a pure Compose app needs none of that, so the
 * lighter base class is the right one.
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Draws behind the status and navigation bars. Compose's Scaffold handles the
        // resulting insets, which is why the screens ask for `innerPadding`.
        enableEdgeToEdge()

        // KOTLIN NOTE — `setContent { }` takes a lambda as its last (only) argument, so
        // it can be written outside the parentheses. That trailing-lambda syntax is why
        // so much Compose and Gradle Kotlin code looks like it has custom keywords.
        setContent {
            CallTrackTheme {
                PermissionGate {
                    CallTrackNavHost()
                }
            }
        }
    }
}
