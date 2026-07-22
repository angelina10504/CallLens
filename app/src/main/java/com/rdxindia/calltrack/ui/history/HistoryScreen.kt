package com.rdxindia.calltrack.ui.history

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.rdxindia.calltrack.data.model.CallType
import com.rdxindia.calltrack.ui.components.CallRecordRow
import com.rdxindia.calltrack.ui.components.formatFullTimestamp

/**
 * WHAT THIS FILE DOES
 * -------------------
 * Every call to and from one number, newest first — the evidence view. When a client
 * says "I rang three times and nobody called back", this screen either confirms it or
 * shows the callback that did happen, with exact timestamps.
 *
 * HOW IT FITS
 * -----------
 * Reached from a row tap on the dashboard or the unreturned list.
 * HistoryViewModel reads the number out of the navigation arguments.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: HistoryViewModel = viewModel(factory = HistoryViewModel.Factory)
) {
    val calls by viewModel.calls.collectAsStateWithLifecycle()

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(viewModel.normalizedNumber ?: "Unknown number")
                        Text(
                            text = "${calls.size} call(s) on record",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        // AutoMirrored icons flip automatically in right-to-left locales.
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(modifier = Modifier.padding(innerPadding)) {
            if (calls.isEmpty()) {
                item {
                    Text(
                        text = "No calls recorded for this number.",
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }

            items(items = calls, key = { it.id }) { record ->
                CallRecordRow(record = record)

                // On the detail screen exactness beats brevity — this is the line
                // someone quotes back to a client, so it shows the full timestamp
                // rather than the list view's "14:02".
                Text(
                    text = buildString {
                        append(formatFullTimestamp(record.timestamp))
                        record.simSubscriptionId?.let { append("  ·  SIM $it") }
                        if (record.type == CallType.OUTGOING && record.durationSec == 0L) {
                            // Worth calling out: the staff member did dial back, but the
                            // client did not pick up. Without this note the row looks
                            // like a successful callback.
                            append("  ·  no answer")
                        }
                    },
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(start = 72.dp, bottom = 8.dp)
                )
                HorizontalDivider()
            }
        }
    }
}
