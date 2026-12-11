package com.lokalapps.sdk.payment.demo

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun RuntimeControlsSection(state: PaymentConsoleState) {
    ConsoleSection {
        SectionHeading(
            title = "Runtime controls",
            copy = "Prepare the host before opening a payment flow.",
            trailing = if (state.isRefreshing) {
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
        Column(
            modifier = Modifier.padding(top = 16.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            ConsoleButton(
                label = "Refresh status",
                enabled = !state.isRefreshing,
                secondary = true,
                onClick = state::refreshGatewayStatus,
            )
            ConsoleButton(
                label = "Configure Juspay",
                enabled = JUSPAY_INCLUDED && state.juspayState != JuspayState.Configuring,
                secondary = true,
                onClick = state::configureJuspay,
            )
            ConsoleButton(
                label = "Scan UPI apps",
                enabled = state.upiAppsState != LoadState.Loading,
                secondary = true,
                onClick = state::scanUpiApps,
            )
        }
        JuspayNotice(state = state.juspayState, message = state.juspayMessage)
        RawResponsePanel(
            method = "JuspaySdk.configure()",
            request = state.juspayLastRequest,
            value = state.juspayResult,
            error = state.juspayCallError,
            loading = state.juspayCallState == LoadState.Loading,
            resolved = state.juspayCallState == LoadState.Loaded,
            emptyMessage = "Run “Configure Juspay” to inspect the returned result.",
        )
        state.gatewayStatusError?.let {
            InlineError("Gateway status failed: $it")
        }
        RawResponsePanel(
            method = "LokalPaymentSdk.gatewayStatus()",
            value = state.gatewayReport?.toDemoJson(),
            error = state.gatewayStatusError,
            loading = state.isRefreshing,
            emptyMessage = "Run “Refresh status” to inspect the complete SDK value.",
        )
    }
}

@Composable
internal fun TestDataSection(
    modifiedCount: Int,
    onOpen: () -> Unit,
) {
    ConsoleSection {
        SectionHeading(
            title = "Test data",
            copy = "Edit SDK configuration and every payment fixture in a focused workspace.",
            trailing = {
                Surface(color = ConsoleColors.BlueSoft, shape = RoundedCornerShape(99.dp)) {
                    Text(
                        text = if (modifiedCount == 0) "Defaults" else "$modifiedCount modified",
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                        color = ConsoleColors.Blue,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            },
        )
        Spacer(modifier = Modifier.height(14.dp))
        ConsoleButton(
            label = "Manage test data",
            enabled = true,
            secondary = true,
            onClick = onOpen,
        )
    }
}

@Composable
internal fun HostBackHandlerSection(state: PaymentConsoleState) {
    PlatformBackHandler(enabled = state.hostConsumesBack, onBack = state::onHostConsumedBackPress)
    ConsoleSection {
        SectionHeading(
            title = "Host back handler",
            copy = "Registers a BackHandler that consumes every back press, like a host app with its own " +
                "back handling. A gateway's own screen should still get the press while a payment is open.",
            trailing = {
                Switch(
                    checked = state.hostConsumesBack,
                    onCheckedChange = { state.hostConsumesBack = it },
                )
            },
        )
        EmptyCopy("Back presses consumed by the host: ${state.hostBackPressCount}")
    }
}

@Composable
private fun JuspayNotice(state: JuspayState, message: String) {
    val accent = when (state) {
        JuspayState.Ready -> ConsoleColors.Green
        JuspayState.Failed -> ConsoleColors.Red
        else -> ConsoleColors.Amber
    }
    val background = when (state) {
        JuspayState.Ready -> ConsoleColors.GreenSoft
        JuspayState.Failed -> ConsoleColors.RedSoft
        else -> ConsoleColors.AmberSoft
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 14.dp)
            .background(background),
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(76.dp)
                .background(accent),
        )
        Column(modifier = Modifier.padding(13.dp)) {
            Text(
                text = "Juspay initialization · ${state.label}",
                color = ConsoleColors.Ink,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = message,
                modifier = Modifier.padding(top = 4.dp),
                color = Color(0xFF475467),
                fontSize = 12.sp,
                lineHeight = 18.sp,
            )
        }
    }
}

