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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lokalapps.sdk.payment.model.GatewayStatusReport
import com.lokalapps.sdk.payment.model.PaymentGateway
import androidx.compose.ui.tooling.preview.Preview

@Composable
internal fun GatewayRunsSection(
    state: PaymentConsoleState,
    onEditGateway: (PaymentGateway) -> Unit,
) {
    ConsoleSection {
        SectionHeading(
            title = "Gateway runs",
            copy = "Buttons unlock only when the KMP registry reports that gateway as ready.",
        )
        Column(modifier = Modifier.padding(top = 14.dp)) {
            paymentDemos.forEach { demo ->
                GatewayRail(
                    demo = demo,
                    report = state.gatewayReport,
                    listenerReady = state.listenerReady,
                    paymentInFlight = state.paymentInFlight,
                    orderInput = state.paymentOrderInputs.getValue(demo.gateway),
                    modified = state.paymentOrderInputs.getValue(demo.gateway) != demo.sampleResponse,
                    onEdit = { onEditGateway(demo.gateway) },
                    onStart = { state.startPayment(demo) },
                )
            }
        }
    }
}

@Composable
private fun GatewayRail(
    demo: PaymentDemo,
    report: GatewayStatusReport?,
    listenerReady: Boolean,
    paymentInFlight: Boolean,
    orderInput: String,
    modified: Boolean,
    onEdit: () -> Unit,
    onStart: () -> Unit,
) {
    val status = gatewayUiStatus(report, demo.gateway)
    val enabled = listenerReady && status.tone == StatusTone.Ready && !paymentInFlight
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 18.dp),
    ) {
        HorizontalDivider(color = ConsoleColors.Line)
        Row(
            modifier = Modifier.padding(top = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .background(ConsoleColors.Navy, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = demo.mark,
                    color = ConsoleColors.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 11.dp),
            ) {
                Text(
                    text = demo.name,
                    color = ConsoleColors.Ink,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = demo.mode,
                    modifier = Modifier.padding(top = 2.dp),
                    color = ConsoleColors.Muted,
                    fontSize = 11.sp,
                )
            }
            StatusChip(status)
        }
        Text(
            text = demo.description,
            modifier = Modifier.padding(top = 12.dp),
            color = Color(0xFF344054),
            fontSize = 13.sp,
            lineHeight = 19.sp,
        )
        Text(
            text = status.detail,
            modifier = Modifier.padding(top = 6.dp),
            color = ConsoleColors.Muted,
            fontSize = 11.sp,
            lineHeight = 16.sp,
        )
        demo.warning?.let {
            Text(
                text = it,
                modifier = Modifier.padding(top = 8.dp),
                color = ConsoleColors.Red,
                fontSize = 11.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp)
                .background(Color(0xFFF1F4F9), RoundedCornerShape(10.dp))
                .padding(11.dp),
        ) {
            Text(
                text = "Payment input",
                color = ConsoleColors.Muted,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "${if (modified) "Modified" else "Default"} · ${paymentOrderPreview(orderInput)}",
                modifier = Modifier.padding(top = 4.dp),
                color = ConsoleColors.Ink,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(modifier = Modifier.weight(1f)) {
                ConsoleButton(
                    label = "Edit data",
                    enabled = true,
                    secondary = true,
                    onClick = onEdit,
                )
            }
            Box(modifier = Modifier.weight(1f)) {
                ConsoleButton(
                    label = demo.action,
                    enabled = enabled,
                    onClick = onStart,
                )
            }
        }
    }
}

@Composable
private fun StatusChip(status: GatewayUiStatus) {
    val background = when (status.tone) {
        StatusTone.Ready -> ConsoleColors.GreenSoft
        StatusTone.Unavailable -> ConsoleColors.RedSoft
        StatusTone.Unknown -> Color(0xFFEEF1F5)
    }
    val foreground = when (status.tone) {
        StatusTone.Ready -> ConsoleColors.Green
        StatusTone.Unavailable -> ConsoleColors.Red
        StatusTone.Unknown -> ConsoleColors.Muted
    }
    Surface(color = background, shape = RoundedCornerShape(99.dp)) {
        Text(
            text = status.label,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
            color = foreground,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Preview(widthDp = 420, heightDp = 650)
@Composable
private fun GatewayRailPreview() {
    val demo = paymentDemos.first()
    MaterialTheme {
        Surface(color = ConsoleColors.Paper) {
            Column(modifier = Modifier.padding(16.dp)) {
                GatewayRail(
                    demo = demo,
                    report = previewGatewayReport(),
                    listenerReady = true,
                    paymentInFlight = false,
                    orderInput = demo.sampleResponse,
                    modified = false,
                    onEdit = {},
                    onStart = {},
                )
            }
        }
    }
}
