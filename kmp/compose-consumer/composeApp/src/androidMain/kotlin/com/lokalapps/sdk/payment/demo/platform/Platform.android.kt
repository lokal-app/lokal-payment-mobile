package com.lokalapps.sdk.payment.demo

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.imePadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import java.time.Instant

internal actual fun platformLabel(): String = "Android"

internal actual fun currentTimestamp(): String = Instant.now().toString()

internal actual fun Modifier.platformImePadding(): Modifier = imePadding()

internal actual val hasSystemBackPress: Boolean = true

@Composable
internal actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) = BackHandler(enabled, onBack)
