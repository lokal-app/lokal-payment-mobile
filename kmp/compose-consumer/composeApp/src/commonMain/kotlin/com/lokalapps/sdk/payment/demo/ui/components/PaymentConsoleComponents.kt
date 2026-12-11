package com.lokalapps.sdk.payment.demo

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.tooling.preview.Preview

@Composable
internal fun ConsoleSection(
    background: Color = ConsoleColors.White,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(top = 16.dp),
        color = background,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, ConsoleColors.Line),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            content = content,
        )
    }
}

@Composable
internal fun SectionHeading(
    title: String,
    copy: String,
    trailing: (@Composable () -> Unit)? = null,
    clearVisible: Boolean = false,
    onClear: () -> Unit = {},
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = ConsoleColors.Ink,
                fontSize = 20.sp,
                lineHeight = 25.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.35).sp,
            )
            Text(
                text = copy,
                modifier = Modifier.padding(top = 4.dp),
                color = ConsoleColors.Muted,
                fontSize = 13.sp,
                lineHeight = 19.sp,
            )
        }
        when {
            trailing != null -> trailing()
            clearVisible -> TextButton(onClick = onClear) {
                Text(
                    text = "Clear",
                    color = ConsoleColors.Blue,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
internal fun ConsoleButton(
    label: String,
    enabled: Boolean,
    secondary: Boolean = false,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(11.dp)
    if (secondary) {
        OutlinedButton(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp),
            shape = shape,
            border = BorderStroke(1.dp, if (enabled) Color(0xFFB9C7EA) else Color(0xFFE3E7ED)),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = ConsoleColors.BlueSoft,
                contentColor = Color(0xFF274786),
                disabledContainerColor = Color(0xFFEEF1F5),
                disabledContentColor = Color(0xFF98A2B3),
            ),
        ) {
            Text(label, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
    } else {
        Button(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp),
            shape = shape,
            colors = ButtonDefaults.buttonColors(
                containerColor = ConsoleColors.Blue,
                contentColor = ConsoleColors.White,
                disabledContainerColor = Color(0xFFEEF1F5),
                disabledContentColor = Color(0xFF98A2B3),
            ),
        ) {
            Text(label, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
internal fun EmptyCopy(message: String) {
    Text(
        text = message,
        modifier = Modifier.padding(top = 12.dp),
        color = ConsoleColors.Muted,
        fontSize = 13.sp,
        lineHeight = 19.sp,
    )
}

@Composable
internal fun InlineError(message: String) {
    Text(
        text = message,
        modifier = Modifier.padding(top = 12.dp),
        color = ConsoleColors.Red,
        fontSize = 12.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.SemiBold,
    )
}

@Suppress("DEPRECATION")
@Composable
internal fun CopyTextAction(
    value: String,
    label: String = "Copy",
) {
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var copied by remember { mutableStateOf(false) }
    TextButton(
        onClick = {
            clipboard.setText(AnnotatedString(value))
            copied = true
            scope.launch {
                delay(1_400)
                copied = false
            }
        },
    ) {
        Text(
            text = if (copied) "Copied" else label,
            color = ConsoleColors.Blue,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
internal fun RawResponsePanel(
    method: String,
    value: String? = null,
    error: String? = null,
    loading: Boolean = false,
    emptyMessage: String,
    request: String? = null,
    resolved: Boolean = false,
    defaultExpanded: Boolean = false,
) {
    var expanded by remember { mutableStateOf(defaultExpanded) }
    val payload = error?.let(::jsonError) ?: value
    val hasResponse = error != null || resolved || value != null

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 16.dp)
            .background(ConsoleColors.White)
            .padding(top = 1.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = method,
                    color = ConsoleColors.Ink,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = when {
                        loading -> "Requesting…"
                        error?.startsWith("SDK not called:") == true -> "Local validation error"
                        hasResponse -> "Exact SDK response"
                        else -> "No response yet"
                    },
                    modifier = Modifier.padding(top = 3.dp),
                    color = ConsoleColors.Muted,
                    fontSize = 11.sp,
                )
            }
            if (hasResponse && payload != null) {
                CopyTextAction(payload)
            }
            TextButton(onClick = { expanded = !expanded }) {
                Text(
                    text = if (expanded) "Hide raw" else "Show raw",
                    color = ConsoleColors.Blue,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        if (expanded) {
            request?.let {
                RawLabel("Submitted input")
                RawCode(it)
            }
            if (hasResponse && payload != null) {
                if (request != null) RawLabel("Output")
                RawCode(payload)
            } else {
                EmptyCopy(emptyMessage)
            }
        }
    }
}

@Composable
private fun RawLabel(value: String) {
    Text(
        text = value,
        modifier = Modifier.padding(top = 12.dp),
        color = ConsoleColors.Muted,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
    )
}

@Composable
private fun RawCode(value: String) {
    SelectionContainer {
        Text(
            text = value,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp)
                .background(ConsoleColors.Navy, RoundedCornerShape(9.dp))
                .padding(12.dp),
            color = Color(0xFFDDE6FF),
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            lineHeight = 17.sp,
        )
    }
}

@Preview(widthDp = 420, heightDp = 620)
@Composable
private fun PaymentConsoleComponentsPreview() {
    MaterialTheme {
        Surface(color = ConsoleColors.Paper) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ConsoleButton(
                    label = "Refresh status",
                    enabled = true,
                    secondary = true,
                    onClick = {},
                )
                RawResponsePanel(
                    method = "LokalPaymentSdk.gatewayStatus()",
                    value = previewGatewayReport().toDemoJson(),
                    defaultExpanded = true,
                    emptyMessage = "No response yet.",
                )
            }
        }
    }
}
