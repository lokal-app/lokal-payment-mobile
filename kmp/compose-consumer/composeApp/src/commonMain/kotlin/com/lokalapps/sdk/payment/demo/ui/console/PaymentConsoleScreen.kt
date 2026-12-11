package com.lokalapps.sdk.payment.demo

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.tooling.preview.Preview

@Composable
internal fun PaymentConsoleScreen(
    state: PaymentConsoleState,
    onOpenTestData: () -> Unit,
    onEditGateway: (com.lokalapps.sdk.payment.model.PaymentGateway) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = ConsoleColors.Paper,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                PaymentConsoleHero(
                    readyCount = state.readyGatewayCount,
                    configuredCount = paymentDemos.size,
                    eventCount = state.events.size,
                )
                Column(
                    modifier = Modifier
                        .widthIn(max = 760.dp)
                        .fillMaxWidth()
                        .padding(bottom = 56.dp),
                ) {
                    RuntimeControlsSection(state)
                    TestDataSection(state.modifiedTestDataCount, onOpenTestData)
                    if (hasSystemBackPress) HostBackHandlerSection(state)
                    GatewayRunsSection(state, onEditGateway)
                    CurrentOperationSection(state)
                    InstalledUpiAppsSection(state)
                    SdkLogsSection(state)
                    NativeEventsSection(state)
                    PaymentConsoleFooter()
                }
            }
            ConsoleStatusBar()
        }
    }
}

@Composable
private fun PaymentConsoleHero(
    readyCount: Int,
    configuredCount: Int,
    eventCount: Int,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ConsoleColors.Navy)
            .statusBarsPadding()
            .padding(start = 24.dp, top = 24.dp, end = 24.dp, bottom = 28.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Lokal Payment SDK",
                color = Color(0xFFB9C8F5),
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Surface(
                color = Color(0xFF22345E),
                shape = RoundedCornerShape(99.dp),
            ) {
                Text(
                    text = platformLabel(),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    color = Color(0xFFE6ECFF),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        Text(
            text = "Payment rails\nconsole",
            modifier = Modifier
                .padding(top = 28.dp)
                .widthIn(max = 420.dp),
            color = ConsoleColors.White,
            fontSize = 38.sp,
            lineHeight = 42.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = (-1.2).sp,
        )
        Text(
            text = "One Compose Multiplatform surface for inspecting every selected KMP gateway, " +
                "launching its sample flow, and reading the native event contract.",
            modifier = Modifier
                .padding(top = 14.dp)
                .widthIn(max = 540.dp),
            color = Color(0xFFC9D3EA),
            fontSize = 15.sp,
            lineHeight = 23.sp,
        )
        Row(
            modifier = Modifier.padding(top = 26.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HeroMetric(readyCount.toString(), "ready now")
            MetricDivider()
            HeroMetric(configuredCount.toString(), "configured")
            MetricDivider()
            HeroMetric(eventCount.toString(), "events seen")
        }
    }
}

@Composable
private fun HeroMetric(value: String, label: String) {
    Column {
        Text(
            text = value,
            color = ConsoleColors.White,
            fontSize = 22.sp,
            fontWeight = FontWeight.ExtraBold,
        )
        Text(
            text = label,
            modifier = Modifier.padding(top = 2.dp),
            color = Color(0xFF93A4CB),
            fontSize = 12.sp,
        )
    }
}

@Composable
private fun MetricDivider() {
    Box(
        modifier = Modifier
            .padding(horizontal = 22.dp)
            .width(1.dp)
            .height(32.dp)
            .background(Color(0xFF34466D)),
    )
}

@Composable
private fun PaymentConsoleFooter() {
    Text(
        text = "Demo payloads are development fixtures. Validate every terminal result with your backend.",
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 30.dp, vertical = 24.dp),
        color = Color(0xFF7B8495),
        fontSize = 11.sp,
        lineHeight = 17.sp,
    )
}

@Preview(widthDp = 420, heightDp = 900)
@Composable
private fun PaymentConsoleScreenPreview() {
    MaterialTheme {
        PaymentConsoleScreen(
            state = rememberPaymentConsoleState(),
            onOpenTestData = {},
            onEditGateway = {},
        )
    }
}
