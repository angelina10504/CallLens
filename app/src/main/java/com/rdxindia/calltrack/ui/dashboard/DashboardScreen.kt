package com.rdxindia.calltrack.ui.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.rdxindia.calltrack.data.model.CallAuditSummary
import com.rdxindia.calltrack.ui.components.CallRecordRow
import com.rdxindia.calltrack.ui.theme.CallReturnedGreen
import com.rdxindia.calltrack.ui.theme.CallUnreturnedRed

/**
 * WHAT THIS FILE DOES
 * -------------------
 * The landing screen: how many calls came in, how many went unanswered, and how many of
 * those are still not returned — plus the most recent calls underneath.
 *
 * HOW IT FITS
 * -----------
 * DashboardViewModel -> this screen. Tapping a row opens the per-number history.
 *
 * COMPOSE NOTE — `collectAsStateWithLifecycle()`
 * ----------------------------------------------
 * Subscribes to a StateFlow and turns it into Compose state, so the UI redraws whenever
 * the value changes. The "WithLifecycle" part means it stops collecting when the screen
 * goes into the background — the plain `collectAsState()` keeps working off-screen and
 * wastes battery. Prefer this one.
 *
 * `by` (delegation) means `summary` reads as the value itself rather than a wrapper —
 * without it you would write `summary.value` everywhere. It needs the
 * `import androidx.compose.runtime.getValue` above, which is easy to forget.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    onCallClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: DashboardViewModel = viewModel(factory = DashboardViewModel.Factory)
) {
    val summary by viewModel.summary.collectAsStateWithLifecycle()
    val recentCalls by viewModel.recentCalls.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val staffIdMissing by viewModel.staffIdMissing.collectAsStateWithLifecycle()

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text("Call audit") },
                actions = {
                    IconButton(onClick = viewModel::refresh, enabled = !isRefreshing) {
                        if (isRefreshing) {
                            CircularProgressIndicator(modifier = Modifier.padding(4.dp))
                        } else {
                            // KOTLIN NOTE — `viewModel::refresh` is a method reference,
                            // the same idea as Java's `viewModel::refresh`. It is
                            // shorthand for `{ viewModel.refresh() }`.
                            Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            // innerPadding keeps content clear of the app bar. Dropping it is the
            // classic Compose bug where the first row hides behind the toolbar.
            modifier = Modifier.padding(innerPadding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp)
        ) {
            if (staffIdMissing) {
                item { StaffIdMissingBanner() }
            }

            item { SummaryCards(summary) }

            item {
                Text(
                    text = "Recent calls",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp)
                )
                HorizontalDivider()
            }

            if (recentCalls.isEmpty()) {
                item {
                    Text(
                        text = "No calls captured yet. Pull the refresh button above, or " +
                            "wait for the next background sync.",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }

            // LazyColumn's `items` is the efficient equivalent of a RecyclerView adapter:
            // only visible rows are composed. `key` lets Compose track a row across list
            // changes instead of rebuilding everything.
            items(items = recentCalls, key = { it.id }) { record ->
                CallRecordRow(
                    record = record,
                    onClick = {
                        // Only numbers we could normalize can be looked up, because the
                        // history query keys on the normalized form.
                        record.normalizedNumber?.let(onCallClick)
                    }
                )
            }
        }
    }
}

/**
 * Shown when no staff ID is set. Without one, nothing can be uploaded — the server keys
 * every row on (staff_id, call_log_id) — so calls would pile up locally forever with no
 * visible sign anything was wrong. This banner is that sign.
 */
@Composable
private fun StaffIdMissingBanner(modifier: Modifier = Modifier) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Staff ID not set",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            Text(
                text = "Calls are still being recorded on this phone, but nothing can be " +
                    "sent to the office until this handset has a staff ID. Set it in " +
                    "Settings — everything queued so far will upload straight after.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}

/** The four headline counters. */
@Composable
private fun SummaryCards(summary: CallAuditSummary, modifier: Modifier = Modifier) {
    Column(modifier = modifier.padding(16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatCard(
                label = "Unreturned",
                value = summary.unreturned.toString(),
                // The number the office actually acts on, so it is the loud one — but
                // only when it is non-zero.
                accent = if (summary.unreturned > 0) CallUnreturnedRed else CallReturnedGreen,
                modifier = Modifier.weight(1f)
            )
            StatCard(
                label = "Unanswered",
                value = summary.unanswered.toString(),
                modifier = Modifier.weight(1f)
            )
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(top = 12.dp)
        ) {
            StatCard(
                label = "Incoming",
                value = summary.incoming.toString(),
                modifier = Modifier.weight(1f)
            )
            StatCard(
                label = "Outgoing",
                value = summary.outgoing.toString(),
                modifier = Modifier.weight(1f)
            )
        }

        if (summary.unanswered > 0) {
            Text(
                // `%.0f%%` — the doubled %% prints a literal percent sign.
                text = "Return rate: ${(summary.returnRate * 100).toInt()}% " +
                    "(${summary.returned} of ${summary.unanswered})",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 12.dp)
            )
        }
    }
}

@Composable
private fun StatCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    // `Color? = null` — nullable so "no accent" is distinct from "some default colour",
    // and the theme colour can be resolved inside the Composable where it is available.
    accent: Color? = null
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            horizontalAlignment = Alignment.Start
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = accent ?: MaterialTheme.colorScheme.onSurface
            )
            Text(text = label, style = MaterialTheme.typography.labelMedium)
        }
    }
}
