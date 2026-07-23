package com.rdxindia.calltrack.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallMissed
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Call
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.rdxindia.calltrack.data.model.CallRecord
import com.rdxindia.calltrack.data.model.CallType
import com.rdxindia.calltrack.ui.theme.CallMissedAmber
import com.rdxindia.calltrack.ui.theme.CallReturnedGreen
import com.rdxindia.calltrack.ui.theme.CallUnreturnedRed
import com.rdxindia.calltrack.util.PhoneNumberNormalizer

/**
 * WHAT THIS FILE DOES
 * -------------------
 * One row in a call list, shared by the dashboard, the unreturned list, and the history
 * screen. Colour and icon encode the call type at a glance; unreturned missed calls are
 * the only rows that shout.
 *
 * HOW IT FITS
 * -----------
 * Used inside the LazyColumns of all three list screens.
 *
 * COMPOSE NOTE — `Modifier`
 * -------------------------
 * Compose has no XML attributes. Size, padding, click handling and so on are all applied
 * by chaining onto a Modifier, and ORDER MATTERS: `.padding().clickable()` makes only the
 * inner area clickable, while `.clickable().padding()` makes the padded area clickable
 * too. Accepting a `modifier` parameter with a default is the standard convention — it
 * lets the caller position this component without it knowing anything about its context.
 */
@Composable
fun CallRecordRow(
    record: CallRecord,
    modifier: Modifier = Modifier,
    // KOTLIN NOTE — a function type as a parameter: `() -> Unit` is a lambda taking
    // nothing and returning nothing (Java's Runnable). `= {}` makes it optional by
    // defaulting to "do nothing".
    onClick: () -> Unit = {}
) {
    ListItem(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        leadingContent = {
            Icon(
                imageVector = record.type.icon(),
                contentDescription = record.type.name,
                tint = record.statusColor(),
                modifier = Modifier.size(24.dp)
            )
        },
        headlineContent = {
            Text(
                // Prefer the cached contact name; fall back to the number, then to
                // "Private / withheld", so a row is never blank.
                text = record.cachedName
                    ?: PhoneNumberNormalizer.displayName(record.normalizedNumber, record.number),
                style = MaterialTheme.typography.bodyLarge
            )
        },
        supportingContent = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // When we showed a name above, put the number here so both are visible.
                if (record.cachedName != null) {
                    Text(
                        text = PhoneNumberNormalizer.displayName(record.normalizedNumber, record.number),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Text(
                    text = formatCallTime(record.timestamp),
                    style = MaterialTheme.typography.bodySmall
                )
                if (record.durationSec > 0) {
                    Text(
                        text = formatDuration(record.durationSec),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        trailingContent = {
            // Only unanswered inbound calls get a verdict badge — the returned/not
            // question is meaningless for the others, so showing nothing is correct.
            if (record.type.isUnansweredInbound()) {
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = if (record.returned) "Returned" else "Not returned",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (record.returned) CallReturnedGreen else CallUnreturnedRed
                    )
                    if (!record.returned) {
                        Text(
                            text = formatElapsed(record.timestamp),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
        }
    )
}

/**
 * KOTLIN NOTE — an extension function on an enum, declared privately in this file.
 * Keeps the icon mapping next to the UI that uses it instead of polluting the model.
 */
private fun CallType.icon(): ImageVector = when (this) {
    // AutoMirrored variants flip horizontally in right-to-left locales, which is what
    // you want for directional arrows. The plain Icons.Filled ones are deprecated.
    CallType.INCOMING -> Icons.AutoMirrored.Filled.CallReceived
    CallType.OUTGOING -> Icons.AutoMirrored.Filled.CallMade
    CallType.MISSED -> Icons.AutoMirrored.Filled.CallMissed
    CallType.REJECTED -> Icons.Filled.Block
    CallType.VOICEMAIL, CallType.BLOCKED, CallType.UNKNOWN -> Icons.Filled.Call
}

/**
 * Red only for the rows that represent an actual open problem: an unanswered inbound
 * call nobody has returned. If everything is coloured urgently, nothing is.
 */
@Composable
private fun CallRecord.statusColor(): Color = when {
    type.isUnansweredInbound() && !returned -> CallUnreturnedRed
    type.isUnansweredInbound() -> CallReturnedGreen
    type == CallType.MISSED -> CallMissedAmber
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}
