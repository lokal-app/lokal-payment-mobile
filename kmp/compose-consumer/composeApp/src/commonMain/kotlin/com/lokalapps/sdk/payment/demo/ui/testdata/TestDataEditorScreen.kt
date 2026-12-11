package com.lokalapps.sdk.payment.demo

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.tooling.preview.Preview

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TestDataEditorScreen(
    item: TestDataItem,
    dismissKeyboardRequest: Int = 0,
    onKeyboardVisibilityChanged: (Boolean) -> Unit = {},
    onBack: () -> Unit,
    onSave: (String) -> Unit,
) {
    var draft by rememberSaveable(item.key) { mutableStateOf(item.value) }
    var error by rememberSaveable(item.key) { mutableStateOf<String?>(null) }
    val modified = draft != item.defaultValue
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val density = LocalDensity.current
    val isKeyboardVisible = WindowInsets.ime.getBottom(density) > 0

    fun closeKeyboard() {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
    }

    LaunchedEffect(dismissKeyboardRequest) {
        if (dismissKeyboardRequest > 0) closeKeyboard()
    }

    LaunchedEffect(isKeyboardVisible) {
        onKeyboardVisibilityChanged(isKeyboardVisible)
    }

    fun parsedDraft(action: String): String? = runCatching { formatJsonObject(draft) }
        .onFailure { error = "$action: ${describeError(it)}" }
        .getOrNull()

    Surface(modifier = Modifier.fillMaxSize(), color = ConsoleColors.Paper) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding()
                    .platformImePadding()
                    .verticalScroll(rememberScrollState()),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(ConsoleColors.Navy)
                        .statusBarsPadding()
                        .padding(start = 18.dp, top = 6.dp, end = 18.dp, bottom = 20.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        HeaderAction("‹ Test data", onBack)
                        StateChip(modified)
                    }
                    Text(
                        text = item.title,
                        modifier = Modifier.padding(start = 4.dp, top = 16.dp),
                        color = ConsoleColors.White,
                        fontSize = 28.sp,
                        lineHeight = 34.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Text(
                        text = item.subtitle,
                        modifier = Modifier.padding(start = 4.dp, top = 5.dp),
                        color = Color(0xFFC9D3EA),
                        fontSize = 13.sp,
                    )
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Runtime JSON",
                        color = ConsoleColors.Ink,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        TextButton(
                            onClick = ::closeKeyboard,
                        ) {
                            Text(
                                text = "Done",
                                color = ConsoleColors.Blue,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        CopyTextAction(value = draft, label = "Copy JSON")
                    }
                }
                BasicTextField(
                    value = draft,
                    onValueChange = {
                        draft = it
                        error = null
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 360.dp, max = 560.dp)
                        .background(ConsoleColors.Navy, RoundedCornerShape(12.dp))
                        .padding(14.dp),
                    textStyle = androidx.compose.ui.text.TextStyle(
                        color = Color(0xFFDDE6FF),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                    ),
                    cursorBrush = SolidColor(Color(0xFF8EAAFF)),
                )
                error?.let { InlineError(it) }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        ConsoleButton(
                            label = "Format JSON",
                            enabled = true,
                            secondary = true,
                            onClick = { parsedDraft("Cannot format JSON")?.let { draft = it } },
                        )
                    }
                    Box(modifier = Modifier.weight(1f)) {
                        ConsoleButton(
                            label = "Reset default",
                            enabled = true,
                            secondary = true,
                            onClick = {
                                draft = item.defaultValue
                                error = null
                            },
                        )
                    }
                }
                Box(modifier = Modifier.padding(top = 10.dp)) {
                    ConsoleButton(
                        label = "Save changes",
                        enabled = true,
                        onClick = { parsedDraft("Cannot save")?.let(onSave) },
                    )
                }
                }
            }
            ConsoleStatusBar()
        }
    }
}

@Preview(widthDp = 420, heightDp = 900)
@Composable
private fun TestDataEditorScreenPreview() {
    MaterialTheme {
        TestDataEditorScreen(
            item = previewTestDataItem(modified = true),
            onBack = {},
            onSave = {},
        )
    }
}
