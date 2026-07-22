package com.rdxindia.calltrack.ui.settings

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.rdxindia.calltrack.ui.components.formatFullTimestamp

/**
 * WHAT THIS FILE DOES
 * -------------------
 * Two jobs:
 *   1. Capture the staff id, which is stamped onto every call record so the backend can
 *      say whose handset a call came from. Nothing else identifies the device.
 *   2. Ask Android to stop battery-optimising this app.
 *
 * WHY THE BATTERY PROMPT MATTERS
 * ------------------------------
 * Under Doze / App Standby the OS defers background work. A 15-minute periodic job can
 * silently stretch to hours on an idle phone, and on aggressive OEM builds (Xiaomi, Oppo,
 * Vivo, OnePlus…) a backgrounded app can be frozen outright. For an auditing tool that
 * is a correctness problem, not a performance one: calls go uncaptured and the audit is
 * wrong. Whitelisting is what makes the 15-minute cadence roughly real.
 *
 * HOW IT FITS
 * -----------
 * SettingsViewModel <-> SettingsStore (SharedPreferences), plus direct calls into
 * PowerManager for the whitelist state.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory)
) {
    val draftStaffId by viewModel.draftStaffId.collectAsStateWithLifecycle()
    val savedStaffId by viewModel.savedStaffId.collectAsStateWithLifecycle()
    val saved by viewModel.saved.collectAsStateWithLifecycle()
    val context = LocalContext.current

    /**
     * COMPOSE NOTE — `remember { mutableStateOf(...) }`
     * Local UI state that survives recomposition but not screen recreation. We re-read
     * the whitelist status after returning from the system dialog, so it has to be
     * state rather than a plain val — a plain val would never update.
     *
     * `by` again: write `isWhitelisted`, not `isWhitelisted.value`. Needs the
     * `getValue`/`setValue` imports above.
     */
    var isWhitelisted by remember { mutableStateOf(context.isIgnoringBatteryOptimizations()) }

    Scaffold(
        modifier = modifier,
        topBar = { TopAppBar(title = { Text("Settings") }) }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            // ---------------------------------------------------------- staff id
            Text("Staff identity", style = MaterialTheme.typography.titleMedium)
            Text(
                text = "This handset's registered mobile number. It identifies the phone " +
                    "to the server and is stamped on every call record. It must match " +
                    "the number this device was activated with, or syncing is refused.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 4.dp, bottom = 12.dp)
            )

            OutlinedTextField(
                value = draftStaffId,
                onValueChange = viewModel::onStaffIdChanged,
                label = { Text("Mobile number") },
                placeholder = { Text("e.g. 9876543210") },
                singleLine = true,
                // Phone keypad — this field only ever takes digits, and the server
                // matches it verbatim against user_device_binding.mobile_no.
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                modifier = Modifier.fillMaxWidth()
            )

            Button(
                onClick = viewModel::save,
                enabled = draftStaffId.isNotBlank() && draftStaffId != savedStaffId,
                modifier = Modifier.padding(top = 8.dp)
            ) {
                Text("Save")
            }

            if (saved) {
                Text(
                    // Saving back-fills records captured before an id existed, which is
                    // worth telling the user so the number change is not a surprise.
                    text = "Saved. Earlier records have been updated with this ID.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }

            // ------------------------------------------------- battery optimization
            Card(modifier = Modifier
                .fillMaxWidth()
                .padding(top = 24.dp)) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Background reliability", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = if (isWhitelisted) {
                            "Battery optimisation is OFF for this app. Background sync " +
                                "will run on schedule."
                        } else {
                            "Battery optimisation is ON. Android may delay or skip the " +
                                "15-minute sync, so calls can go uncaptured."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 4.dp, bottom = 12.dp)
                    )

                    if (!isWhitelisted) {
                        Button(onClick = {
                            context.startActivity(batteryOptimizationIntent(context))
                        }) {
                            Text("Allow background activity")
                        }
                    }

                    Button(
                        onClick = { isWhitelisted = context.isIgnoringBatteryOptimizations() },
                        modifier = Modifier.padding(top = 8.dp)
                    ) {
                        // The system dialog gives us no result callback, so the user
                        // re-checks manually. A lifecycle observer could automate this.
                        // TODO: Refresh this on ON_RESUME instead of with a button.
                        Text("Re-check status")
                    }
                }
            }

            // ------------------------------------------------------------ sync info
            Text(
                text = "Last backend sync: " + viewModel.lastSyncAt().let { at ->
                    if (at == 0L) "never (Firebase not configured yet)"
                    else formatFullTimestamp(at)
                },
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 24.dp)
            )

            // TODO: Add here as the tool matures —
            //  - a manual "export CSV" button for disputes,
            //  - the match window (currently fixed at 24h in CallMatcher),
            //  - a data-retention setting (see the TODO in CallRecordDao).
        }
    }
}

/** True when Android has already exempted us from Doze. */
private fun Context.isIgnoringBatteryOptimizations(): Boolean {
    val powerManager = ContextCompat.getSystemService(this, PowerManager::class.java)
    // `?: return false` — treat "no PowerManager" as not whitelisted rather than crashing.
    return powerManager?.isIgnoringBatteryOptimizations(packageName) ?: false
}

/**
 * Intent for the whitelist prompt.
 *
 * ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS shows a single confirmation dialog, but it
 * needs the REQUEST_IGNORE_BATTERY_OPTIMIZATIONS permission in the manifest and is one of
 * the things Google rejects Play Store apps for. This app ships as an internal signed
 * APK, so that policy does not apply — but if that ever changes, swap to
 * ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS, which just opens the settings list and
 * requires nothing.
 *
 * KOTLIN NOTE — `apply { }`: runs the block with the new Intent as `this` and returns the
 * Intent, so the whole thing stays a single expression.
 */
@SuppressLint("BatteryLife") // deliberate: see the note above about internal distribution
private fun batteryOptimizationIntent(context: Context): Intent =
    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
        data = Uri.parse("package:${context.packageName}")
    }
