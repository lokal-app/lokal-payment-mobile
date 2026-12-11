package com.lokalapps.sdk.payment.demo

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun StateChip(modified: Boolean) {
    Surface(
        color = if (modified) ConsoleColors.BlueSoft else Color(0xFFEEF1F5),
        shape = RoundedCornerShape(99.dp),
    ) {
        Text(
            text = if (modified) "Modified" else "Default",
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            color = if (modified) ConsoleColors.Blue else ConsoleColors.Muted,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}


@Composable
internal fun HeaderAction(label: String, onClick: () -> Unit) {
    TextButton(onClick = onClick) {
        Text(
            text = label,
            color = Color(0xFFB9C8F5),
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}
