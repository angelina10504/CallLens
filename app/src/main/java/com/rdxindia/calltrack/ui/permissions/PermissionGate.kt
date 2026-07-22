package com.rdxindia.calltrack.ui.permissions

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.rdxindia.calltrack.phone.CallStateMonitor
import com.rdxindia.calltrack.sync.CallSyncWorker

/**
 * WHAT THIS FILE DOES
 * -------------------
 * The first-launch permission flow. The app cannot do anything at all without
 * READ_CALL_LOG, so rather than letting every screen render empty, this gate stands in
 * front of the whole UI and only lets [content] through once permission exists.
 *
 * It also starts and stops [CallStateMonitor], since that is the moment real-time
 * detection becomes both legal and useful.
 *
 * ABOUT THESE PERMISSIONS
 * -----------------------
 * READ_CALL_LOG is in Google's restricted-permissions list: a Play Store app needs a
 * declared exception to use it. This build ships as an internally signed APK, so the
 * policy does not apply — but the *runtime* grant is still required by the OS, and the
 * user can revoke it at any time.
 *
 * TODO: Add a short written notice for staff explaining what is collected and why.
 *  This reads every number they call and are called by — an internal tool still owes
 *  people that, and it may be a legal requirement depending on the jurisdiction.
 *
 * COMPOSE NOTE — `rememberLauncherForActivityResult`
 * --------------------------------------------------
 * The Compose replacement for `onRequestPermissionsResult`. You get a launcher object,
 * call `launcher.launch(...)`, and the result arrives in the callback you registered —
 * no request codes, no overridden Activity methods.
 */
@Composable
fun PermissionGate(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current

    var granted by remember { mutableStateOf(context.hasRequiredPermissions()) }
    // Distinguishes "not asked yet" from "asked and refused" — only the second case
    // should point the user at system settings.
    var deniedOnce by remember { mutableStateOf(false) }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        // READ_CALL_LOG is the one that actually gates the product. READ_PHONE_STATE only
        // buys real-time detection, so we do not block the whole app on it.
        granted = results[Manifest.permission.READ_CALL_LOG] == true
        deniedOnce = !granted
    }

    if (granted) {
        // Permission exists — start real-time monitoring and pull anything the app
        // missed while it was closed.
        RealtimeMonitoringEffect()
        content()
        return
    }

    PermissionRequestScreen(
        modifier = modifier,
        deniedOnce = deniedOnce,
        onRequest = { launcher.launch(REQUIRED_PERMISSIONS) },
        onOpenSettings = { context.startActivity(appSettingsIntent(context)) }
    )
}

/**
 * Runs [CallStateMonitor] for as long as this Composable is on screen.
 *
 * COMPOSE NOTE — `DisposableEffect`
 * ---------------------------------
 * For side effects that need cleaning up. The block runs when the Composable enters the
 * tree; `onDispose` runs when it leaves. `Unit` as the key means "run once, never
 * restart". This is the correct place for register/unregister pairs — a registered
 * telephony callback holds a reference to the Context, so failing to unregister leaks it.
 *
 * NOTE: monitoring only lasts as long as this process. See the TODO in CallStateMonitor
 * about a foreground service; the periodic worker is the real safety net.
 */
@Composable
private fun RealtimeMonitoringEffect() {
    val context = LocalContext.current

    DisposableEffect(Unit) {
        val monitor = CallStateMonitor(context.applicationContext)
        monitor.start()

        // Catch up on everything that happened while the app was closed.
        CallSyncWorker.syncNow(context)

        onDispose { monitor.stop() }
    }
}

@Composable
private fun PermissionRequestScreen(
    deniedOnce: Boolean,
    onRequest: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Call log access needed",
            style = MaterialTheme.typography.headlineSmall
        )
        Text(
            text = "This app reads this phone's call log so the office can prove which " +
                "calls came in, which were missed, and whether they were returned. " +
                "It cannot work without that access.",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(top = 12.dp, bottom = 24.dp)
        )

        Button(onClick = onRequest) {
            Text(if (deniedOnce) "Try again" else "Grant access")
        }

        if (deniedOnce) {
            Text(
                // After a second refusal Android stops showing the dialog at all, and
                // `launch()` returns instantly with a denial. Settings is the only route
                // left, so say so rather than leaving the user tapping a dead button.
                text = "If no dialog appears, the permission has been permanently denied " +
                    "and must be enabled in system settings.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 16.dp)
            )
            TextButton(onClick = onOpenSettings) {
                Text("Open app settings")
            }
        }
    }
}

/**
 * KOTLIN NOTE — top-level `private val` in an array type. `arrayOf` produces a Java
 * array, which is what the permission launcher API expects (as opposed to `listOf`,
 * which produces a Kotlin List).
 */
private val REQUIRED_PERMISSIONS = arrayOf(
    Manifest.permission.READ_CALL_LOG,
    // Needed by CallStateMonitor for real-time detection. Not strictly required for the
    // app to function — the periodic worker covers capture on its own.
    Manifest.permission.READ_PHONE_STATE
)

private fun Context.hasRequiredPermissions(): Boolean =
    ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CALL_LOG) ==
        PackageManager.PERMISSION_GRANTED

/** Deep link to this app's entry in system settings, for the permanently-denied case. */
private fun appSettingsIntent(context: Context): Intent =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.fromParts("package", context.packageName, null)
    }
