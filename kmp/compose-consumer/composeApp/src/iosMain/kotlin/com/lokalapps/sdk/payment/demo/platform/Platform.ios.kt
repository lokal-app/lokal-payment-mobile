package com.lokalapps.sdk.payment.demo

import androidx.compose.foundation.layout.imePadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import platform.Foundation.NSDate

internal actual fun platformLabel(): String = "iOS"

internal actual fun currentTimestamp(): String = NSDate().description ?: "unknown time"

internal actual fun Modifier.platformImePadding(): Modifier = imePadding()

internal actual val hasSystemBackPress: Boolean = false

@Composable
internal actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) = Unit
