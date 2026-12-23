package com.lokalapps.sdk.payment.demo

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lokalapps.sdk.payment.model.LokalPaymentEvent
import com.lokalapps.sdk.payment.upi.UpiApp
import com.lokalapps.sdk.payment.upi.loadIconPng
import org.jetbrains.compose.resources.decodeToImageBitmap

@Composable
internal fun CurrentOperationSection(state: PaymentConsoleState) {
    ConsoleSection {
        SectionHeading(
            title = "Current operation",
            copy = "The terminal result is correlated by operation ID.",
        )
        OperationPanel(
            operation = state.operation,
            latestTerminalEvent = state.latestTerminalEvent,
        )
    }
}

@Composable
private fun OperationPanel(
    operation: CurrentOperation?,
    latestTerminalEvent: LokalPaymentEvent?,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 14.dp),
        color = Color(0xFFF1F4F9),
        shape = RoundedCornerShape(12.dp),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            if (operation == null) {
                Text(
                    text = "Choose a ready gateway to start a test operation.",
                    color = ConsoleColors.Muted,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = operation.gateway,
                        modifier = Modifier.weight(1f),
                        color = ConsoleColors.Ink,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = operation.state,
                        color = ConsoleColors.Blue,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                RawResponsePanel(
                    method = "LokalPaymentSdk.pay()",
                    request = operation.request,
                    value = operation.id?.let(::jsonString),
                    error = operation.error,
                    loading = operation.state == "starting",
                    resolved = operation.id != null,
                    emptyMessage = "The SDK has not returned an operation ID.",
                )
                if (latestTerminalEvent != null) {
                    RawResponsePanel(
                        method = "Latest terminal event",
                        value = latestTerminalEvent.toDemoJson(),
                        defaultExpanded = true,
                        emptyMessage = "No terminal event received yet.",
                    )
                } else {
                    Text(
                        text = if (operation.state == "failed_to_start") {
                            "No payment event: the SDK call failed before an operation started."
                        } else {
                            "Waiting for a terminal native event."
                        },
                        modifier = Modifier.padding(top = 12.dp),
                        color = ConsoleColors.Muted,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                    )
                }
            }
        }
    }
}

@Composable
internal fun InstalledUpiAppsSection(state: PaymentConsoleState) {
    ConsoleSection {
        SectionHeading(
            title = "Installed UPI apps",
            copy = "Native discovery from the current device.",
            trailing = if (state.upiAppsState == LoadState.Loading) {
                {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = ConsoleColors.Blue,
                        strokeWidth = 2.dp,
                    )
                }
            } else {
                null
            },
        )
        when (state.upiAppsState) {
            LoadState.Idle -> EmptyCopy("Run “Scan UPI apps” to inspect this device.")
            LoadState.Loading -> Unit
            LoadState.Failed -> InlineError(state.upiAppsError ?: "UPI app discovery failed.")
            LoadState.Loaded -> if (state.upiApps.isEmpty()) {
                EmptyCopy("No UPI apps were detected.")
            } else {
                state.upiApps.forEach { UpiAppRow(it) }
            }
        }
        RawResponsePanel(
            method = "LokalPaymentSdk.installedUpiApps()",
            value = state.upiApps.takeIf { state.upiAppsState == LoadState.Loaded }?.toDemoJson(),
            error = state.upiAppsError,
            loading = state.upiAppsState == LoadState.Loading,
            emptyMessage = "Run “Scan UPI apps” to inspect the complete SDK array.",
        )
    }
}

@Composable
private fun UpiAppRow(app: UpiApp) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            UpiAppIcon(
                app = app,
                modifier = Modifier.size(40.dp).clip(RoundedCornerShape(9.dp)),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = app.displayName,
                    color = ConsoleColors.Ink,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                )
                SelectionContainer {
                    Text(
                        text = "${app.packageName ?: "no package"} · ${app.urlScheme ?: "no URL scheme"}" +
                            " · ${app.supports.joinToString(" + ") { it.host }}",
                        modifier = Modifier.padding(top = 3.dp),
                        color = ConsoleColors.Muted,
                        fontSize = 11.sp,
                    )
                }
            }
        }
        HorizontalDivider(color = ConsoleColors.Line)
    }
}

/**
 * The icon beside a UPI app, from the SDK's `UpiApp.loadIconPng()`: the app's own launcher icon on
 * Android. Where the SDK has none to give, which is every app on iOS, it is [UpiAppMonogram].
 */
@Composable
private fun UpiAppIcon(app: UpiApp, modifier: Modifier) {
    val icon = remember(app.packageName) {
        runCatching { app.loadIconPng()?.decodeToImageBitmap() }.getOrNull()
    }
    if (icon != null) {
        Image(bitmap = icon, contentDescription = null, modifier = modifier)
    } else {
        UpiAppMonogram(app, modifier)
    }
}

/** The first letter of the app's name on a tile: what stands in where there is no icon to show. */
@Composable
private fun UpiAppMonogram(app: UpiApp, modifier: Modifier) {
    Box(
        modifier = modifier.background(ConsoleColors.BlueSoft),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = app.displayName.firstCharacter().uppercase(),
            color = ConsoleColors.Blue,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
internal fun SdkLogsSection(state: PaymentConsoleState) {
    ConsoleSection(background = Color(0xFFFBFCFE)) {
        SectionHeading(
            title = "KMP SDK logs",
            copy = "The CMP consumer implements LokalLogger; newest first, retaining 30 entries.",
            clearVisible = state.sdkLogs.isNotEmpty(),
            onClear = state::clearLogs,
        )
        if (state.sdkLogs.isEmpty()) {
            EmptyCopy("Logger installed; no KMP SDK messages received yet.")
        } else {
            state.sdkLogs.asReversed().forEach { log -> LogRow(log) }
        }
    }
}

@Composable
internal fun NativeEventsSection(state: PaymentConsoleState) {
    ConsoleSection(background = Color(0xFFFBFCFE)) {
        SectionHeading(
            title = "Native event stream",
            copy = "Newest first; retaining the latest 30 events.",
            clearVisible = state.events.isNotEmpty(),
            onClear = state::clearEvents,
        )
        if (state.events.isEmpty()) {
            EmptyCopy("Listener ${if (state.listenerReady) "ready" else "starting"}; no payment events received yet.")
        } else {
            state.events.asReversed().forEach { event -> EventRow(event) }
        }
    }
}

@Composable
private fun LogRow(log: DemoLog) {
    StreamRow(
        type = log.level,
        gateway = log.tag,
        operationId = log.receivedAt,
        summary = log.message,
        rawMethod = "Log details",
        rawPayload = log.detail,
    )
}

@Composable
private fun EventRow(event: LokalPaymentEvent) {
    StreamRow(
        type = event.event.eventLabel(),
        gateway = event.gateway.code,
        operationId = event.operationId,
        rawMethod = "Event payload",
        rawPayload = event.toDemoJson(),
    )
}

@Composable
private fun StreamRow(
    type: String,
    gateway: String,
    operationId: String,
    summary: String? = null,
    rawMethod: String,
    rawPayload: String?,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 14.dp),
    ) {
        HorizontalDivider(color = ConsoleColors.Line)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = type,
                color = ConsoleColors.Ink,
                fontSize = 13.sp,
                fontWeight = FontWeight.ExtraBold,
            )
            Text(
                text = gateway,
                modifier = Modifier
                    .padding(start = 12.dp)
                    .widthIn(max = 150.dp),
                color = ConsoleColors.Blue,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        SelectionContainer {
            Text(
                text = operationId,
                modifier = Modifier.padding(top = 4.dp),
                color = ConsoleColors.Muted,
                fontFamily = FontFamily.Monospace,
                fontSize = 9.sp,
            )
        }
        summary?.let {
            SelectionContainer {
                Text(
                    text = it,
                    modifier = Modifier.padding(top = 8.dp),
                    color = Color(0xFF344054),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    lineHeight = 15.sp,
                )
            }
        }
        rawPayload?.let {
            RawResponsePanel(
                method = rawMethod,
                value = it,
                emptyMessage = "No structured payload.",
            )
        }
    }
}

/**
 * The first character of a name, whole: one that takes two UTF-16 units, as an emoji does, comes
 * as both, where `take(1)` would cut it in half. Empty for an empty name.
 */
private fun String.firstCharacter(): String {
    val isPair = length > 1 && this[0].isHighSurrogate() && this[1].isLowSurrogate()
    return take(if (isPair) 2 else 1)
}
