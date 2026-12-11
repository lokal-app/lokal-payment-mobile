package com.lokalapps.sdk.payment.demo

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.tooling.preview.Preview

@Composable
internal fun TestDataListScreen(
    items: List<TestDataItem>,
    modifiedCount: Int,
    onBack: () -> Unit,
    onEdit: (String) -> Unit,
    onResetAll: () -> Unit,
) {
    Surface(modifier = Modifier.fillMaxSize(), color = ConsoleColors.Paper) {
        Box(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding(),
            ) {
                item(key = "header") {
                    TestDataHeader(
                        modifiedCount = modifiedCount,
                        onBack = onBack,
                        onResetAll = onResetAll,
                    )
                }
                listOf("SDK configuration", "Payment orders").forEachIndexed { index, group ->
                    item(key = group) {
                        TestDataGroup(
                            title = group,
                            items = items.filter { it.group == group },
                            onEdit = onEdit,
                            modifier = Modifier.padding(
                                start = 16.dp,
                                top = if (index == 0) 18.dp else 20.dp,
                                end = 16.dp,
                                bottom = if (index == 1) 24.dp else 0.dp,
                            ),
                        )
                    }
                }
            }
            ConsoleStatusBar()
        }
    }
}

@Composable
private fun TestDataGroup(
    title: String,
    items: List<TestDataItem>,
    onEdit: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Text(
            text = title,
            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
            color = ConsoleColors.Muted,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
        )
        Surface(
            color = ConsoleColors.White,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, ConsoleColors.Line),
        ) {
            Column {
                items.forEachIndexed { index, item ->
                    TestDataRow(item = item, onClick = { onEdit(item.key) })
                    if (index != items.lastIndex) HorizontalDivider(color = ConsoleColors.Line)
                }
            }
        }
    }
}

@Composable
private fun TestDataHeader(
    modifiedCount: Int,
    onBack: () -> Unit,
    onResetAll: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ConsoleColors.Navy)
            .statusBarsPadding()
            .padding(start = 18.dp, top = 6.dp, end = 18.dp, bottom = 24.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HeaderAction("‹ Console", onBack)
            HeaderAction("Reset all", onResetAll)
        }
        Text(
            text = "Test data",
            modifier = Modifier.padding(start = 4.dp, top = 18.dp),
            color = ConsoleColors.White,
            fontSize = 34.sp,
            lineHeight = 39.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = (-0.8).sp,
        )
        Text(
            text = "Manage every runtime fixture without changing the committed defaults.",
            modifier = Modifier.padding(start = 4.dp, top = 9.dp),
            color = Color(0xFFC9D3EA),
            fontSize = 14.sp,
            lineHeight = 21.sp,
        )
        Text(
            text = if (modifiedCount == 0) {
                "All inputs use defaults"
            } else {
                "$modifiedCount modified input${if (modifiedCount == 1) "" else "s"}"
            },
            modifier = Modifier.padding(start = 4.dp, top = 14.dp),
            color = Color(0xFF93A4CB),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun TestDataRow(
    item: TestDataItem,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = item.title,
                    modifier = Modifier.weight(1f),
                    color = ConsoleColors.Ink,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                )
                StateChip(item.modified)
            }
            Text(
                text = item.subtitle,
                modifier = Modifier.padding(top = 3.dp),
                color = ConsoleColors.Muted,
                fontSize = 11.sp,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = item.preview,
                    modifier = Modifier.weight(1f),
                    color = Color(0xFF344054),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = item.status.label,
                    modifier = Modifier.padding(start = 10.dp),
                    color = when (item.status.tone) {
                        StatusTone.Ready -> ConsoleColors.Green
                        StatusTone.Unavailable -> ConsoleColors.Red
                        StatusTone.Unknown -> ConsoleColors.Muted
                    },
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        Text(
            text = "›",
            modifier = Modifier.padding(start = 12.dp),
            color = ConsoleColors.Muted,
            fontSize = 26.sp,
        )
    }
}

@Preview(widthDp = 420, heightDp = 900)
@Composable
private fun TestDataListScreenPreview() {
    MaterialTheme {
        TestDataListScreen(
            items = previewTestDataItems(),
            modifiedCount = 1,
            onBack = {},
            onEdit = {},
            onResetAll = {},
        )
    }
}
