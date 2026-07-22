package com.rdxindia.calltrack.ui.unreturned

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.rdxindia.calltrack.ui.components.CallRecordRow

/**
 * WHAT THIS FILE DOES
 * -------------------
 * The screen the app exists for: every inbound call nobody answered and nobody has rung
 * back. This is the list a supervisor works through.
 *
 * Each row offers a one-tap dial-out, because the natural next action after seeing an
 * unreturned call is to return it. Once that call completes, CallStateMonitor triggers a
 * sync, CallMatcher pairs it with the missed call, and the row disappears from this list
 * by itself.
 *
 * HOW IT FITS
 * -----------
 * UnreturnedViewModel (Room query `returned = 0`) -> this screen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UnreturnedScreen(
    onCallClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: UnreturnedViewModel = viewModel(factory = UnreturnedViewModel.Factory)
) {
    val calls by viewModel.unreturnedCalls.collectAsStateWithLifecycle()
    val context = LocalContext.current

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Not returned")
                        Text(
                            text = "${calls.size} open",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        if (calls.isEmpty()) {
            EmptyState(modifier = Modifier.padding(innerPadding))
            // KOTLIN NOTE — `return@Scaffold` is a "labelled return": it returns from
            // this lambda, not from UnreturnedScreen. A bare `return` is not allowed
            // inside a lambda for exactly this ambiguity.
            return@Scaffold
        }

        LazyColumn(modifier = Modifier.padding(innerPadding)) {
            items(items = calls, key = { it.id }) { record ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CallRecordRow(
                        record = record,
                        // `weight(1f)` makes the row take all the space the dial button
                        // does not — the Compose equivalent of layout_weight in XML.
                        modifier = Modifier.weight(1f),
                        onClick = { record.normalizedNumber?.let(onCallClick) }
                    )
                    // Dial action lives beside the row rather than inside CallRecordRow,
                    // because the other two screens show the same row without it.
                    record.normalizedNumber?.let { number ->
                        IconButton(onClick = { context.startActivity(dialIntent(number)) }) {
                            Icon(Icons.Filled.Call, contentDescription = "Call $number")
                        }
                    }
                }
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun EmptyState(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Nothing outstanding",
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center
        )
        Text(
            text = "Every missed call has been returned within the 24-hour window.",
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp)
        )
    }
}

/**
 * Opens the dialer with the number pre-filled.
 *
 * ACTION_DIAL, not ACTION_CALL, on purpose: DIAL needs no permission and lets the user
 * confirm, whereas CALL requires the CALL_PHONE permission and places the call
 * immediately. For an auditing tool, an accidental auto-dial to a client is a worse
 * failure than one extra tap.
 */
private fun dialIntent(number: String): Intent =
    Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number"))
